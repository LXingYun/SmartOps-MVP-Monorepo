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
import org.apache.plc4x.java.api.messages.PlcWriteRequest;
import org.apache.plc4x.java.api.messages.PlcWriteResponse;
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

    @Override
    public WriteResult write(GatewayCollectorConfig config, String pointCode, Object value) {
        GatewayPointBinding point = config.points().stream()
                .filter(p -> p.pointCode().equals(pointCode))
                .findFirst()
                .orElse(null);

        if (point == null) {
            return new WriteResult(false, "Point " + pointCode + " not found in collector config");
        }

        try (PlcConnection connection = new DefaultPlcDriverManager().getConnection(buildConnectionString(config))) {
            if (!connection.getMetadata().isWriteSupported()) {
                return new WriteResult(false, "Modbus connection does not support writes");
            }

            Object writeValue = convertValue(value, point);
            PlcWriteRequest.Builder builder = connection.writeRequestBuilder();
            builder.addTagAddress(pointCode, point.address(), writeValue);

            PlcWriteResponse response = builder.build().execute().get();
            PlcResponseCode code = response.getResponseCode(pointCode);

            if (code == PlcResponseCode.OK) {
                return new WriteResult(true, "Modbus write successful: " + pointCode + " = " + writeValue);
            }
            return new WriteResult(false, "Modbus write rejected: " + code.name());
        } catch (Exception exception) {
            return new WriteResult(false, "Modbus write failed: " + exception.getMessage());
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

    private Object convertValue(Object value, GatewayPointBinding point) {
        if (point.address().startsWith("coil")) {
            if (value instanceof Number n) return n.intValue() != 0;
            if (value instanceof Boolean b) return b;
            return Boolean.parseBoolean(String.valueOf(value));
        }
        if (value instanceof Number n) return n.intValue();
        try {
            return Integer.parseInt(String.valueOf(value));
        } catch (NumberFormatException e) {
            return (int) Double.parseDouble(String.valueOf(value));
        }
    }
}
