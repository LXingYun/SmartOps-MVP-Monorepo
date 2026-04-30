package com.smartops.api;

import com.smartops.admin.GatewayConfigService;
import com.smartops.core.GatewayCollectorConfig;
import com.smartops.core.GatewayRuntimeCollectorStatus;
import com.smartops.core.GatewayRuntimeConfigSyncStatus;
import com.smartops.core.GatewayRuntimeStatus;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class NeuronExRuntimeService {

    private final NeuronExAdminClient adminClient;
    private final NeuronExProperties properties;
    private final GatewayConfigService gatewayConfigService;
    private final GatewayRuntimeSnapshotService gatewayRuntimeSnapshotService;
    private final NeuronExConfigSyncService configSyncService;
    private final NeuronExRuntimeMapper runtimeMapper;

    public NeuronExRuntimeService(
            NeuronExAdminClient adminClient,
            NeuronExProperties properties,
            GatewayConfigService gatewayConfigService,
            GatewayRuntimeSnapshotService gatewayRuntimeSnapshotService,
            NeuronExConfigSyncService configSyncService,
            NeuronExRuntimeMapper runtimeMapper
    ) {
        this.adminClient = adminClient;
        this.properties = properties;
        this.gatewayConfigService = gatewayConfigService;
        this.gatewayRuntimeSnapshotService = gatewayRuntimeSnapshotService;
        this.configSyncService = configSyncService;
        this.runtimeMapper = runtimeMapper;
    }

    public GatewayRuntimeStatus status() {
        GatewayRuntimeStatus previous = gatewayRuntimeSnapshotService.latest();
        List<GatewayCollectorConfig> collectors = gatewayConfigService.listCollectors();
        long now = System.currentTimeMillis();

        try {
            GatewayRuntimeConfigSyncStatus configSync = previous == null || previous.configSync() == null
                    ? new GatewayRuntimeConfigSyncStatus("NEURONEX", "PENDING", now, "")
                    : previous.configSync();
            GatewayRuntimeStatus status = runtimeMapper.buildStatus(
                    "neuronex",
                    collectors,
                    adminClient.getNodeStates(),
                    configSync,
                    previous,
                    now
            );
            gatewayRuntimeSnapshotService.save(status);
            return status;
        } catch (RuntimeException exception) {
            if (previous != null) {
                return previous;
            }
            return unavailable(exception.getMessage());
        }
    }

    public GatewayRuntimeStatus syncNow() {
        try {
            return configSyncService.syncNow();
        } catch (RuntimeException exception) {
            GatewayRuntimeStatus previous = gatewayRuntimeSnapshotService.latest();
            return previous == null ? unavailable(exception.getMessage()) : previous;
        }
    }

    private GatewayRuntimeStatus unavailable(String errorMessage) {
        return new GatewayRuntimeStatus(
                "neuronex",
                "NEURONEX",
                0,
                0,
                0L,
                new GatewayRuntimeConfigSyncStatus("NEURONEX", "ERROR", System.currentTimeMillis(), errorMessage),
                List.of(new GatewayRuntimeCollectorStatus(
                        "neuronex-runtime",
                        "N/A",
                        false,
                        "ERROR",
                        0L,
                        0L,
                        0,
                        errorMessage
                ))
        );
    }
}
