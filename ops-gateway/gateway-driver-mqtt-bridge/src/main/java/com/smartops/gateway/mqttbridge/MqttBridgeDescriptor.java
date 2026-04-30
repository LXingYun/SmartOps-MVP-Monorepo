package com.smartops.gateway.mqttbridge;

public record MqttBridgeDescriptor(
        String bridgeName,
        String upstreamContract,
        boolean productionRecommended
) {
}
