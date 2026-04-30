package com.smartops.gateway.core;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
public class GatewayHeartbeatService {

    private static final Logger log = LoggerFactory.getLogger(GatewayHeartbeatService.class);

    private final GatewayProperties properties;
    private final GatewayTelemetryPublisher publisher;
    private final GatewayPollingService pollingService;

    public GatewayHeartbeatService(
            GatewayProperties properties,
            GatewayTelemetryPublisher publisher,
            GatewayPollingService pollingService
    ) {
        this.properties = properties;
        this.publisher = publisher;
        this.pollingService = pollingService;
    }

    @Scheduled(fixedDelayString = "${smartops.gateway.heartbeat.interval-millis:30000}")
    public void publishHeartbeat() {
        if (!properties.getMqtt().isEnabled()) {
            return;
        }
        try {
            GatewayStatus status = pollingService.status();
            publisher.publishStatus(status);
            log.debug("Gateway heartbeat published for {}", properties.getGatewayId());
        } catch (Exception exception) {
            log.warn("Failed to publish gateway heartbeat: {}", exception.getMessage());
        }
    }
}
