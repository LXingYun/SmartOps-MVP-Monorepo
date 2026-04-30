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
import java.util.Map;
import java.util.UUID;

@Service
public class GatewayMqttPublisher {

    private static final Logger log = LoggerFactory.getLogger(GatewayMqttPublisher.class);

    private final GatewayProperties properties;
    private final ObjectMapper objectMapper;

    private MqttClient mqttClient;

    public GatewayMqttPublisher(GatewayProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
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

    private synchronized void publish(String topic, Object payload) {
        if (!isEnabled()) {
            throw new IllegalStateException("MQTT publishing is disabled.");
        }

        try {
            ensureConnected();
            byte[] bytes = objectMapper.writeValueAsString(payload).getBytes(StandardCharsets.UTF_8);
            MqttMessage message = new MqttMessage(bytes);
            message.setQos(properties.getMqtt().getQos());
            message.setRetained(false);
            mqttClient.publish(topic, message);
        } catch (MqttException | JsonProcessingException exception) {
            throw new IllegalStateException("Failed to publish MQTT message to " + topic + ": " + exception.getMessage(), exception);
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
