package com.smartops.gateway.bacnet;

public record BacnetDriverDescriptor(
        String phase,
        String integrationMode,
        String deliveryRisk
) {
}
