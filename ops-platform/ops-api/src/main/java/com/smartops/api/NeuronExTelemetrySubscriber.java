package com.smartops.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartops.admin.GatewayConfigService;
import com.smartops.core.GatewayCollectorConfig;
import com.smartops.core.GatewayCollectorPoint;
import com.smartops.core.PointQuality;
import com.smartops.core.PointReading;
import com.smartops.core.TelemetryEnvelope;
import com.smartops.ingest.TelemetryIngestService;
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

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class NeuronExTelemetrySubscriber {

    private static final Logger log = LoggerFactory.getLogger(NeuronExTelemetrySubscriber.class);

    private final TelemetryIngestService telemetryIngestService;
    private final GatewayConfigService gatewayConfigService;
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

    public NeuronExTelemetrySubscriber(
            TelemetryIngestService telemetryIngestService,
            GatewayConfigService gatewayConfigService,
            ObjectMapper objectMapper,
            NeuronExProperties properties,
            @Value("${smartops.mqtt.ingest.broker-url:tcp://localhost:1883}") String brokerUrl,
            @Value("${smartops.mqtt.ingest.client-id:}") String configuredClientId,
            @Value("${smartops.mqtt.ingest.username:}") String username,
            @Value("${smartops.mqtt.ingest.password:}") String password,
            @Value("${smartops.mqtt.ingest.qos:1}") int qos,
            @Value("${smartops.mqtt.ingest.retry-interval-millis:30000}") long retryIntervalMillis
    ) {
        this.telemetryIngestService = telemetryIngestService;
        this.gatewayConfigService = gatewayConfigService;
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
            String node = payload.get("node") instanceof String value ? value : "";
            GatewayCollectorConfig collector = gatewayConfigService.findCollector(node);
            if (collector == null) {
                log.debug("Ignoring NeuronEX telemetry for unmanaged node {}", node);
                return;
            }

            TelemetryEnvelope envelope = toTelemetryEnvelope(payload, collector);
            if (envelope != null && !envelope.points().isEmpty()) {
                telemetryIngestService.ingest(envelope);
            }
        } catch (Exception exception) {
            log.warn("Failed to ingest NeuronEX telemetry from topic {}: {}", topic, exception.getMessage());
        }
    }

    private TelemetryEnvelope toTelemetryEnvelope(Map<String, Object> payload, GatewayCollectorConfig collector) {
        long timestamp = payload.get("timestamp") instanceof Number number
                ? number.longValue()
                : System.currentTimeMillis();
        Map<String, GatewayCollectorPoint> pointsByCode = collector.points().stream()
                .collect(java.util.stream.Collectors.toMap(GatewayCollectorPoint::pointCode, point -> point));

        List<PointReading> points = new ArrayList<>();
        @SuppressWarnings("unchecked")
        Map<String, Object> values = payload.get("values") instanceof Map<?, ?> map
                ? (Map<String, Object>) map
                : Map.of();
        values.forEach((pointCode, rawValue) -> {
            GatewayCollectorPoint point = pointsByCode.get(pointCode);
            Double numericValue = toNumericValue(rawValue);
            if (point != null && numericValue != null) {
                points.add(new PointReading(
                        pointCode,
                        numericValue,
                        PointQuality.GOOD,
                        point.unit(),
                        point.scale(),
                        numericValue
                ));
            }
        });

        @SuppressWarnings("unchecked")
        Map<String, Object> errors = payload.get("errors") instanceof Map<?, ?> map
                ? (Map<String, Object>) map
                : Map.of();
        errors.forEach((pointCode, errorCode) -> {
            GatewayCollectorPoint point = pointsByCode.get(pointCode);
            Double errorValue = toNumericValue(errorCode);
            if (point != null) {
                points.add(new PointReading(
                        pointCode,
                        0.0,
                        PointQuality.BAD,
                        point.unit(),
                        point.scale(),
                        errorValue
                ));
            }
        });

        if (points.isEmpty() && payload.get("tags") instanceof List<?> tagList) {
            for (Object item : tagList) {
                if (!(item instanceof Map<?, ?> tagMap)) {
                    continue;
                }
                String pointCode = tagMap.get("name") instanceof String value ? value : "";
                GatewayCollectorPoint point = pointsByCode.get(pointCode);
                if (point == null) {
                    continue;
                }
                if (tagMap.get("value") != null) {
                    Double numericValue = toNumericValue(tagMap.get("value"));
                    if (numericValue != null) {
                        points.add(new PointReading(
                                pointCode,
                                numericValue,
                                PointQuality.GOOD,
                                point.unit(),
                                point.scale(),
                                numericValue
                        ));
                    }
                } else if (tagMap.get("error") != null) {
                    Double errorValue = toNumericValue(tagMap.get("error"));
                    points.add(new PointReading(
                            pointCode,
                            0.0,
                            PointQuality.BAD,
                            point.unit(),
                            point.scale(),
                            errorValue
                    ));
                }
            }
        }

        return new TelemetryEnvelope(
                collector.projectId(),
                collector.deviceId(),
                timestamp,
                points
        );
    }

    private Double toNumericValue(Object rawValue) {
        if (rawValue instanceof Number number) {
            return number.doubleValue();
        }
        if (rawValue instanceof Boolean bool) {
            return bool ? 1.0d : 0.0d;
        }
        return null;
    }

    private void ensureConnected() throws MqttException {
        if (mqttClient == null) {
            String clientId = configuredClientId == null || configuredClientId.isBlank()
                    ? "smartops-neuronex-ingest-" + UUID.randomUUID()
                    : configuredClientId + "-neuronex-telemetry";
            mqttClient = new MqttClient(brokerUrl, clientId, new MemoryPersistence());
            mqttClient.setCallback(new MqttCallbackExtended() {
                @Override
                public void connectComplete(boolean reconnect, String serverURI) {
                    try {
                        subscribe();
                    } catch (MqttException exception) {
                        log.warn("Failed to resubscribe to NeuronEX telemetry topic: {}", exception.getMessage());
                    }
                }

                @Override
                public void connectionLost(Throwable cause) {
                    subscribed = false;
                    log.warn("NeuronEX telemetry subscriber lost connection: {}", cause == null ? "unknown" : cause.getMessage());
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
        mqttClient.subscribe(properties.getUplinkTopic(), qos);
        subscribed = true;
        log.info("Subscribed to NeuronEX uplink topic {}", properties.getUplinkTopic());
    }

    private void connectAndSubscribe() {
        try {
            ensureConnected();
            subscribe();
        } catch (MqttException exception) {
            log.warn("NeuronEX telemetry subscriber not connected yet (retry in {} ms): {}", retryIntervalMillis, exception.getMessage());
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
            log.warn("Failed to close NeuronEX telemetry subscriber cleanly: {}", exception.getMessage());
        }
    }
}
