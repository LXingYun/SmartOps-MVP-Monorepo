package com.smartops.core;

public record TelemetryRecord(
        String projectId,
        String deviceId,
        String pointCode,
        long ts,
        double value,
        PointQuality quality,
        String unit
) {
}
