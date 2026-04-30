package com.smartops.core;

import java.util.Map;

public record ControlCommand(
        String commandId,
        String projectId,
        String deviceId,
        String pointCode,
        String requestedBy,
        String action,
        Map<String, Object> payload
) {
}
