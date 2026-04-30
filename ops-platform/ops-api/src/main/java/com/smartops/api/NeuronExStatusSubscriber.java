package com.smartops.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartops.admin.GatewayConfigService;
import com.smartops.core.GatewayRuntimeConfigSyncStatus;
import com.smartops.core.GatewayRuntimeStatus;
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

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class NeuronExStatusSubscriber {

    private static final Logger log = LoggerFactory.getLogger(NeuronExStatusSubscriber.class);

    private final GatewayConfigService gatewayConfigService;
    private final GatewayRuntimeSnapshotService gatewayRuntimeSnapshotService;
    private final NeuronExRuntimeMapper runtimeMapper;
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

    public NeuronExStatusSubscriber(
            GatewayConfigService gatewayConfigService,
            GatewayRuntimeSnapshotService gatewayRuntimeSnapshotService,
            NeuronExRuntimeMapper runtimeMapper,
            ObjectMapper objectMapper,
            NeuronExProperties properties,
            @Value("${smartops.mqtt.ingest.broker-url:tcp://localhost:1883}") String brokerUrl,
            @Value("${smartops.mqtt.ingest.client-id:}") String configuredClientId,
            @Value("${smartops.mqtt.ingest.username:}") String username,
            @Value("${smartops.mqtt.ingest.password:}") String password,
            @Value("${smartops.mqtt.ingest.qos:1}") int qos,
            @Value("${smartops.mqtt.ingest.retry-interval-millis:30000}") long retryIntervalMillis
    ) {
        this.gatewayConfigService = gatewayConfigService;
        this.gatewayRuntimeSnapshotService = gatewayRuntimeSnapshotService;
        this.runtimeMapper = runtimeMapper;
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
            long timestamp = payload.get("timestamp") instanceof Number number
                    ? number.longValue()
                    : System.currentTimeMillis();
            List<NeuronExAdminClient.NeuronExNodeState> states = payload.get("states") instanceof List<?> items
                    ? items.stream()
                    .filter(Map.class::isInstance)
                    .map(Map.class::cast)
                    .map(item -> new NeuronExAdminClient.NeuronExNodeState(
                            item.get("node") instanceof String node ? node : "",
                            item.get("running") instanceof Number running ? running.intValue() : 0,
                            item.get("link") instanceof Number link ? link.intValue() : 0,
                            item.get("rtt") instanceof Number rtt ? rtt.longValue() : 0L
                    ))
                    .toList()
                    : List.of();

            GatewayRuntimeStatus previous = gatewayRuntimeSnapshotService.latest();
            GatewayRuntimeConfigSyncStatus configSync = previous == null || previous.configSync() == null
                    ? new GatewayRuntimeConfigSyncStatus("NEURONEX_MQTT", "LIVE", timestamp, "")
                    : previous.configSync();
            GatewayRuntimeStatus status = runtimeMapper.buildStatus(
                    "neuronex",
                    gatewayConfigService.listCollectors(),
                    states,
                    configSync,
                    previous,
                    timestamp
            );
            gatewayRuntimeSnapshotService.save(status);
        } catch (Exception exception) {
            log.warn("Failed to ingest NeuronEX status from topic {}: {}", topic, exception.getMessage());
        }
    }

    private void ensureConnected() throws MqttException {
        if (mqttClient == null) {
            String clientId = configuredClientId == null || configuredClientId.isBlank()
                    ? "smartops-neuronex-status-" + UUID.randomUUID()
                    : configuredClientId + "-neuronex-status";
            mqttClient = new MqttClient(brokerUrl, clientId, new MemoryPersistence());
            mqttClient.setCallback(new MqttCallbackExtended() {
                @Override
                public void connectComplete(boolean reconnect, String serverURI) {
                    try {
                        subscribe();
                    } catch (MqttException exception) {
                        log.warn("Failed to resubscribe to NeuronEX status topic: {}", exception.getMessage());
                    }
                }

                @Override
                public void connectionLost(Throwable cause) {
                    subscribed = false;
                    log.warn("NeuronEX status subscriber lost connection: {}", cause == null ? "unknown" : cause.getMessage());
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
        mqttClient.subscribe(properties.getStatusTopic(), qos);
        subscribed = true;
        log.info("Subscribed to NeuronEX status topic {}", properties.getStatusTopic());
    }

    private void connectAndSubscribe() {
        try {
            ensureConnected();
            subscribe();
        } catch (MqttException exception) {
            log.warn("NeuronEX status subscriber not connected yet (retry in {} ms): {}", retryIntervalMillis, exception.getMessage());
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
            log.warn("Failed to close NeuronEX status subscriber cleanly: {}", exception.getMessage());
        }
    }
}
