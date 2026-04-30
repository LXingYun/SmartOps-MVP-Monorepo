package com.smartops.gateway.spi;

public record GatewayPointValue(
        String pointCode,
        double value,
        String quality,
        String unit,
        double scale,
        Object rawValue
) {
}
