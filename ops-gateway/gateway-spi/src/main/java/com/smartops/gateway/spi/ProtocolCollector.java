package com.smartops.gateway.spi;

public interface ProtocolCollector {

    boolean supports(String protocol);

    GatewayReadResult collect(GatewayCollectorConfig config);
}
