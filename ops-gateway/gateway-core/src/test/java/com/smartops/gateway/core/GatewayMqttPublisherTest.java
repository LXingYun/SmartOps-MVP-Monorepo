package com.smartops.gateway.core;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.moquette.BrokerConstants;
import io.moquette.broker.Server;
import io.moquette.broker.config.MemoryConfig;
import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken;
import org.eclipse.paho.client.mqttv3.MqttCallback;
import org.eclipse.paho.client.mqttv3.MqttClient;
import org.eclipse.paho.client.mqttv3.MqttConnectOptions;
import org.eclipse.paho.client.mqttv3.MqttException;
import org.eclipse.paho.client.mqttv3.MqttMessage;
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(classes = GatewayApplication.class)
class GatewayMqttPublisherTest {

    private static final int MQTT_PORT = 18885;
    private static final Server BROKER = startBroker();

    @Autowired
    private GatewaySimulationService gatewaySimulationService;

    @Autowired
    private GatewayTelemetryPublisher gatewayTelemetryPublisher;

    @Autowired
    private GatewayPollingService gatewayPollingService;

    @Autowired
    private ObjectMapper objectMapper;

    @DynamicPropertySource
    static void mqttProperties(DynamicPropertyRegistry registry) {
        registry.add("smartops.gateway.remote-config.enabled", () -> false);
        registry.add("smartops.gateway.polling.enabled", () -> false);
        registry.add("smartops.gateway.mqtt.enabled", () -> true);
        registry.add("smartops.gateway.mqtt.broker-url", () -> "tcp://127.0.0.1:" + MQTT_PORT);
        registry.add("smartops.gateway.mqtt.client-id", () -> "smartops-gateway-itest");
        registry.add("smartops.gateway.mqtt.http-fallback-enabled", () -> false);
    }

    @Test
    void publishesTelemetryAndStatusOverMqtt() throws Exception {
        CountDownLatch latch = new CountDownLatch(2);
        AtomicReference<String> telemetryPayload = new AtomicReference<>();
        AtomicReference<String> statusPayload = new AtomicReference<>();

        try (MqttClient subscriber = new MqttClient("tcp://127.0.0.1:" + MQTT_PORT, "smartops-gateway-subscriber", new MemoryPersistence())) {
            MqttConnectOptions options = new MqttConnectOptions();
            options.setAutomaticReconnect(true);
            options.setCleanSession(true);
            subscriber.setCallback(new MqttCallback() {
                @Override
                public void connectionLost(Throwable cause) {
                }

                @Override
                public void messageArrived(String topic, MqttMessage message) {
                    String payload = new String(message.getPayload(), StandardCharsets.UTF_8);
                    if (topic.startsWith("telemetry/v1/")) {
                        telemetryPayload.set(payload);
                    }
                    if (topic.startsWith("gateway/v1/")) {
                        statusPayload.set(payload);
                    }
                    latch.countDown();
                }

                @Override
                public void deliveryComplete(IMqttDeliveryToken token) {
                }
            });
            subscriber.connect(options);
            subscriber.subscribe("telemetry/v1/+/+", 1);
            subscriber.subscribe("gateway/v1/+/status", 1);

            Map<?, ?> publishResult = gatewaySimulationService.pushDemoTelemetry();
            gatewayTelemetryPublisher.publishStatus(gatewayPollingService.status());

            assertThat(publishResult.get("transport")).isEqualTo("MQTT");
            assertThat(latch.await(8, TimeUnit.SECONDS)).isTrue();

            Map<?, ?> telemetry = objectMapper.readValue(telemetryPayload.get(), Map.class);
            Map<?, ?> status = objectMapper.readValue(statusPayload.get(), Map.class);

            assertThat(telemetry.get("projectId")).isEqualTo("project-shanghai-mall");
            assertThat(telemetry.get("deviceId")).isEqualTo("light-panel-01");
            assertThat(((java.util.List<?>) telemetry.get("points"))).hasSize(3);
            assertThat(status.get("gatewayId")).isEqualTo("gw-sh-mall-01");

            subscriber.disconnect();
        }
    }

    @AfterAll
    static void shutdownBroker() {
        BROKER.stopServer();
    }

    private static Server startBroker() {
        try {
            Path dataPath = Files.createTempDirectory("smartops-mqtt-gateway");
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
            throw new IllegalStateException("Failed to start embedded MQTT broker for gateway tests", exception);
        }
    }

    private static String toBrokerPath(Path path) {
        return path.toAbsolutePath().toString().replace('\\', '/');
    }
}
