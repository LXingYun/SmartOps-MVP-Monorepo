package com.smartops.gateway.core;

public record GatewayConfigSyncStatus(
        GatewayCollectorSource source,
        String state,
        long lastSyncedAt,
        String lastError
) {
}
