package com.smartops.core;

public record GatewayRuntimeCollectorStatus(
        String collectorId,
        String protocol,
        boolean enabled,
        String state,
        long lastCollectedAt,
        long lastPublishedAt,
        int pointCount,
        String lastError
) {
}
