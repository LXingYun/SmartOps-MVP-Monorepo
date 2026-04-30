package com.smartops.core;

import java.util.List;

public record GatewayRuntimeStatus(
        String gatewayId,
        String mode,
        int configuredCollectors,
        int activeCollectors,
        long lastPublishedAt,
        GatewayRuntimeConfigSyncStatus configSync,
        List<GatewayRuntimeCollectorStatus> collectors
) {
}
