package com.smartops.core;

import java.util.List;

public record TelemetryEnvelope(
        String projectId,
        String deviceId,
        long ts,
        List<PointReading> points
) {
}
