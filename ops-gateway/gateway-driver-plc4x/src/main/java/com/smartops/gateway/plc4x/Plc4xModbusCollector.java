package com.smartops.gateway.plc4x;

import com.smartops.gateway.spi.GatewayCollectorConfig;
import com.smartops.gateway.spi.GatewayPointBinding;
import com.smartops.gateway.spi.GatewayPointValue;
import com.smartops.gateway.spi.GatewayReadResult;
import com.smartops.gateway.spi.ProtocolCollector;
import org.apache.plc4x.java.DefaultPlcDriverManager;
import org.apache.plc4x.java.api.PlcConnection;
import org.apache.plc4x.java.api.messages.PlcReadRequest;
import org.apache.plc4x.java.api.messages.PlcReadResponse;
import org.apache.plc4x.java.api.types.PlcResponseCode;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

@Component
public class Plc4xModbusCollector implements ProtocolCollector {

    @Override
    public boolean supports(String protocol) {
        return "MODBUS_TCP".equalsIgnoreCase(protocol) || "MODBUS".equalsIgnoreCase(protocol);
    }

    @Override
    public GatewayReadResult collect(GatewayCollectorConfig config) {
        try (PlcConnection connection = new DefaultPlcDriverManager().getConnection(buildConnectionString(config))) {
            if (!connection.getMetadata().isReadSupported()) {
                throw new IllegalStateException("Modbus connection does not support reads.");
            }

            PlcReadRequest.Builder builder = connection.readRequestBuilder();
            for (GatewayPointBinding point : config.points()) {
                builder.addTagAddress(point.pointCode(), point.address());
            }

            PlcReadResponse response = builder.build().execute().get();
            List<GatewayPointValue> pointValues = new ArrayList<>();

            for (GatewayPointBinding point : config.points()) {
                PlcResponseCode code = response.getResponseCode(point.pointCode());
                if (code != PlcResponseCode.OK) {
                    throw new IllegalStateException("Read failed for " + point.pointCode() + ": " + code.name());
                }

                Object rawValue = response.getObject(point.pointCode());
                pointValues.add(new GatewayPointValue(
                        point.pointCode(),
                        scale(rawValue, point.scale()),
                        "GOOD",
                        point.unit(),
                        point.scale(),
                        rawValue
                ));
            }

            return new GatewayReadResult(
                    config.collectorId(),
                    config.protocol(),
                    config.projectId(),
                    config.deviceId(),
                    System.currentTimeMillis(),
                    pointValues
            );
        } catch (Exception exception) {
            throw new IllegalStateException("Modbus poll failed for " + config.collectorId() + ": " + exception.getMessage(), exception);
        }
    }

    private String buildConnectionString(GatewayCollectorConfig config) {
        String endpoint = config.endpoint();
        if (endpoint == null || endpoint.isBlank()) {
            throw new IllegalArgumentException("Missing Modbus endpoint for collector " + config.collectorId());
        }

        if (config.unitId() == null) {
            return endpoint;
        }

        String separator = endpoint.contains("?") ? "&" : "?";
        return endpoint + separator + "default-unit-identifier=" + config.unitId();
    }

    private double scale(Object rawValue, double scale) {
        if (rawValue instanceof Number number) {
            return number.doubleValue() * scale;
        }
        if (rawValue instanceof Boolean flag) {
            return flag ? scale : 0.0d;
        }
        throw new IllegalArgumentException("Unsupported Modbus value type: " + rawValue);
    }
}
