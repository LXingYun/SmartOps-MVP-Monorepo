package com.smartops.core;

public record GatewayCollectorPoint(
        String pointCode,
        String address,
        String unit,
        double scale
) {
}
