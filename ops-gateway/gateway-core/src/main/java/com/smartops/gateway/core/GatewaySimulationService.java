package com.smartops.gateway.core;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.Map;

@Service
public class GatewaySimulationService {

    private static final Logger log = LoggerFactory.getLogger(GatewaySimulationService.class);

    private final GatewayTelemetryPublisher publisher;
    private final boolean autoSimulationEnabled;

    public GatewaySimulationService(
            GatewayTelemetryPublisher publisher,
            @Value("${smartops.gateway.simulation.enabled:false}") boolean autoSimulationEnabled
    ) {
        this.publisher = publisher;
        this.autoSimulationEnabled = autoSimulationEnabled;
    }

    @Scheduled(fixedDelayString = "${smartops.gateway.simulation.interval-millis:30000}")
    public void autoPublish() {
        if (!autoSimulationEnabled) {
            return;
        }
        try {
            publisher.publishDemoTelemetry();
            log.debug("Auto-simulation telemetry published");
        } catch (Exception exception) {
            log.warn("Auto-simulation publish failed: {}", exception.getMessage());
        }
    }

    public Map<?, ?> pushDemoTelemetry() {
        return publisher.publishDemoTelemetry();
    }
}
