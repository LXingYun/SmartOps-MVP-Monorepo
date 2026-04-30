package com.smartops.core;

public record PointReading(
        String pointCode,
        double value,
        PointQuality quality,
        String unit,
        double scale,
        Double rawValue
) {
}
