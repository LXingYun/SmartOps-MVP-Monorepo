package com.smartops.gateway.core;

public record CollectorExecutionStatus(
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
