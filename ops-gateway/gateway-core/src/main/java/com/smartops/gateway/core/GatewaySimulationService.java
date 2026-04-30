package com.smartops.gateway.core;

import org.springframework.stereotype.Service;

import java.util.Map;

@Service
public class GatewaySimulationService {

    private final GatewayTelemetryPublisher publisher;

    public GatewaySimulationService(GatewayTelemetryPublisher publisher) {
        this.publisher = publisher;
    }

    public Map<?, ?> pushDemoTelemetry() {
        return publisher.publishDemoTelemetry();
    }
}
