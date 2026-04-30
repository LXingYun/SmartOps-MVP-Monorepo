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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class GatewayTelemetryPublisher {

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
            try {
                return gatewayMqttPublisher.publishTelemetry(result.projectId(), result.deviceId(), payload);
            } catch (RuntimeException mqttFailure) {
                if (!gatewayMqttPublisher.isHttpFallbackEnabled()) {
                    throw mqttFailure;
                }
                Map<String, Object> httpFallback = new LinkedHashMap<>();
                httpFallback.put("mqttError", mqttFailure.getMessage());
                httpFallback.put("httpFallback", publishHttp(payload));
                return httpFallback;
            }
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
        GatewayReadResult result = new GatewayReadResult(
                "demo-simulator",
                "SIMULATION",
                "project-shanghai-mall",
                "light-panel-01",
                System.currentTimeMillis(),
                List.of(
                        new GatewayPointValue("lighting_zone_l1_kw", 74.5, "GOOD", "kW", 1.0, 74.5),
                        new GatewayPointValue("lighting_zone_l1_state", 1.0, "GOOD", "state", 1.0, 1.0),
                        new GatewayPointValue("ahu_supply_temp", 29.4, "GOOD", "C", 1.0, 29.4)
                )
        );
        return publish(result);
    }
}
