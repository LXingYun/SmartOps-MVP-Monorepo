package com.smartops.gateway.spi;

public record GatewayPointBinding(
        String pointCode,
        String address,
        String unit,
        double scale
) {
}
