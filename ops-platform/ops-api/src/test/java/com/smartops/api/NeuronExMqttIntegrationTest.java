package com.smartops.api;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartops.OperationsPlatformApplication;
import com.smartops.core.ControlCommand;
import com.smartops.core.ControlCommandApprovedEvent;
import com.smartops.core.GatewayRuntimeStatus;
import com.smartops.timeseries.TelemetryStoreService;
import io.moquette.BrokerConstants;
import io.moquette.broker.Server;
import io.moquette.broker.config.MemoryConfig;
import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttCallback;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(classes = OperationsPlatformApplication.class)
class NeuronExMqttIntegrationTest {

    private static final int MQTT_PORT = 18885;
    private static final Server BROKER = startBroker();

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TelemetryStoreService telemetryStoreService;

    @Autowired
    private GatewayRuntimeSnapshotService gatewayRuntimeSnapshotService;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private ApplicationEventPublisher applicationEventPublisher;

    @DynamicPropertySource
    static void mqttProperties(DynamicPropertyRegistry registry) {
        registry.add("smartops.neuronex.enabled", () -> true);
        registry.add("smartops.neuronex.base-url", () -> "http://127.0.0.1:18085");
        registry.add("smartops.mqtt.ingest.enabled", () -> true);
        registry.add("smartops.mqtt.ingest.direct-write-enabled", () -> false);
        registry.add("smartops.mqtt.ingest.broker-url", () -> "tcp://127.0.0.1:" + MQTT_PORT);
        registry.add("smartops.mqtt.ingest.client-id", () -> "smartops-platform-neuronex-itest");
        registry.add("smartops.mqtt.ingest.telemetry-topic", () -> "telemetry/v1/+/+");
        registry.add("smartops.mqtt.ingest.gateway-status-topic", () -> "gateway/v1/+/status");
        registry.add("smartops.mqtt.ingest.control-ack-topic", () -> "control_ack/v1/+/+");
        registry.add("smartops.mqtt.ingest.retry-interval-millis", () -> 1000L);
        registry.add("smartops.mqtt.publish.enabled", () -> true);
        registry.add("smartops.mqtt.publish.broker-url", () -> "tcp://127.0.0.1:" + MQTT_PORT);
        registry.add("smartops.mqtt.publish.client-id", () -> "smartops-platform-neuronex-pub-itest");
        registry.add("smartops.mqtt.publish.retry-interval-millis", () -> 1000L);
    }

    @BeforeEach
    void clearRuntimeState() {
        jdbcTemplate.update("delete from telemetry_records");
        jdbcTemplate.update("delete from alarm_events");
        jdbcTemplate.update("delete from recommendations");
        jdbcTemplate.update("delete from gateway_runtime_collectors");
        jdbcTemplate.update("delete from gateway_runtime_status");
        jdbcTemplate.update("delete from control_audit");
    }

    @Test
    void ingestsNeuronExUplinkTelemetry() throws Exception {
        publish(
                "neuronex/v1/uplink",
                Map.of(
                        "node", "lighting-modbus-demo",
                        "timestamp", System.currentTimeMillis(),
                        "values", Map.of(
                                "lighting_zone_l1_kw", 63.5,
                                "lighting_zone_l1_state", true
                        )
                ),
                "smartops-neuronex-uplink-itest"
        );

        waitForTelemetry("lighting_zone_l1_kw");

        assertThat(telemetryStoreService.latestByProject("project-shanghai-mall"))
                .extracting(record -> record.pointCode() + ":" + record.value())
                .contains("lighting_zone_l1_kw:63.5", "lighting_zone_l1_state:1.0");
    }

