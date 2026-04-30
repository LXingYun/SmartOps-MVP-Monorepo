package com.smartops.admin;

import com.smartops.core.GatewayCollectorConfig;
import com.smartops.core.GatewayCollectorPoint;
import com.smartops.core.NeuronExDataType;
import com.smartops.core.NeuronExTagAttribute;
import jakarta.annotation.PostConstruct;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Service
public class GatewayConfigService {

    private static final List<String> SUPPORTED_PROTOCOLS = List.of("MODBUS_TCP", "OPC_UA", "BACNET", "MQTT_BRIDGE");

    private final JdbcTemplate jdbcTemplate;

    public GatewayConfigService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @PostConstruct
    void seedIfEmpty() {
        Integer count = jdbcTemplate.queryForObject("select count(*) from gateway_collectors", Integer.class);
        if (count != null && count > 0) {
            return;
        }

        upsertCollector(new GatewayCollectorConfig(
                "lighting-modbus-demo",
                "MODBUS_TCP",
                "project-shanghai-mall",
                "light-panel-01",
                "modbus-tcp://127.0.0.1:502",
                1,
                "",
                "",
                false,
                30000L,
                "Lighting example prepared for NeuronEX-backed low-risk control points.",
                System.currentTimeMillis(),
                List.of(
                        new GatewayCollectorPoint("lighting_zone_l1_kw", "1!400001", "kW", 1.0, NeuronExDataType.FLOAT, NeuronExTagAttribute.READ),
                        new GatewayCollectorPoint("lighting_zone_l1_state", "1!00001", "state", 1.0, NeuronExDataType.BOOL, NeuronExTagAttribute.READ_WRITE)
                )
        ));

        upsertCollector(new GatewayCollectorConfig(
                "ahu-opcua-demo",
                "OPC_UA",
                "project-shanghai-mall",
                "hvac-system-1",
                "opc.tcp://127.0.0.1:4840",
                null,
                "",
                "",
                false,
                30000L,
                "HVAC example prepared for NeuronEX-backed telemetry collection.",
                System.currentTimeMillis(),
                List.of(
                        new GatewayCollectorPoint("ahu_supply_temp", "ns=2;s=Demo.Dynamic.Scalar.Double", "C", 1.0, NeuronExDataType.DOUBLE, NeuronExTagAttribute.READ)
                )
        ));
    }

    public List<GatewayCollectorConfig> listCollectors() {
        List<CollectorPointRow> rows = jdbcTemplate.query(
                """
                select c.collector_id, c.protocol, c.project_id, c.device_id, c.endpoint, c.unit_id,
                       c.username, c.password, c.enabled, c.poll_interval_millis, c.notes, c.updated_at,
                       p.point_code, p.address, p.unit, p.scale, p.data_type, p.attribute, p.sort_order
                from gateway_collectors c
                left join gateway_collector_points p on p.collector_id = c.collector_id
                order by c.collector_id, p.sort_order
                """,
                (resultSet, rowNum) -> new CollectorPointRow(
                        resultSet.getString("collector_id"),
                        resultSet.getString("protocol"),
                        resultSet.getString("project_id"),
                        resultSet.getString("device_id"),
                        resultSet.getString("endpoint"),
                        (Integer) resultSet.getObject("unit_id"),
                        blankToEmpty(resultSet.getString("username")),
                        blankToEmpty(resultSet.getString("password")),
                        resultSet.getBoolean("enabled"),
                        resultSet.getLong("poll_interval_millis"),
                        blankToEmpty(resultSet.getString("notes")),
                        resultSet.getLong("updated_at"),
                        resultSet.getString("point_code"),
                        resultSet.getString("address"),
                        resultSet.getString("unit"),
                        resultSet.getObject("scale") == null ? null : resultSet.getDouble("scale"),
                        resultSet.getString("data_type"),
                        resultSet.getString("attribute")
                )
        );

        Map<String, CollectorRow> groupedRows = new LinkedHashMap<>();
        for (CollectorPointRow row : rows) {
            CollectorRow collector = groupedRows.computeIfAbsent(row.collectorId(), ignored -> new CollectorRow(
                    row.collectorId(),
                    row.protocol(),
                    row.projectId(),
                    row.deviceId(),
                    row.endpoint(),
                    row.unitId(),
                    row.username(),
                    row.password(),
                    row.enabled(),
                    row.pollIntervalMillis(),
                    row.notes(),
                    row.updatedAt()
            ));

            if (row.pointCode() != null) {
                collector.points.add(new GatewayCollectorPoint(
                        row.pointCode(),
                        row.address(),
                        row.unit(),
                        row.scale() == null ? 1.0d : row.scale(),
                        row.dataType() == null ? null : NeuronExDataType.valueOf(row.dataType()),
                        row.attribute() == null ? null : NeuronExTagAttribute.valueOf(row.attribute())
                ));
            }
        }

        return groupedRows.values().stream()
                .map(CollectorRow::toRecord)
                .sorted(Comparator.comparing(GatewayCollectorConfig::collectorId))
                .toList();
    }

    public GatewayCollectorConfig findCollector(String collectorId) {
        return listCollectors().stream()
                .filter(item -> item.collectorId().equals(collectorId))
                .findFirst()
                .orElse(null);
    }

