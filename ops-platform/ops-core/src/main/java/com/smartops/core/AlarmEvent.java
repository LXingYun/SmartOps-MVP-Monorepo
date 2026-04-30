package com.smartops.core;

public record AlarmEvent(
        String id,
        String projectId,
        String deviceId,
        String pointCode,
        String title,
        AlarmSeverity severity,
        AlarmStatus status,
        String message,
        long openedAt
) {
}
