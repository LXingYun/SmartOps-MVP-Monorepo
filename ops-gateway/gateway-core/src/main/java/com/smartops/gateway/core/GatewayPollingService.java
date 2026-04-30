package com.smartops.gateway.core;

import com.smartops.gateway.spi.GatewayCollectorConfig;
import com.smartops.gateway.spi.GatewayPointBinding;
import com.smartops.gateway.spi.GatewayReadResult;
import com.smartops.gateway.spi.ProtocolCollector;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class GatewayPollingService {

    private final GatewayProperties properties;
    private final GatewayCollectorRegistry collectorRegistry;
    private final GatewayTelemetryPublisher publisher;
    private final List<ProtocolCollector> collectors;
    private final Map<String, RuntimeCollectorState> runtimeStates = new ConcurrentHashMap<>();

    public GatewayPollingService(
            GatewayProperties properties,
            GatewayCollectorRegistry collectorRegistry,
            GatewayTelemetryPublisher publisher,
            List<ProtocolCollector> collectors
    ) {
        this.properties = properties;
        this.collectorRegistry = collectorRegistry;
        this.publisher = publisher;
        this.collectors = collectors;
    }

    public GatewayStatus status() {
        List<GatewayProperties.CollectorDefinition> collectorDefinitions = collectorRegistry.currentCollectors();
        List<CollectorExecutionStatus> collectorStatuses = collectorDefinitions.stream()
                .map(definition -> {
                    RuntimeCollectorState runtime = runtimeStates.getOrDefault(
                            definition.getCollectorId(),
                            RuntimeCollectorState.initial()
                    );
                    return new CollectorExecutionStatus(
                            definition.getCollectorId(),
                            definition.getProtocol(),
                            definition.isEnabled(),
                            runtime.state,
                            runtime.lastCollectedAt,
                            runtime.lastPublishedAt,
                            runtime.pointCount,
                            runtime.lastError
                    );
                })
                .toList();

        long lastPublishedAt = collectorStatuses.stream()
                .mapToLong(CollectorExecutionStatus::lastPublishedAt)
                .max()
                .orElse(0L);

        long activeCollectors = collectorStatuses.stream().filter(CollectorExecutionStatus::enabled).count();

        return new GatewayStatus(
                properties.getGatewayId(),
                properties.getPolling().isEnabled() ? "COLLECTING" : "MANUAL",
                collectorStatuses.size(),
                (int) activeCollectors,
                lastPublishedAt,
                collectorRegistry.syncStatus(),
                collectorStatuses
        );
    }

    public List<Map<String, Object>> collectAllEnabled() {
        List<Map<String, Object>> published = new ArrayList<>();
        for (GatewayProperties.CollectorDefinition definition : collectorRegistry.currentCollectors()) {
            if (!definition.isEnabled()) {
                continue;
            }
            published.add(collectAndPublish(definition.getCollectorId()));
        }
        return published;
    }

    public Map<String, Object> collectAndPublish(String collectorId) {
        GatewayProperties.CollectorDefinition definition = collectorRegistry.currentCollectors().stream()
                .filter(item -> collectorId.equals(item.getCollectorId()))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown collector: " + collectorId));

        ProtocolCollector collector = collectors.stream()
                .filter(item -> item.supports(definition.getProtocol()))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("No collector available for protocol: " + definition.getProtocol()));

        RuntimeCollectorState runtime = runtimeStates.computeIfAbsent(collectorId, ignored -> RuntimeCollectorState.initial());
        runtime.state = "READING";
        runtime.lastError = "";

        try {
            GatewayReadResult result = collector.collect(toCollectorConfig(definition));
            runtime.lastCollectedAt = result.collectedAt();
            runtime.pointCount = result.points().size();
            Map<?, ?> published = publisher.publish(result);
            runtime.lastPublishedAt = System.currentTimeMillis();
            runtime.state = "PUBLISHED";
            publisher.publishStatus(status());

            Map<String, Object> response = new LinkedHashMap<>();
            response.put("collectorId", result.collectorId());
            response.put("protocol", result.protocol());
            response.put("projectId", result.projectId());
            response.put("deviceId", result.deviceId());
            response.put("pointCount", result.points().size());
            response.put("publishedAt", runtime.lastPublishedAt);
            response.put("platformResponse", published);
            return response;
        } catch (RuntimeException exception) {
            runtime.state = "ERROR";
            runtime.lastError = exception.getMessage();
            publisher.publishStatus(status());
            throw exception;
        }
    }

    private GatewayCollectorConfig toCollectorConfig(GatewayProperties.CollectorDefinition definition) {
        List<GatewayPointBinding> points = definition.getPoints().stream()
                .map(point -> new GatewayPointBinding(
                        point.getPointCode(),
                        point.getAddress(),
                        point.getUnit(),
                        point.getScale()
                ))
                .toList();

        return new GatewayCollectorConfig(
                definition.getCollectorId(),
                normalizeProtocol(definition.getProtocol()),
                definition.getProjectId(),
                definition.getDeviceId(),
                definition.getEndpoint(),
                definition.getUnitId(),
                definition.getUsername(),
                definition.getPassword(),
                definition.isEnabled(),
                points
        );
    }

    private String normalizeProtocol(String protocol) {
        return protocol == null ? "" : protocol.trim().toUpperCase(Locale.ROOT);
    }

    private static final class RuntimeCollectorState {
        private String state;
        private long lastCollectedAt;
        private long lastPublishedAt;
        private int pointCount;
        private String lastError;

        private static RuntimeCollectorState initial() {
            RuntimeCollectorState state = new RuntimeCollectorState();
            state.state = "IDLE";
            state.lastCollectedAt = 0L;
            state.lastPublishedAt = 0L;
            state.pointCount = 0;
            state.lastError = "";
            return state;
        }
    }
}
