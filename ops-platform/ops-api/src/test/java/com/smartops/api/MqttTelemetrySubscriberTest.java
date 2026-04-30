package com.smartops.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartops.OperationsPlatformApplication;
import com.smartops.core.GatewayRuntimeCollectorStatus;
import com.smartops.core.GatewayRuntimeConfigSyncStatus;
import com.smartops.core.GatewayRuntimeStatus;
import com.smartops.core.PointQuality;
import com.smartops.core.PointReading;
import com.smartops.core.TelemetryEnvelope;
import com.smartops.timeseries.TelemetryStoreService;
import io.moquette.BrokerConstants;
import io.moquette.broker.Server;
import io.moquette.broker.config.MemoryConfig;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(classes = OperationsPlatformApplication.class)
class MqttTelemetrySubscriberTest {

    private static final int MQTT_PORT = 18884;
    private static final Server BROKER = startBroker();

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TelemetryStoreService telemetryStoreService;

    @Autowired
    private GatewayRuntimeSnapshotService gatewayRuntimeSnapshotService;

    @Autowired
    private ObjectMapper objectMapper;

    @DynamicPropertySource
    static void mqttProperties(DynamicPropertyRegistry registry) {
        registry.add("smartops.mqtt.ingest.enabled", () -> true);
        registry.add("smartops.mqtt.ingest.broker-url", () -> "tcp://127.0.0.1:" + MQTT_PORT);
        registry.add("smartops.mqtt.ingest.client-id", () -> "smartops-platform-itest");
        registry.add("smartops.mqtt.ingest.telemetry-topic", () -> "telemetry/v1/+/+");
        registry.add("smartops.mqtt.ingest.retry-interval-millis", () -> 1000L);
    }

    @BeforeEach
    void clearTelemetry() {
        jdbcTemplate.update("delete from telemetry_records");
        jdbcTemplate.update("delete from gateway_runtime_collectors");
        jdbcTemplate.update("delete from gateway_runtime_status");
    }

    @Test
    void ingestsTelemetryPublishedOnMqttTopic() throws Exception {
        TelemetryEnvelope envelope = new TelemetryEnvelope(
                "project-shanghai-mall",
                "light-panel-01",
                System.currentTimeMillis(),
                List.of(
                        new PointReading("lighting_zone_l1_kw", 63.5, PointQuality.GOOD, "kW", 1.0, 63.5),
                        new PointReading("lighting_zone_l1_state", 1.0, PointQuality.GOOD, "state", 1.0, 1.0)
                )
        );

        try (MqttClient client = new MqttClient("tcp://127.0.0.1:" + MQTT_PORT, "smartops-publisher-itest", new MemoryPersistence())) {
            MqttConnectOptions options = new MqttConnectOptions();
            options.setAutomaticReconnect(true);
            options.setCleanSession(true);
            client.connect(options);
            MqttMessage message = new MqttMessage(objectMapper.writeValueAsBytes(envelope));
            message.setQos(1);
            client.publish("telemetry/v1/project-shanghai-mall/light-panel-01", message);
            client.disconnect();
        }

        waitForTelemetry("lighting_zone_l1_kw");

        assertThat(telemetryStoreService.latestByProject("project-shanghai-mall"))
                .extracting(record -> record.pointCode() + ":" + record.value())
                .contains("lighting_zone_l1_kw:63.5", "lighting_zone_l1_state:1.0");
    }

    @Test
    void ingestsGatewayStatusPublishedOnMqttTopic() throws Exception {
        GatewayRuntimeStatus status = new GatewayRuntimeStatus(
                "gw-sh-mall-01",
                "EDGE_ACTIVE",
                2,
                1,
                System.currentTimeMillis(),
                new GatewayRuntimeConfigSyncStatus("MQTT", "SYNCED", System.currentTimeMillis(), ""),
                List.of(new GatewayRuntimeCollectorStatus(
                        "lighting-modbus-demo",
                        "MODBUS_TCP",
                        true,
                        "RUNNING",
                        System.currentTimeMillis() - 2_000L,
                        System.currentTimeMillis() - 1_000L,
                        3,
                        ""
                ))
        );

        try (MqttClient client = new MqttClient("tcp://127.0.0.1:" + MQTT_PORT, "smartops-status-publisher-itest", new MemoryPersistence())) {
            MqttConnectOptions options = new MqttConnectOptions();
            options.setAutomaticReconnect(true);
            options.setCleanSession(true);
            client.connect(options);
            MqttMessage message = new MqttMessage(objectMapper.writeValueAsBytes(status));
            message.setQos(1);
            client.publish("gateway/v1/gw-sh-mall-01/status", message);
            client.disconnect();
        }

        waitForGatewayStatus("gw-sh-mall-01");

        GatewayRuntimeStatus snapshot = gatewayRuntimeSnapshotService.latest();
        assertThat(snapshot).isNotNull();
        assertThat(snapshot.gatewayId()).isEqualTo("gw-sh-mall-01");
        assertThat(snapshot.configSync().state()).isEqualTo("SYNCED");
        assertThat(snapshot.collectors())
                .extracting(GatewayRuntimeCollectorStatus::collectorId)
                .containsExactly("lighting-modbus-demo");
    }

    @AfterAll
    static void shutdownBroker() {
        BROKER.stopServer();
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
        throw new IllegalStateException("Timed out waiting for MQTT telemetry to be ingested for " + pointCode);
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
        throw new IllegalStateException("Timed out waiting for MQTT gateway status to be ingested for " + gatewayId);
    }

    private static Server startBroker() {
        try {
            Path dataPath = Files.createTempDirectory("smartops-mqtt-platform");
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
            throw new IllegalStateException("Failed to start embedded MQTT broker for platform tests", exception);
        }
    }

    private static String toBrokerPath(Path path) {
        return path.toAbsolutePath().toString().replace('\\', '/');
    }
}
