package com.smartops.gateway.core;

import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

@Service
public class GatewayCollectorRegistry {

    private final GatewayProperties properties;
    private final PlatformGatewayConfigClient platformGatewayConfigClient;

    private volatile List<GatewayProperties.CollectorDefinition> collectors = List.of();
    private volatile GatewayCollectorSource source = GatewayCollectorSource.LOCAL_FALLBACK;
    private volatile String state = "INITIALIZING";
    private volatile long lastSyncedAt = 0L;
    private volatile String lastError = "";

    public GatewayCollectorRegistry(
            GatewayProperties properties,
            PlatformGatewayConfigClient platformGatewayConfigClient
    ) {
        this.properties = properties;
        this.platformGatewayConfigClient = platformGatewayConfigClient;
    }

    @PostConstruct
    void initialize() {
        refreshNow();
    }

    public synchronized List<GatewayProperties.CollectorDefinition> currentCollectors() {
        refreshIfStale();
        return collectors;
    }

    public synchronized GatewayConfigSyncStatus syncStatus() {
        return new GatewayConfigSyncStatus(source, state, lastSyncedAt, lastError);
    }

    public synchronized GatewayConfigSyncStatus refreshNow() {
        GatewayProperties.RemoteConfig remoteConfig = properties.getRemoteConfig();
        if (!remoteConfig.isEnabled()) {
            loadLocalFallback("Remote sync disabled.");
            return syncStatus();
        }

        try {
            List<GatewayProperties.CollectorDefinition> remoteCollectors = platformGatewayConfigClient.listCollectors();
            collectors = copyCollectors(remoteCollectors);
            source = GatewayCollectorSource.PLATFORM;
            state = "SYNCED";
            lastError = "";
            lastSyncedAt = System.currentTimeMillis();
            return syncStatus();
        } catch (RuntimeException exception) {
            if (remoteConfig.isLocalFallbackEnabled()) {
                loadLocalFallback(exception.getMessage());
                return syncStatus();
            }
            source = GatewayCollectorSource.PLATFORM;
            state = "ERROR";
            lastError = exception.getMessage();
            lastSyncedAt = System.currentTimeMillis();
            throw exception;
        }
    }

    private void refreshIfStale() {
        GatewayProperties.RemoteConfig remoteConfig = properties.getRemoteConfig();
        long now = System.currentTimeMillis();
        if (!remoteConfig.isEnabled()) {
            if (collectors.isEmpty()) {
                loadLocalFallback("Remote sync disabled.");
            }
            return;
        }

        if (lastSyncedAt == 0L || now - lastSyncedAt >= remoteConfig.getSyncIntervalMillis()) {
            refreshNow();
        }
    }

    private void loadLocalFallback(String errorMessage) {
        collectors = copyCollectors(properties.getCollectors());
        source = GatewayCollectorSource.LOCAL_FALLBACK;
        state = "FALLBACK";
        lastError = errorMessage == null ? "" : errorMessage;
        lastSyncedAt = System.currentTimeMillis();
    }

    private List<GatewayProperties.CollectorDefinition> copyCollectors(List<GatewayProperties.CollectorDefinition> definitions) {
        List<GatewayProperties.CollectorDefinition> copy = new ArrayList<>();
        for (GatewayProperties.CollectorDefinition definition : definitions) {
            GatewayProperties.CollectorDefinition next = new GatewayProperties.CollectorDefinition();
            next.setCollectorId(definition.getCollectorId());
            next.setProtocol(definition.getProtocol());
            next.setProjectId(definition.getProjectId());
            next.setDeviceId(definition.getDeviceId());
            next.setEndpoint(definition.getEndpoint());
            next.setUnitId(definition.getUnitId());
            next.setUsername(definition.getUsername());
            next.setPassword(definition.getPassword());
            next.setEnabled(definition.isEnabled());

            List<GatewayProperties.PointDefinition> points = new ArrayList<>();
            for (GatewayProperties.PointDefinition point : definition.getPoints()) {
                GatewayProperties.PointDefinition nextPoint = new GatewayProperties.PointDefinition();
                nextPoint.setPointCode(point.getPointCode());
                nextPoint.setAddress(point.getAddress());
                nextPoint.setUnit(point.getUnit());
                nextPoint.setScale(point.getScale());
                points.add(nextPoint);
            }
            next.setPoints(points);
            copy.add(next);
        }
        return List.copyOf(copy);
    }
}
