package com.smartops.gateway.core;

import com.smartops.gateway.spi.GatewayReadResult;
import com.smartops.gateway.spi.GatewayPointValue;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.http.MediaType;
import org.springframework.http.RequestEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.net.URI;
import java.time.Duration;
import java.time.LocalTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicLong;

@Service
public class GatewayTelemetryPublisher {

    private static final AtomicLong chillerKwhAccumulator = new AtomicLong(482000); // starting cumulative kWh * 100

    private final RestTemplate restTemplate;
    private final GatewayProperties properties;
    private final GatewayMqttPublisher gatewayMqttPublisher;

    public GatewayTelemetryPublisher(
            RestTemplateBuilder builder,
            GatewayProperties properties,
            GatewayMqttPublisher gatewayMqttPublisher
    ) {
        this.restTemplate = builder
                .setConnectTimeout(Duration.ofSeconds(5))
                .setReadTimeout(Duration.ofSeconds(10))
                .build();
        this.properties = properties;
        this.gatewayMqttPublisher = gatewayMqttPublisher;
    }

    public Map<?, ?> publish(GatewayReadResult result) {
        Map<String, Object> payload = Map.of(
                "projectId", result.projectId(),
                "deviceId", result.deviceId(),
                "ts", result.collectedAt(),
                "points", result.points().stream()
                        .map(point -> Map.of(
                                "pointCode", point.pointCode(),
                                "value", point.value(),
                                "quality", point.quality(),
                                "unit", point.unit(),
                                "scale", point.scale(),
                                "rawValue", point.rawValue()
                        ))
                        .toList()
        );

        if (gatewayMqttPublisher.isEnabled()) {
            return gatewayMqttPublisher.publishTelemetry(result.projectId(), result.deviceId(), payload);
        }

        return publishHttp(payload);
    }

    public void publishStatus(GatewayStatus status) {
        try {
            gatewayMqttPublisher.publishStatus(status);
        } catch (RuntimeException exception) {
            // Status publishing should not break telemetry delivery.
        }
    }

    private Map<?, ?> publishHttp(Map<String, Object> payload) {
        RequestEntity<Map<String, Object>> request = RequestEntity
                .post(URI.create(properties.getPlatformBaseUrl() + "/api/telemetry"))
                .contentType(MediaType.APPLICATION_JSON)
                .body(payload);

        try {
            return restTemplate.exchange(request, Map.class).getBody();
        } catch (RestClientException exception) {
            throw new IllegalStateException("Failed to publish telemetry over HTTP: " + exception.getMessage(), exception);
        }
    }

    public Map<?, ?> publishDemoTelemetry() {
        int hour = LocalTime.now().getHour();
        ThreadLocalRandom rng = ThreadLocalRandom.current();

        // Lighting power: sine wave around 75 kW, peaks at noon, low at night
        double lightingKw = 75 + 15 * Math.sin((hour - 6) * Math.PI / 12) + rng.nextDouble(-3, 3);
        if (hour < 6 || hour > 23) lightingKw = 5 + rng.nextDouble(0, 3); // overnight standby
        lightingKw = Math.max(0, lightingKw);

        // Lighting state: on during business hours
        double lightingState = (hour >= 6 && hour <= 23) ? 1.0 : 0.0;

        // AHU supply temp: higher during day, lower at night
        double ahuTemp = 24 + 5 * Math.sin((hour - 6) * Math.PI / 14) + rng.nextDouble(-0.5, 0.5);
        if (hour < 6 || hour > 22) ahuTemp = 20 + rng.nextDouble(-1, 1);

        // Chiller cumulative kWh: monotonically increasing
        long chillerRaw = chillerKwhAccumulator.addAndGet(rng.nextLong(50, 300));
        double chillerKwh = chillerRaw / 100.0;

        // Chiller instantaneous power
        double chillerKw = 120 + 40 * Math.sin((hour - 6) * Math.PI / 12) + rng.nextDouble(-5, 5);
        if (hour < 6 || hour > 22) chillerKw = 10 + rng.nextDouble(0, 5);
        chillerKw = Math.max(0, chillerKw);

        GatewayReadResult lightingResult = new GatewayReadResult(
                "demo-simulator", "SIMULATION",
                "project-shanghai-mall", "light-panel-01",
                System.currentTimeMillis(),
                List.of(
                        new GatewayPointValue("lighting_zone_l1_kw", Math.round(lightingKw * 10.0) / 10.0, "GOOD", "kW", 1.0, lightingKw),
                        new GatewayPointValue("lighting_zone_l1_state", lightingState, "GOOD", "state", 1.0, lightingState),
                        new GatewayPointValue("ahu_supply_temp", Math.round(ahuTemp * 10.0) / 10.0, "GOOD", "C", 1.0, ahuTemp)
                )
        );

        GatewayReadResult chillerResult = new GatewayReadResult(
                "demo-simulator", "SIMULATION",
                "project-shanghai-mall", "meter-chiller-01",
                System.currentTimeMillis(),
                List.of(
                        new GatewayPointValue("chiller_01_kwh_total", Math.round(chillerKwh * 100.0) / 100.0, "GOOD", "kWh", 1.0, chillerKwh),
                        new GatewayPointValue("meter_chiller_01_kw", Math.round(chillerKw * 10.0) / 10.0, "GOOD", "kW", 1.0, chillerKw)
                )
        );

        publish(chillerResult);
        return publish(lightingResult);
    }
}
