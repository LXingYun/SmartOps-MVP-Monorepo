package com.smartops.core;

public record GatewayRuntimeConfigSyncStatus(
        String source,
        String state,
        long lastSyncedAt,
        String lastError
) {
}
