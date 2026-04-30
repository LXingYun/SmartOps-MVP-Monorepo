package com.smartops.core;

public record EnergySnapshot(
        String projectId,
        double todayKwh,
        double monthKwh,
        double baselineDeltaPercent,
        double anomalyCount
) {
}
