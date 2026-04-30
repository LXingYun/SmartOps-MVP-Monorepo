package com.smartops.gateway.core;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartops.core.ControlCommand;
import jakarta.annotation.PreDestroy;
import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken;
import org.eclipse.paho.client.mqttv3.MqttCallbackExtended;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;

@Service
public class GatewayCommandSubscriber {

    private static final Logger log = LoggerFactory.getLogger(GatewayCommandSubscriber.class);

    private final GatewayProperties properties;
    private final ObjectMapper objectMapper;
    private final GatewayCommandExecutor commandExecutor;
    private final GatewayMqttPublisher mqttPublisher;

    private MqttClient mqttClient;
    private boolean subscribed;

    public GatewayCommandSubscriber(
            GatewayProperties properties,
            ObjectMapper objectMapper,
            GatewayCommandExecutor commandExecutor,
            GatewayMqttPublisher mqttPublisher
    ) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.commandExecutor = commandExecutor;
        this.mqttPublisher = mqttPublisher;
    }

    @EventListener(ApplicationReadyEvent.class)
    public synchronized void start() {
        if (!properties.getMqtt().isEnabled()) {
            return;
        }
        connectAndSubscribe();
    }

    @Scheduled(fixedDelayString = "${smartops.gateway.mqtt.reconnect-interval-millis:30000}")
    public synchronized void maintainSubscription() {
        if (!properties.getMqtt().isEnabled()) {
            return;
        }
        if (mqttClient != null && mqttClient.isConnected()) {
            return;
        }
        connectAndSubscribe();
    }

    private void connectAndSubscribe() {
        try {
            ensureConnected();
            subscribeToCommands();
        } catch (MqttException exception) {
            log.warn("Gateway command subscriber not connected: {}", exception.getMessage());
        }
    }

    private void ensureConnected() throws MqttException {
        if (mqttClient == null) {
            String clientId = properties.getGatewayId() + "-cmd-sub-" + UUID.randomUUID();
            mqttClient = new MqttClient(properties.getMqtt().getBrokerUrl(), clientId, new MemoryPersistence());
            mqttClient.setCallback(new MqttCallbackExtended() {
                @Override
                public void connectComplete(boolean reconnect, String serverURI) {
                    try {
                        subscribeToCommands();
                    } catch (MqttException exception) {
                        log.warn("Failed to resubscribe to command topic: {}", exception.getMessage());
                    }
                }

                @Override
                public void connectionLost(Throwable cause) {
                    subscribed = false;
                    log.warn("Gateway command subscriber lost connection: {}", cause == null ? "unknown" : cause.getMessage());
                }

                @Override
                public void messageArrived(String topic, MqttMessage message) {
                    handleCommandMessage(topic, message);
                }

                @Override
                public void deliveryComplete(IMqttDeliveryToken token) {
                    // no-op
                }
            });
        }

        if (mqttClient.isConnected()) {
            return;
        }

        MqttConnectOptions options = new MqttConnectOptions();
        options.setAutomaticReconnect(true);
        options.setCleanSession(true);
        String username = properties.getMqtt().getUsername();
        String password = properties.getMqtt().getPassword();
        if (username != null && !username.isBlank()) {
            options.setUserName(username);
        }
        if (password != null && !password.isBlank()) {
            options.setPassword(password.toCharArray());
        }
        mqttClient.connect(options);
        subscribed = false;
        log.info("Connected gateway command subscriber to {}", properties.getMqtt().getBrokerUrl());
    }

    private synchronized void subscribeToCommands() throws MqttException {
        if (mqttClient == null || !mqttClient.isConnected() || subscribed) {
            return;
        }
        String commandTopic = "control/v1/" + properties.getGatewayId() + "/#";
        mqttClient.subscribe(commandTopic, 2);
        subscribed = true;
        log.info("Gateway subscribed to command topic: {}", commandTopic);
    }

    private void handleCommandMessage(String topic, MqttMessage message) {
        try {
            ControlCommand command = objectMapper.readValue(message.getPayload(), ControlCommand.class);
            log.info("Gateway received control command: {} on topic {}", command.commandId(), topic);

            CommandExecutionResult result = commandExecutor.execute(command);

            // Publish ACK back to platform
            String ackTopic = String.format("control_ack/v1/%s/%s", command.projectId(), command.deviceId());
            Map<String, Object> ack = Map.of(
                    "commandId", command.commandId(),
                    "success", result.success(),
                    "message", result.message(),
                    "executedAt", System.currentTimeMillis()
            );
            byte[] ackPayload = objectMapper.writeValueAsBytes(ack);
            MqttMessage ackMessage = new MqttMessage(ackPayload);
            ackMessage.setQos(1);
            mqttPublisher.publishRaw(ackTopic, ackMessage);
            log.info("Gateway sent ACK for command {} to {}", command.commandId(), ackTopic);

        } catch (Exception exception) {
            log.warn("Failed to handle command message from topic {}: {}", topic, exception.getMessage());
        }
    }

    @PreDestroy
    synchronized void shutdown() {
        if (mqttClient == null) {
            return;
        }
        try {
            if (mqttClient.isConnected()) {
                mqttClient.disconnect();
            }
            mqttClient.close();
        } catch (MqttException exception) {
            log.warn("Failed to close gateway command subscriber: {}", exception.getMessage());
        }
    }
}
