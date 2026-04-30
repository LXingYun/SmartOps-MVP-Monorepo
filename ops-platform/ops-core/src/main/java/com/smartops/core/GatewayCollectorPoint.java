package com.smartops.core;

public record GatewayCollectorPoint(
        String pointCode,
        String address,
        String unit,
        double scale,
        NeuronExDataType dataType,
        NeuronExTagAttribute attribute
) {
    public GatewayCollectorPoint {
        dataType = dataType == null ? NeuronExDataType.FLOAT : dataType;
        attribute = attribute == null ? NeuronExTagAttribute.READ : attribute;
    }
}
