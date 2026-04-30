package com.smartops.gateway.opcua;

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
public class Plc4xOpcUaCollector implements ProtocolCollector {

    @Override
    public boolean supports(String protocol) {
        return "OPC_UA".equalsIgnoreCase(protocol) || "OPCUA".equalsIgnoreCase(protocol);
    }

    @Override
    public GatewayReadResult collect(GatewayCollectorConfig config) {
        try (PlcConnection connection = new DefaultPlcDriverManager().getConnection(buildConnectionString(config))) {
            if (!connection.getMetadata().isReadSupported()) {
                throw new IllegalStateException("OPC UA connection does not support reads.");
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
            throw new IllegalStateException("OPC UA poll failed for " + config.collectorId() + ": " + exception.getMessage(), exception);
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
                return new WriteResult(false, "OPC UA connection does not support writes");
            }

            Object writeValue = convertValue(value);
            PlcWriteRequest.Builder builder = connection.writeRequestBuilder();
            builder.addTagAddress(pointCode, point.address(), writeValue);

            PlcWriteResponse response = builder.build().execute().get();
            PlcResponseCode code = response.getResponseCode(pointCode);

            if (code == PlcResponseCode.OK) {
                return new WriteResult(true, "OPC UA write successful: " + pointCode + " = " + writeValue);
            }
            return new WriteResult(false, "OPC UA write rejected: " + code.name());
        } catch (Exception exception) {
            return new WriteResult(false, "OPC UA write failed: " + exception.getMessage());
        }
    }

    private String buildConnectionString(GatewayCollectorConfig config) {
        String endpoint = config.endpoint();
        if (endpoint == null || endpoint.isBlank()) {
            throw new IllegalArgumentException("Missing OPC UA endpoint for collector " + config.collectorId());
        }

        String normalized = endpoint.startsWith("opcua:") ? endpoint : endpoint.replaceFirst("^opc\\.tcp://", "opcua:tcp://");
        if (!normalized.startsWith("opcua:")) {
            throw new IllegalArgumentException("Unsupported OPC UA endpoint: " + endpoint);
        }

        List<String> options = new ArrayList<>();
        options.add("discovery=false");
        options.add("security-policy=NONE");
        options.add("message-security=NONE");

        if (config.username() != null && !config.username().isBlank()) {
            options.add("username=" + config.username());
            options.add("password=" + (config.password() == null ? "" : config.password()));
        }

        String separator = normalized.contains("?") ? "&" : "?";
        return normalized + separator + String.join("&", options);
    }

    private double scale(Object rawValue, double scale) {
        if (rawValue instanceof Number number) {
            return number.doubleValue() * scale;
        }
        if (rawValue instanceof Boolean flag) {
            return flag ? scale : 0.0d;
        }
        throw new IllegalArgumentException("Unsupported OPC UA value type: " + rawValue);
    }

    private Object convertValue(Object value) {
        if (value instanceof Number n) {
            double d = n.doubleValue();
            if (d == Math.floor(d) && !Double.isInfinite(d)) return (long) d;
            return d;
        }
        if (value instanceof Boolean) return value;
        try {
            return Long.parseLong(String.valueOf(value));
        } catch (NumberFormatException e) {
            return Double.parseDouble(String.valueOf(value));
        }
    }
}
