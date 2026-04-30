package com.smartops.api;

import com.smartops.core.GatewayCollectorConfig;
import com.smartops.core.GatewayRuntimeCollectorStatus;
import com.smartops.core.GatewayRuntimeConfigSyncStatus;
import com.smartops.core.GatewayRuntimeStatus;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Component
public class NeuronExRuntimeMapper {

    public GatewayRuntimeStatus buildStatus(
            String gatewayId,
            List<GatewayCollectorConfig> collectors,
            List<NeuronExAdminClient.NeuronExNodeState> nodeStates,
            GatewayRuntimeConfigSyncStatus configSync,
            GatewayRuntimeStatus previous,
            long observedAt
    ) {
        Map<String, NeuronExAdminClient.NeuronExNodeState> nodeStateByName = new HashMap<>();
        for (NeuronExAdminClient.NeuronExNodeState state : nodeStates) {
            nodeStateByName.put(state.node(), state);
        }

        Map<String, GatewayRuntimeCollectorStatus> previousCollectors = new HashMap<>();
        if (previous != null && previous.collectors() != null) {
            for (GatewayRuntimeCollectorStatus collector : previous.collectors()) {
                previousCollectors.put(collector.collectorId(), collector);
            }
        }

        List<GatewayRuntimeCollectorStatus> runtimeCollectors = collectors.stream()
                .map(collector -> collectorStatus(
                        collector,
                        nodeStateByName.get(collector.collectorId()),
                        previousCollectors.get(collector.collectorId()),
                        observedAt
                ))
                .toList();

        int activeCollectors = (int) collectors.stream()
                .filter(GatewayCollectorConfig::enabled)
                .filter(collector -> isManagedProtocol(collector.protocol()))
                .count();

        long lastPublishedAt = runtimeCollectors.stream()
                .mapToLong(GatewayRuntimeCollectorStatus::lastPublishedAt)
                .max()
                .orElse(0L);

        return new GatewayRuntimeStatus(
                gatewayId,
                "NEURONEX",
                collectors.size(),
                activeCollectors,
                lastPublishedAt,
                configSync,
                runtimeCollectors
        );
    }

    private GatewayRuntimeCollectorStatus collectorStatus(
            GatewayCollectorConfig collector,
            NeuronExAdminClient.NeuronExNodeState state,
            GatewayRuntimeCollectorStatus previous,
            long observedAt
    ) {
        if (!isManagedProtocol(collector.protocol())) {
            return new GatewayRuntimeCollectorStatus(
                    collector.collectorId(),
                    collector.protocol(),
                    collector.enabled(),
                    "UNSUPPORTED",
                    previous == null ? 0L : previous.lastCollectedAt(),
                    previous == null ? 0L : previous.lastPublishedAt(),
                    collector.points().size(),
                    "Protocol is not managed by NeuronEX."
            );
        }

        if (!collector.enabled()) {
            return new GatewayRuntimeCollectorStatus(
                    collector.collectorId(),
                    collector.protocol(),
                    false,
                    "STOPPED",
                    previous == null ? 0L : previous.lastCollectedAt(),
                    previous == null ? 0L : previous.lastPublishedAt(),
                    collector.points().size(),
                    ""
            );
        }

        if (state == null) {
            return new GatewayRuntimeCollectorStatus(
                    collector.collectorId(),
                    collector.protocol(),
                    true,
                    previous == null ? "PENDING" : previous.state(),
                    previous == null ? 0L : previous.lastCollectedAt(),
                    previous == null ? 0L : previous.lastPublishedAt(),
                    collector.points().size(),
                    previous == null ? "" : previous.lastError()
            );
        }

        String normalizedState = normalizeState(state);
        String lastError = switch (normalizedState) {
            case "RUNNING", "READY", "STOPPED" -> "";
            case "DISCONNECTED" -> "NeuronEX reports the southbound node as disconnected.";
            default -> "NeuronEX reports the southbound node as not ready.";
        };

        long lastCollectedAt = "RUNNING".equals(normalizedState)
                ? observedAt
                : previous == null ? 0L : previous.lastCollectedAt();
        long lastPublishedAt = "RUNNING".equals(normalizedState)
                ? observedAt
                : previous == null ? 0L : previous.lastPublishedAt();

        return new GatewayRuntimeCollectorStatus(
                collector.collectorId(),
                collector.protocol(),
                true,
                normalizedState,
                lastCollectedAt,
                lastPublishedAt,
                collector.points().size(),
                lastError
        );
    }

    public boolean isManagedProtocol(String protocol) {
        return switch (protocol == null ? "" : protocol.trim().toUpperCase()) {
            case "MODBUS_TCP", "OPC_UA", "BACNET" -> true;
            default -> false;
        };
    }

    private String normalizeState(NeuronExAdminClient.NeuronExNodeState state) {
        if (state.running() == 3 && state.link() == 1) {
            return "RUNNING";
        }
        if (state.link() == 0) {
            return "DISCONNECTED";
        }
        return switch (state.running()) {
            case 1 -> "INIT";
            case 2 -> "READY";
            case 4 -> "STOPPED";
            default -> "UNKNOWN";
        };
    }
}
