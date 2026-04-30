package com.smartops.gateway.spi;

import java.util.List;

public record GatewayReadResult(
        String collectorId,
        String protocol,
        String projectId,
        String deviceId,
        long collectedAt,
        List<GatewayPointValue> points
) {
}
