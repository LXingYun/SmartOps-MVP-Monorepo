package com.smartops.gateway.spi;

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
        List<GatewayPointBinding> points
) {
}
