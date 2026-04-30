package com.smartops.control;

public record ControlAuditContext(
        String commandId,
        String projectId,
        String deviceId
) {
}
