package com.smartops.gateway.core;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/gateway")
public class GatewayController {

    private final GatewaySimulationService gatewaySimulationService;
    private final GatewayPollingService gatewayPollingService;
    private final GatewayCollectorRegistry gatewayCollectorRegistry;

    public GatewayController(
            GatewaySimulationService gatewaySimulationService,
            GatewayPollingService gatewayPollingService,
            GatewayCollectorRegistry gatewayCollectorRegistry
    ) {
        this.gatewaySimulationService = gatewaySimulationService;
        this.gatewayPollingService = gatewayPollingService;
        this.gatewayCollectorRegistry = gatewayCollectorRegistry;
    }

    @GetMapping("/status")
    public GatewayStatus status() {
        return gatewayPollingService.status();
    }

    @PostMapping("/simulate")
    public Map<?, ?> simulate() {
        return gatewaySimulationService.pushDemoTelemetry();
    }

    @PostMapping("/poll")
    public List<Map<String, Object>> pollAll() {
        return gatewayPollingService.collectAllEnabled();
    }

    @PostMapping("/poll/{collectorId}")
    public Map<String, Object> pollCollector(@PathVariable String collectorId) {
        return gatewayPollingService.collectAndPublish(collectorId);
    }

    @PostMapping("/config/sync")
    public GatewayConfigSyncStatus syncConfig() {
        return gatewayCollectorRegistry.refreshNow();
    }
}
