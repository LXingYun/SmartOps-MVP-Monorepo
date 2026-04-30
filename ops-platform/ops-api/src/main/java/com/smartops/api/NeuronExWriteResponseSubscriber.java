package com.smartops.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartops.control.ControlAuditContext;
import com.smartops.control.ControlService;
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
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Service
public class NeuronExWriteResponseSubscriber {

    private static final Logger log = LoggerFactory.getLogger(NeuronExWriteResponseSubscriber.class);

    private final ControlService controlService;
    private final MqttCompatibilityAckPublisher ackPublisher;
    private final ObjectMapper objectMapper;
    private final NeuronExProperties properties;
    private final String brokerUrl;
    private final String configuredClientId;
    private final String username;
    private final String password;
    private final int qos;
    private final long retryIntervalMillis;

    private MqttClient mqttClient;
    private boolean subscribed;

    public NeuronExWriteResponseSubscriber(
            ControlService controlService,
            MqttCompatibilityAckPublisher ackPublisher,
            ObjectMapper objectMapper,
            NeuronExProperties properties,
            @Value("${smartops.mqtt.ingest.broker-url:tcp://localhost:1883}") String brokerUrl,
            @Value("${smartops.mqtt.ingest.client-id:}") String configuredClientId,
            @Value("${smartops.mqtt.ingest.username:}") String username,
            @Value("${smartops.mqtt.ingest.password:}") String password,
            @Value("${smartops.mqtt.ingest.qos:1}") int qos,
            @Value("${smartops.mqtt.ingest.retry-interval-millis:30000}") long retryIntervalMillis
    ) {
        this.controlService = controlService;
        this.ackPublisher = ackPublisher;
        this.objectMapper = objectMapper;
        this.properties = properties;
        this.brokerUrl = brokerUrl;
        this.configuredClientId = configuredClientId;
        this.username = username;
        this.password = password;
        this.qos = qos;
        this.retryIntervalMillis = retryIntervalMillis;
    }

    @EventListener(ApplicationReadyEvent.class)
    public synchronized void start() {
        if (!properties.isEnabled()) {
            return;
        }
        connectAndSubscribe();
    }

    @Scheduled(fixedDelayString = "${smartops.mqtt.ingest.retry-interval-millis:30000}")
    public synchronized void maintainSubscription() {
        if (!properties.isEnabled()) {
            return;
        }
        if (mqttClient != null && mqttClient.isConnected()) {
            return;
        }
        connectAndSubscribe();
    }

    private void handleMessage(String topic, MqttMessage message) {
        try {
            @SuppressWarnings("unchecked")
            Map<String, Object> payload = objectMapper.readValue(message.getPayload(), Map.class);
            String commandId = payload.get("uuid") instanceof String value ? value : "";
            int error = payload.get("error") instanceof Number number ? number.intValue() : -1;
            boolean success = error == 0;
            String resultMessage = success
                    ? "NeuronEX write completed."
                    : "NeuronEX write failed with error code " + error + ".";

            controlService.updateExecutionResult(commandId, success, resultMessage);
            ControlAuditContext context = controlService.findAuditContext(commandId);
            if (context != null) {
                Map<String, Object> ackPayload = new LinkedHashMap<>();
                ackPayload.put("commandId", commandId);
                ackPayload.put("success", success);
                ackPayload.put("message", resultMessage);
                ackPayload.put("executedAt", System.currentTimeMillis());
                ackPublisher.publishAck(context.projectId(), context.deviceId(), ackPayload);
            }
        } catch (Exception exception) {
            log.warn("Failed to process NeuronEX write response from topic {}: {}", topic, exception.getMessage());
        }
    }

    private void ensureConnected() throws MqttException {
        if (mqttClient == null) {
            String clientId = configuredClientId == null || configuredClientId.isBlank()
                    ? "smartops-neuronex-write-resp-" + UUID.randomUUID()
                    : configuredClientId + "-neuronex-write-resp";
            mqttClient = new MqttClient(brokerUrl, clientId, new MemoryPersistence());
            mqttClient.setCallback(new MqttCallbackExtended() {
                @Override
                public void connectComplete(boolean reconnect, String serverURI) {
                    try {
                        subscribe();
                    } catch (MqttException exception) {
                        log.warn("Failed to resubscribe to NeuronEX write response topic: {}", exception.getMessage());
                    }
                }

                @Override
                public void connectionLost(Throwable cause) {
                    subscribed = false;
                    log.warn("NeuronEX write response subscriber lost connection: {}", cause == null ? "unknown" : cause.getMessage());
                }

                @Override
                public void messageArrived(String topic, MqttMessage message) {
                    handleMessage(topic, message);
                }

                @Override
                public void deliveryComplete(IMqttDeliveryToken token) {
                    // subscriber only
                }
            });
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
        subscribed = false;
    }

    private synchronized void subscribe() throws MqttException {
        if (mqttClient == null || !mqttClient.isConnected() || subscribed) {
            return;
        }
        mqttClient.subscribe(properties.getWriteRespTopic(), qos);
        subscribed = true;
        log.info("Subscribed to NeuronEX write response topic {}", properties.getWriteRespTopic());
    }

    private void connectAndSubscribe() {
        try {
            ensureConnected();
            subscribe();
        } catch (MqttException exception) {
            log.warn("NeuronEX write response subscriber not connected yet (retry in {} ms): {}", retryIntervalMillis, exception.getMessage());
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
            log.warn("Failed to close NeuronEX write response subscriber cleanly: {}", exception.getMessage());
        }
    }
}
