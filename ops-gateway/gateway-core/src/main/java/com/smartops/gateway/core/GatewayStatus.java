package com.smartops.gateway.core;

import java.util.List;

public record GatewayStatus(
        String gatewayId,
        String mode,
        int configuredCollectors,
        int activeCollectors,
        long lastPublishedAt,
        GatewayConfigSyncStatus configSync,
        List<CollectorExecutionStatus> collectors
) {
}
