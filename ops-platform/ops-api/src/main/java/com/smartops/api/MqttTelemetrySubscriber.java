package com.smartops.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartops.core.GatewayRuntimeStatus;
import com.smartops.core.TelemetryEnvelope;
import com.smartops.control.ControlService;
import com.smartops.ingest.TelemetryIngestService;
import com.smartops.rules.RuleEngineService;

import java.util.Map;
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

import java.util.UUID;

@Service
public class MqttTelemetrySubscriber {

    private static final Logger log = LoggerFactory.getLogger(MqttTelemetrySubscriber.class);

    private final TelemetryIngestService telemetryIngestService;
    private final RuleEngineService ruleEngineService;
    private final ControlService controlService;
    private final GatewayRuntimeSnapshotService gatewayRuntimeSnapshotService;
    private final ObjectMapper objectMapper;
    private final boolean enabled;
    private final boolean directWriteEnabled;
    private final String brokerUrl;
    private final String configuredClientId;
    private final String username;
    private final String password;
    private final String telemetryTopic;
    private final String gatewayStatusTopic;
    private final String controlAckTopic;
    private final int qos;
    private final long retryIntervalMillis;

    private MqttClient mqttClient;
    private boolean subscribed;

    public MqttTelemetrySubscriber(
            TelemetryIngestService telemetryIngestService,
            RuleEngineService ruleEngineService,
            ControlService controlService,
            GatewayRuntimeSnapshotService gatewayRuntimeSnapshotService,
            ObjectMapper objectMapper,
            @Value("${smartops.mqtt.ingest.enabled:false}") boolean enabled,
            @Value("${smartops.mqtt.ingest.direct-write-enabled:false}") boolean directWriteEnabled,
            @Value("${smartops.mqtt.ingest.broker-url:tcp://localhost:1883}") String brokerUrl,
            @Value("${smartops.mqtt.ingest.client-id:}") String configuredClientId,
            @Value("${smartops.mqtt.ingest.username:}") String username,
            @Value("${smartops.mqtt.ingest.password:}") String password,
            @Value("${smartops.mqtt.ingest.telemetry-topic:telemetry/v1/+/+}") String telemetryTopic,
            @Value("${smartops.mqtt.ingest.gateway-status-topic:gateway/v1/+/status}") String gatewayStatusTopic,
            @Value("${smartops.mqtt.ingest.control-ack-topic:control_ack/v1/+/+}") String controlAckTopic,
            @Value("${smartops.mqtt.ingest.qos:1}") int qos,
            @Value("${smartops.mqtt.ingest.retry-interval-millis:30000}") long retryIntervalMillis
    ) {
        this.telemetryIngestService = telemetryIngestService;
        this.ruleEngineService = ruleEngineService;
        this.controlService = controlService;
        this.gatewayRuntimeSnapshotService = gatewayRuntimeSnapshotService;
        this.objectMapper = objectMapper;
        this.enabled = enabled;
        this.directWriteEnabled = directWriteEnabled;
        this.brokerUrl = brokerUrl;
        this.configuredClientId = configuredClientId;
        this.username = username;
        this.password = password;
        this.telemetryTopic = telemetryTopic;
        this.gatewayStatusTopic = gatewayStatusTopic;
        this.controlAckTopic = controlAckTopic;
        this.qos = qos;
        this.retryIntervalMillis = retryIntervalMillis;
    }

    @EventListener(ApplicationReadyEvent.class)
    public synchronized void start() {
        if (!enabled) {
            return;
        }

        connectAndSubscribe();
    }

    @Scheduled(fixedDelayString = "${smartops.mqtt.ingest.retry-interval-millis:30000}")
    public synchronized void maintainSubscription() {
        if (!enabled) {
            return;
        }
        if (mqttClient != null && mqttClient.isConnected()) {
            return;
        }
        connectAndSubscribe();
    }

