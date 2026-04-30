package com.smartops.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartops.core.ControlCommand;
import jakarta.annotation.PreDestroy;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.UUID;

@Service
public class MqttCommandPublisher {

    private static final Logger log = LoggerFactory.getLogger(MqttCommandPublisher.class);

    private final ObjectMapper objectMapper;
    private final boolean enabled;
    private final String brokerUrl;
    private final String configuredClientId;
    private final String username;
    private final String password;
    private final String controlTopicTemplate;
    private final int controlQos;
    private final long retryIntervalMillis;

    private MqttClient mqttClient;

    public MqttCommandPublisher(
            ObjectMapper objectMapper,
            @Value("${smartops.mqtt.publish.enabled:false}") boolean enabled,
            @Value("${smartops.mqtt.publish.broker-url:tcp://localhost:1883}") String brokerUrl,
            @Value("${smartops.mqtt.publish.client-id:}") String configuredClientId,
            @Value("${smartops.mqtt.publish.username:}") String username,
            @Value("${smartops.mqtt.publish.password:}") String password,
            @Value("${smartops.mqtt.publish.control-topic-template:control/v1/%s/%s}") String controlTopicTemplate,
            @Value("${smartops.mqtt.publish.control-qos:2}") int controlQos,
            @Value("${smartops.mqtt.publish.retry-interval-millis:30000}") long retryIntervalMillis
    ) {
        this.objectMapper = objectMapper;
        this.enabled = enabled;
        this.brokerUrl = brokerUrl;
        this.configuredClientId = configuredClientId;
        this.username = username;
        this.password = password;
        this.controlTopicTemplate = controlTopicTemplate;
        this.controlQos = controlQos;
        this.retryIntervalMillis = retryIntervalMillis;
    }

    public boolean isEnabled() {
        return enabled;
    }

    @EventListener(ApplicationReadyEvent.class)
    public synchronized void start() {
        if (!enabled) {
            return;
        }
        connectIfNeeded();
    }

    @Scheduled(fixedDelayString = "${smartops.mqtt.publish.retry-interval-millis:30000}")
    public synchronized void maintainConnection() {
        if (!enabled) {
            return;
        }
        if (mqttClient != null && mqttClient.isConnected()) {
            return;
        }
        connectIfNeeded();
    }

    public void publishCommand(ControlCommand command) {
        if (!enabled) {
            return;
        }
        try {
            String topic = String.format(controlTopicTemplate, command.projectId(), command.deviceId());
            publishJson(topic, command, controlQos);
            log.info("Published control command {} to {}", command.commandId(), topic);
        } catch (Exception exception) {
            log.warn("Failed to publish control command {} to MQTT: {}", command.commandId(), exception.getMessage());
        }
    }

    public void publishJson(String topic, Object payload, int qos) throws Exception {
        if (!enabled) {
            return;
        }
        ensureConnected();
        byte[] bytes = objectMapper.writeValueAsBytes(payload);
        MqttMessage message = new MqttMessage(bytes);
        message.setQos(qos);
        mqttClient.publish(topic, message);
    }

    private void ensureConnected() throws MqttException {
        if (mqttClient != null && mqttClient.isConnected()) {
            return;
        }
        connectIfNeeded();
    }

    private void connectIfNeeded() {
        try {
            if (mqttClient == null) {
                String clientId = configuredClientId == null || configuredClientId.isBlank()
                        ? "smartops-commands-" + UUID.randomUUID()
                        : configuredClientId;
                mqttClient = new MqttClient(brokerUrl, clientId, new MemoryPersistence());
            }
            if (mqttClient.isConnected()) {
                return;
            }
            MqttConnectOptions options = new MqttConnectOptions();
            options.setAutomaticReconnect(true);
            options.setCleanSession(true);
            if (username != null && !username.isBlank()) {
                options.setUserName(username);
            }
            if (password != null && !password.isBlank()) {
                options.setPassword(password.toCharArray());
            }
            mqttClient.connect(options);
            log.info("Connected MQTT command publisher to {}", brokerUrl);
        } catch (MqttException exception) {
            log.warn("MQTT command publisher not connected (retry in {} ms): {}", retryIntervalMillis, exception.getMessage());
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
            log.warn("Failed to close MQTT command publisher cleanly: {}", exception.getMessage());
        }
    }
}
