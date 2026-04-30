package com.smartops.gateway.core;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class GatewayPollingJob {

    private final GatewayProperties properties;
    private final GatewayPollingService pollingService;

    public GatewayPollingJob(GatewayProperties properties, GatewayPollingService pollingService) {
        this.properties = properties;
        this.pollingService = pollingService;
    }

    @Scheduled(fixedDelayString = "${smartops.gateway.polling.fixed-delay-millis:30000}")
    public void runPollingLoop() {
        if (!properties.getPolling().isEnabled()) {
            return;
        }
        pollingService.collectAllEnabled();
    }
}