    private void ensureConnected() throws MqttException {
        if (mqttClient == null) {
            String clientId = configuredClientId == null || configuredClientId.isBlank()
                    ? "smartops-platform-" + UUID.randomUUID()
                    : configuredClientId;
            mqttClient = new MqttClient(brokerUrl, clientId, new MemoryPersistence());
            mqttClient.setCallback(new MqttCallbackExtended() {
                @Override
                public void connectComplete(boolean reconnect, String serverURI) {
                    try {
                        subscribeToTopics();
                    } catch (MqttException exception) {
                        log.warn("Failed to resubscribe to MQTT ingest topics: {}", exception.getMessage());
                    }
                }

                @Override
                public void connectionLost(Throwable cause) {
                    subscribed = false;
                    log.warn("MQTT telemetry subscriber lost connection: {}", cause == null ? "unknown" : cause.getMessage());
                }

                @Override
                public void messageArrived(String topic, MqttMessage message) {
                    handleMessage(topic, message);
                }

                @Override
                public void deliveryComplete(IMqttDeliveryToken token) {
                    // no-op, subscriber only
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
        log.info("Connected MQTT telemetry subscriber to {}", brokerUrl);
    }

    private synchronized void subscribeToTopics() throws MqttException {
        if (mqttClient == null || !mqttClient.isConnected() || subscribed) {
            return;
        }

        mqttClient.subscribe(telemetryTopic, qos);
        mqttClient.subscribe(gatewayStatusTopic, qos);
        mqttClient.subscribe(controlAckTopic, qos);
        subscribed = true;
        log.info("Subscribed to MQTT ingest topics {}, {}, {}", telemetryTopic, gatewayStatusTopic, controlAckTopic);
    }

    private void handleMessage(String topic, MqttMessage message) {
        if (isGatewayStatusTopic(topic)) {
            handleGatewayStatusMessage(topic, message);
            return;
        }
        if (isControlAckTopic(topic)) {
            handleControlAckMessage(topic, message);
            return;
        }
        handleTelemetryMessage(topic, message);
    }

    private boolean isGatewayStatusTopic(String topic) {
        return topic.startsWith("gateway/");
    }

    private boolean isControlAckTopic(String topic) {
        return topic.startsWith("control_ack/");
    }

    private void handleTelemetryMessage(String topic, MqttMessage message) {
        try {
            TelemetryEnvelope envelope = objectMapper.readValue(message.getPayload(), TelemetryEnvelope.class);
            if (directWriteEnabled) {
                ruleEngineService.evaluate(envelope);
            } else {
                telemetryIngestService.ingest(envelope);
            }
        } catch (Exception exception) {
            log.warn("Failed to ingest telemetry from topic {}: {}", topic, exception.getMessage());
        }
    }

    private void handleGatewayStatusMessage(String topic, MqttMessage message) {
        try {
            GatewayRuntimeStatus status = objectMapper.readValue(message.getPayload(), GatewayRuntimeStatus.class);
            gatewayRuntimeSnapshotService.save(status);
        } catch (Exception exception) {
            log.warn("Failed to ingest gateway status from topic {}: {}", topic, exception.getMessage());
        }
    }

    @SuppressWarnings("unchecked")
    private void handleControlAckMessage(String topic, MqttMessage message) {
        try {
            Map<String, Object> ack = objectMapper.readValue(message.getPayload(), Map.class);
            String commandId = (String) ack.get("commandId");
            Boolean success = ack.get("success") instanceof Boolean ? (Boolean) ack.get("success") : false;
            String ackMessage = ack.get("message") instanceof String ? (String) ack.get("message") : "";
            if (commandId != null) {
                controlService.updateExecutionResult(commandId, success, ackMessage);
                log.info("Processed control ACK for command {}: success={}", commandId, success);
            }
        } catch (Exception exception) {
            log.warn("Failed to process control ACK from topic {}: {}", topic, exception.getMessage());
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
            log.warn("Failed to close MQTT telemetry subscriber cleanly: {}", exception.getMessage());
        }
    }

    private void connectAndSubscribe() {
        try {
            ensureConnected();
            subscribeToTopics();
        } catch (MqttException exception) {
            log.warn(
                    "MQTT telemetry subscriber is not connected yet (retry in {} ms): {}",
                    retryIntervalMillis,
                    exception.getMessage()
            );
        }
    }
}
