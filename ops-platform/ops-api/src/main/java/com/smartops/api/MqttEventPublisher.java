package com.smartops.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartops.core.AlarmEvent;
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

import java.nio.charset.StandardCharsets;
import java.util.UUID;

@Service
public class MqttEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(MqttEventPublisher.class);

    private final ObjectMapper objectMapper;
    private final boolean enabled;
    private final String brokerUrl;
    private final String configuredClientId;
    private final String username;
    private final String password;
    private final String eventTopicTemplate;
    private final int qos;
    private final long retryIntervalMillis;

    private MqttClient mqttClient;

    public MqttEventPublisher(
            ObjectMapper objectMapper,
            @Value("${smartops.mqtt.publish.enabled:false}") boolean enabled,
            @Value("${smartops.mqtt.publish.broker-url:tcp://localhost:1883}") String brokerUrl,
            @Value("${smartops.mqtt.publish.client-id:}") String configuredClientId,
            @Value("${smartops.mqtt.publish.username:}") String username,
            @Value("${smartops.mqtt.publish.password:}") String password,
            @Value("${smartops.mqtt.publish.event-topic-template:event/v1/%s}") String eventTopicTemplate,
            @Value("${smartops.mqtt.publish.qos:1}") int qos,
            @Value("${smartops.mqtt.publish.retry-interval-millis:30000}") long retryIntervalMillis
    ) {
        this.objectMapper = objectMapper;
        this.enabled = enabled;
        this.brokerUrl = brokerUrl;
        this.configuredClientId = configuredClientId;
        this.username = username;
        this.password = password;
        this.eventTopicTemplate = eventTopicTemplate;
        this.qos = qos;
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

    public void publishAlarmEvent(AlarmEvent alarm) {
        if (!enabled) {
            return;
        }
        try {
            ensureConnected();
            String topic = String.format(eventTopicTemplate, alarm.projectId());
            byte[] payload = objectMapper.writeValueAsBytes(alarm);
            MqttMessage message = new MqttMessage(payload);
            message.setQos(qos);
            mqttClient.publish(topic, message);
            log.debug("Published alarm event to {}: {}", topic, alarm.id());
        } catch (Exception exception) {
            log.warn("Failed to publish alarm event to MQTT: {}", exception.getMessage());
        }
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
                        ? "smartops-events-" + UUID.randomUUID()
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
            log.info("Connected MQTT event publisher to {}", brokerUrl);
        } catch (MqttException exception) {
            log.warn("MQTT event publisher not connected (retry in {} ms): {}", retryIntervalMillis, exception.getMessage());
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
            log.warn("Failed to close MQTT event publisher cleanly: {}", exception.getMessage());
        }
    }
}
