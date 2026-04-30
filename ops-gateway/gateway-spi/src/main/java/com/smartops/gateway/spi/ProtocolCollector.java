package com.smartops.gateway.spi;

public interface ProtocolCollector {

    boolean supports(String protocol);

    GatewayReadResult collect(GatewayCollectorConfig config);

    default WriteResult write(GatewayCollectorConfig config, String pointCode, Object value) {
        return new WriteResult(false, "write not supported by this driver");
    }

    record WriteResult(boolean success, String message) {}
}
