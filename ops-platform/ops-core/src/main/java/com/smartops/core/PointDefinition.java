package com.smartops.core;

public record PointDefinition(
        String pointCode,
        String deviceId,
        String projectId,
        String displayName,
        String unit,
        double scale,
        Double highThreshold,
        Double lowThreshold,
        boolean lowRiskWritable,
        EnergyAggregationMode energyAggregationMode,
        boolean includeInEnergy,
        Double baselineDailyKwh
) {
    public PointDefinition {
        energyAggregationMode = energyAggregationMode == null ? EnergyAggregationMode.NONE : energyAggregationMode;
        baselineDailyKwh = baselineDailyKwh == null || baselineDailyKwh < 0 ? 0.0 : baselineDailyKwh;
    }

    public PointDefinition(
            String pointCode,
            String deviceId,
            String projectId,
            String displayName,
            String unit,
            double scale,
            Double highThreshold,
            Double lowThreshold,
            boolean lowRiskWritable
    ) {
        this(
                pointCode,
                deviceId,
                projectId,
                displayName,
                unit,
                scale,
                highThreshold,
                lowThreshold,
                lowRiskWritable,
                EnergyAggregationMode.NONE,
                false,
                null
        );
    }
}
