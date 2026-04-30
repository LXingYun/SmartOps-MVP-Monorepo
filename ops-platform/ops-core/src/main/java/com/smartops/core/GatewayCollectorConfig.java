package com.smartops.core;

import java.util.List;

public record GatewayCollectorConfig(
        String collectorId,
        String protocol,
        String projectId,
        String deviceId,
        String endpoint,
        Integer unitId,
        String username,
        String password,
        boolean enabled,
        long pollIntervalMillis,
        String notes,
        long updatedAt,
        List<GatewayCollectorPoint> points
) {
}
