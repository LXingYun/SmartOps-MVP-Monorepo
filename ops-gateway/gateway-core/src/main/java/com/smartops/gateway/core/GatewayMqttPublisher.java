package com.smartops.gateway.core;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import jakarta.annotation.PreDestroy;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class GatewayMqttPublisher {

    private static final Logger log = LoggerFactory.getLogger(GatewayMqttPublisher.class);

    private final GatewayProperties properties;
    private final ObjectMapper objectMapper;
    private final OfflineQueueService offlineQueue;

    private MqttClient mqttClient;

    public GatewayMqttPublisher(GatewayProperties properties, ObjectMapper objectMapper, OfflineQueueService offlineQueue) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.offlineQueue = offlineQueue;
    }

    public boolean isEnabled() {
        return properties.getMqtt().isEnabled();
    }

    public Map<String, Object> publishTelemetry(String projectId, String deviceId, Object payload) {
        String topic = String.format(properties.getMqtt().getTelemetryTopicTemplate(), projectId, deviceId);
        publish(topic, payload);
        return Map.of(
                "transport", "MQTT",
                "topic", topic,
                "qos", properties.getMqtt().getQos()
        );
    }

    public void publishStatus(GatewayStatus status) {
        if (!isEnabled()) {
            return;
        }
        String topic = String.format(properties.getMqtt().getStatusTopicTemplate(), status.gatewayId());
        publish(topic, status);
    }

    public boolean isHttpFallbackEnabled() {
        return properties.getMqtt().isHttpFallbackEnabled();
    }

    public synchronized void publishRaw(String topic, MqttMessage message) {
        try {
            ensureConnected();
            mqttClient.publish(topic, message);
        } catch (MqttException exception) {
            throw new IllegalStateException("Failed to publish raw MQTT message to " + topic + ": " + exception.getMessage(), exception);
        }
    }

    private synchronized void publish(String topic, Object payload) {
        if (!isEnabled()) {
            throw new IllegalStateException("MQTT publishing is disabled.");
        }

        drainQueue();

        try {
            ensureConnected();
            byte[] bytes = objectMapper.writeValueAsString(payload).getBytes(StandardCharsets.UTF_8);
            MqttMessage message = new MqttMessage(bytes);
            message.setQos(properties.getMqtt().getQos());
            message.setRetained(false);
            mqttClient.publish(topic, message);
        } catch (MqttException | JsonProcessingException exception) {
            log.warn("MQTT publish failed to {}, enqueueing offline: {}", topic, exception.getMessage());
            try {
                byte[] bytes = objectMapper.writeValueAsString(payload).getBytes(StandardCharsets.UTF_8);
                offlineQueue.enqueue(topic, bytes, properties.getMqtt().getQos());
            } catch (JsonProcessingException jsonEx) {
                throw new IllegalStateException("Failed to serialize payload for offline queue: " + jsonEx.getMessage(), jsonEx);
            }
        }
    }

    private void drainQueue() {
        if (!isEnabled() || mqttClient == null || !mqttClient.isConnected()) {
            return;
        }
        List<OfflineQueueService.OfflineMessage> pending = offlineQueue.drain();
        for (OfflineQueueService.OfflineMessage msg : pending) {
            try {
                MqttMessage mqttMessage = new MqttMessage(msg.payload());
                mqttMessage.setQos(msg.qos());
                mqttMessage.setRetained(false);
                mqttClient.publish(msg.topic(), mqttMessage);
            } catch (MqttException exception) {
                log.warn("Failed to drain offline message to {}, re-enqueueing: {}", msg.topic(), exception.getMessage());
                offlineQueue.enqueue(msg.topic(), msg.payload(), msg.qos());
                break; // stop draining on failure
            }
        }
    }

    private void ensureConnected() throws MqttException {
        if (mqttClient == null) {
            String configuredClientId = properties.getMqtt().getClientId();
            String clientId = configuredClientId == null || configuredClientId.isBlank()
                    ? properties.getGatewayId() + "-publisher-" + UUID.randomUUID()
                    : configuredClientId;
            mqttClient = new MqttClient(properties.getMqtt().getBrokerUrl(), clientId, new MemoryPersistence());
        }

        if (mqttClient.isConnected()) {
            return;
        }

        MqttConnectOptions options = new MqttConnectOptions();
        options.setAutomaticReconnect(true);
        options.setCleanSession(true);
        if (properties.getMqtt().getUsername() != null && !properties.getMqtt().getUsername().isBlank()) {
            options.setUserName(properties.getMqtt().getUsername());
        }
        if (properties.getMqtt().getPassword() != null && !properties.getMqtt().getPassword().isBlank()) {
            options.setPassword(properties.getMqtt().getPassword().toCharArray());
        }
        mqttClient.connect(options);
        log.info("Connected gateway MQTT publisher to {}", properties.getMqtt().getBrokerUrl());
    }

    @PreDestroy
    void shutdown() {
        if (mqttClient == null) {
            return;
        }
        try {
            if (mqttClient.isConnected()) {
                mqttClient.disconnect();
            }
            mqttClient.close();
        } catch (MqttException exception) {
            log.warn("Failed to close MQTT publisher cleanly: {}", exception.getMessage());
        }
    }
}