    @Test
    void ingestsNeuronExRuntimeStatusFromMqtt() throws Exception {
        jdbcTemplate.update(
                "update gateway_collectors set enabled = true, updated_at = ? where collector_id = ?",
                System.currentTimeMillis(),
                "lighting-modbus-demo"
        );

        publish(
                "neuronex/v1/status",
                Map.of(
                        "timestamp", System.currentTimeMillis(),
                        "states", List.of(Map.of(
                                "node", "lighting-modbus-demo",
                                "running", 3,
                                "link", 1,
                                "rtt", 12
                        ))
                ),
                "smartops-neuronex-status-itest"
        );

        waitForGatewayStatus("neuronex");

        GatewayRuntimeStatus snapshot = gatewayRuntimeSnapshotService.latest();
        assertThat(snapshot).isNotNull();
        assertThat(snapshot.gatewayId()).isEqualTo("neuronex");
        assertThat(snapshot.configSync().source()).isEqualTo("NEURONEX_MQTT");
        assertThat(snapshot.collectors())
                .extracting(item -> item.collectorId() + ":" + item.state())
                .contains("lighting-modbus-demo:RUNNING");
    }

    @Test
    void bridgesApprovedCommandsToNeuronExAndPublishesCompatibilityAck() throws Exception {
        String commandId = "cmd-" + UUID.randomUUID();
        long submittedAt = System.currentTimeMillis();
        jdbcTemplate.update(
                """
                insert into control_audit
                (command_id, project_id, device_id, point_code, action, requested_by, approved, executed, message, submitted_at)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                commandId,
                "project-shanghai-mall",
                "light-panel-01",
                "lighting_zone_l1_state",
                "WRITE",
                "itest",
                true,
                false,
                "Approved for NeuronEX delivery.",
                submittedAt
        );

        try (JsonTopicSubscriber writeRequestSubscriber = subscribe("neuronex/v1/write/req", "smartops-neuronex-write-req-sub");
             JsonTopicSubscriber ackSubscriber = subscribe("control_ack/v1/project-shanghai-mall/light-panel-01", "smartops-neuronex-ack-sub")) {
            applicationEventPublisher.publishEvent(new ControlCommandApprovedEvent(new ControlCommand(
                    commandId,
                    "project-shanghai-mall",
                    "light-panel-01",
                    "lighting_zone_l1_state",
                    "itest",
                    "WRITE",
                    Map.of("value", 1)
            )));

            Map<String, Object> writeRequest = writeRequestSubscriber.poll();
            assertThat(writeRequest)
                    .containsEntry("uuid", commandId)
                    .containsEntry("node", "lighting-modbus-demo")
                    .containsEntry("group", "default")
                    .containsEntry("tag", "lighting_zone_l1_state")
                    .containsEntry("value", 1);

            publish(
                    "neuronex/v1/write/resp",
                    Map.of("uuid", commandId, "error", 0),
                    "smartops-neuronex-write-resp-itest"
            );

            waitForExecutionResult(commandId);

            Map<String, Object> ackPayload = ackSubscriber.poll();
            assertThat(ackPayload)
                    .containsEntry("commandId", commandId)
                    .containsEntry("success", true);
            assertThat(ackPayload.get("message")).isEqualTo("NeuronEX write completed.");
        }
    }

    @AfterAll
    static void shutdownBroker() {
        BROKER.stopServer();
    }

    private void publish(String topic, Object payload, String clientId) throws Exception {
        try (MqttClient client = new MqttClient("tcp://127.0.0.1:" + MQTT_PORT, clientId, new MemoryPersistence())) {
            MqttConnectOptions options = new MqttConnectOptions();
            options.setAutomaticReconnect(true);
            options.setCleanSession(true);
            client.connect(options);
            MqttMessage message = new MqttMessage(objectMapper.writeValueAsBytes(payload));
            message.setQos(1);
            client.publish(topic, message);
            client.disconnect();
        }
    }

    private JsonTopicSubscriber subscribe(String topic, String clientId) throws Exception {
        MqttClient client = new MqttClient("tcp://127.0.0.1:" + MQTT_PORT, clientId, new MemoryPersistence());
        LinkedBlockingQueue<Map<String, Object>> queue = new LinkedBlockingQueue<>();
        client.setCallback(new MqttCallback() {
            @Override
            public void connectionLost(Throwable cause) {
                // test subscriber only
            }

            @Override
            public void messageArrived(String incomingTopic, MqttMessage message) throws Exception {
                Map<String, Object> payload = objectMapper.readValue(
                        new String(message.getPayload(), StandardCharsets.UTF_8),
                        new TypeReference<>() {
                        }
                );
                queue.offer(payload);
            }

            @Override
            public void deliveryComplete(IMqttDeliveryToken token) {
                // test subscriber only
            }
        });
        MqttConnectOptions options = new MqttConnectOptions();
        options.setAutomaticReconnect(true);
        options.setCleanSession(true);
        client.connect(options);
        client.subscribe(topic, 1);
        return new JsonTopicSubscriber(client, queue);
    }

    private void waitForTelemetry(String pointCode) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 8_000L;
        while (System.currentTimeMillis() < deadline) {
            boolean exists = telemetryStoreService.latestByProject("project-shanghai-mall").stream()
                    .anyMatch(record -> pointCode.equals(record.pointCode()));
            if (exists) {
                return;
            }
            Thread.sleep(200L);
        }
        throw new IllegalStateException("Timed out waiting for NeuronEX telemetry to be ingested for " + pointCode);
    }

    private void waitForGatewayStatus(String gatewayId) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 8_000L;
        while (System.currentTimeMillis() < deadline) {
            GatewayRuntimeStatus status = gatewayRuntimeSnapshotService.latest();
            if (status != null && gatewayId.equals(status.gatewayId())) {
                return;
            }
            Thread.sleep(200L);
        }
        throw new IllegalStateException("Timed out waiting for NeuronEX gateway status to be ingested for " + gatewayId);
    }

    private void waitForExecutionResult(String commandId) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 8_000L;
        while (System.currentTimeMillis() < deadline) {
            Boolean executed = jdbcTemplate.queryForObject(
                    "select executed from control_audit where command_id = ?",
                    Boolean.class,
                    commandId
            );
            if (Boolean.TRUE.equals(executed)) {
                return;
            }
            Thread.sleep(200L);
        }
        throw new IllegalStateException("Timed out waiting for NeuronEX execution result for " + commandId);
    }

    private static Server startBroker() {
        try {
            Path dataPath = Files.createTempDirectory("smartops-mqtt-neuronex");
            String brokerDataPath = toBrokerPath(dataPath);
            String brokerStorePath = toBrokerPath(dataPath.resolve("store.mapdb"));
            Properties properties = new Properties();
            properties.setProperty(BrokerConstants.PORT_PROPERTY_NAME, Integer.toString(MQTT_PORT));
            properties.setProperty(BrokerConstants.HOST_PROPERTY_NAME, "127.0.0.1");
            properties.setProperty(BrokerConstants.ALLOW_ANONYMOUS_PROPERTY_NAME, "true");
            properties.setProperty(BrokerConstants.PERSISTENT_STORE_PROPERTY_NAME, brokerStorePath);
            properties.setProperty(BrokerConstants.DATA_PATH_PROPERTY_NAME, brokerDataPath);
            Server server = new Server();
            server.startServer(new MemoryConfig(properties));
            return server;
        } catch (Exception exception) {
            throw new IllegalStateException("Failed to start embedded MQTT broker for NeuronEX platform tests", exception);
        }
    }

    private static String toBrokerPath(Path path) {
        return path.toAbsolutePath().toString().replace('\\', '/');
    }

    private static final class JsonTopicSubscriber implements AutoCloseable {
        private final MqttClient client;
        private final LinkedBlockingQueue<Map<String, Object>> queue;

        private JsonTopicSubscriber(MqttClient client, LinkedBlockingQueue<Map<String, Object>> queue) {
            this.client = client;
            this.queue = queue;
        }

        private Map<String, Object> poll() throws InterruptedException {
            Map<String, Object> payload = queue.poll(8, TimeUnit.SECONDS);
            if (payload == null) {
                throw new IllegalStateException("Timed out waiting for MQTT payload");
            }
            return payload;
        }

        @Override
        public void close() throws Exception {
            if (client.isConnected()) {
                client.disconnect();
            }
            client.close();
        }
    }
}