    public void upsertCollector(GatewayCollectorConfig config) {
        jdbcTemplate.update("delete from gateway_collector_points where collector_id = ?", config.collectorId());
        jdbcTemplate.update("delete from gateway_collectors where collector_id = ?", config.collectorId());

        long updatedAt = System.currentTimeMillis();
        jdbcTemplate.update(
                """
                insert into gateway_collectors
                (collector_id, protocol, project_id, device_id, endpoint, unit_id, username, password, enabled,
                 poll_interval_millis, notes, updated_at)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                config.collectorId(),
                normalizeProtocol(config.protocol()),
                config.projectId(),
                config.deviceId(),
                config.endpoint(),
                config.unitId(),
                blankToNull(config.username()),
                blankToNull(config.password()),
                config.enabled(),
                config.pollIntervalMillis(),
                blankToNull(config.notes()),
                updatedAt
        );

        for (int index = 0; index < config.points().size(); index++) {
            GatewayCollectorPoint point = config.points().get(index);
            jdbcTemplate.update(
                    """
                    insert into gateway_collector_points
                    (collector_id, point_code, address, unit, scale, data_type, attribute, sort_order)
                    values (?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    config.collectorId(),
                    point.pointCode(),
                    point.address(),
                    point.unit(),
                    point.scale(),
                    point.dataType().name(),
                    point.attribute().name(),
                    index
            );
        }
    }

    public GatewayCollectorConfig updateEnabled(String collectorId, boolean enabled) {
        jdbcTemplate.update(
                "update gateway_collectors set enabled = ?, updated_at = ? where collector_id = ?",
                enabled,
                System.currentTimeMillis(),
                collectorId
        );
        return findCollector(collectorId);
    }

    public List<String> validateCollector(GatewayCollectorConfig config) {
        List<String> issues = new ArrayList<>();
        if (config.collectorId() == null || config.collectorId().isBlank()) {
            issues.add("collectorId is required");
        }
        if (config.protocol() == null || config.protocol().isBlank()) {
            issues.add("protocol is required");
        } else if (!SUPPORTED_PROTOCOLS.contains(normalizeProtocol(config.protocol()))) {
            issues.add("unsupported protocol: " + config.protocol());
        }
        if (config.projectId() == null || config.projectId().isBlank()) {
            issues.add("projectId is required");
        }
        if (config.deviceId() == null || config.deviceId().isBlank()) {
            issues.add("deviceId is required");
        }
        if (config.endpoint() == null || config.endpoint().isBlank()) {
            issues.add("endpoint is required");
        }
        if (config.pollIntervalMillis() <= 0) {
            issues.add("pollIntervalMillis must be greater than 0");
        }
        if (config.points() == null || config.points().isEmpty()) {
            issues.add("at least one point is required");
            return issues;
        }

        for (GatewayCollectorPoint point : config.points()) {
            if (point.pointCode() == null || point.pointCode().isBlank()) {
                issues.add("pointCode is required");
            }
            if (point.address() == null || point.address().isBlank()) {
                issues.add("address is required for point " + point.pointCode());
            }
            if (point.dataType() == null) {
                issues.add("dataType is required for point " + point.pointCode());
            }
            if (point.attribute() == null) {
                issues.add("attribute is required for point " + point.pointCode());
            }
        }
        return issues;
    }

    private String normalizeProtocol(String protocol) {
        return protocol.trim().toUpperCase(Locale.ROOT);
    }

    private String blankToEmpty(String value) {
        return value == null ? "" : value;
    }

    private String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private static final class CollectorRow {
        private final String collectorId;
        private final String protocol;
        private final String projectId;
        private final String deviceId;
        private final String endpoint;
        private final Integer unitId;
        private final String username;
        private final String password;
        private final boolean enabled;
        private final long pollIntervalMillis;
        private final String notes;
        private final long updatedAt;
        private final List<GatewayCollectorPoint> points = new ArrayList<>();

        private CollectorRow(
                String collectorId,
                String protocol,
                String projectId,
                String deviceId,
                String endpoint,
                Integer unitId,
                String username,
                String password,
                boolean enabled,
                long pollIntervalMillis,
                String notes,
                long updatedAt
        ) {
            this.collectorId = collectorId;
            this.protocol = protocol;
            this.projectId = projectId;
            this.deviceId = deviceId;
            this.endpoint = endpoint;
            this.unitId = unitId;
            this.username = username;
            this.password = password;
            this.enabled = enabled;
            this.pollIntervalMillis = pollIntervalMillis;
            this.notes = notes;
            this.updatedAt = updatedAt;
        }

        private GatewayCollectorConfig toRecord() {
            return new GatewayCollectorConfig(
                    collectorId,
                    protocol,
                    projectId,
                    deviceId,
                    endpoint,
                    unitId,
                    username,
                    password,
                    enabled,
                    pollIntervalMillis,
                    notes,
                    updatedAt,
                    List.copyOf(points)
            );
        }
    }

    private record CollectorPointRow(
            String collectorId,
            String protocol,
            String projectId,
            String deviceId,
            String endpoint,
            Integer unitId,
            String username,
            String password,
            boolean enabled,
            long pollIntervalMillis,
            String notes,
            long updatedAt,
            String pointCode,
            String address,
            String unit,
            Double scale,
            String dataType,
            String attribute
    ) {
    }
}
