package com.smartops.api;

import com.smartops.core.GatewayRuntimeCollectorStatus;
import com.smartops.core.GatewayRuntimeConfigSyncStatus;
import com.smartops.core.GatewayRuntimeStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
public class GatewayRuntimeSnapshotService {

    private final JdbcTemplate jdbcTemplate;

    public GatewayRuntimeSnapshotService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public void save(GatewayRuntimeStatus status) {
        GatewayRuntimeConfigSyncStatus configSync = status.configSync() == null
                ? new GatewayRuntimeConfigSyncStatus("MQTT", "UNKNOWN", 0L, "")
                : status.configSync();
        List<GatewayRuntimeCollectorStatus> collectors = status.collectors() == null ? List.of() : status.collectors();

        jdbcTemplate.update("delete from gateway_runtime_status where gateway_id = ?", status.gatewayId());
        jdbcTemplate.update(
                """
                insert into gateway_runtime_status
                (gateway_id, mode, configured_collectors, active_collectors, last_published_at,
                 config_sync_source, config_sync_state, config_sync_last_synced_at, config_sync_last_error, updated_at)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                status.gatewayId(),
                status.mode(),
                status.configuredCollectors(),
                status.activeCollectors(),
                status.lastPublishedAt(),
                configSync.source(),
                configSync.state(),
                configSync.lastSyncedAt(),
                configSync.lastError(),
                System.currentTimeMillis()
        );

        jdbcTemplate.update("delete from gateway_runtime_collectors where gateway_id = ?", status.gatewayId());
        for (GatewayRuntimeCollectorStatus collector : collectors) {
            jdbcTemplate.update(
                    """
                    insert into gateway_runtime_collectors
                    (gateway_id, collector_id, protocol, enabled, state, last_collected_at, last_published_at, point_count, last_error)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?)
                    """,
                    status.gatewayId(),
                    collector.collectorId(),
                    collector.protocol(),
                    collector.enabled(),
                    collector.state(),
                    collector.lastCollectedAt(),
                    collector.lastPublishedAt(),
                    collector.pointCount(),
                    collector.lastError()
            );
        }
    }

    public GatewayRuntimeStatus latest() {
        List<GatewayRuntimeStatus> results = jdbcTemplate.query(
                """
                select gateway_id, mode, configured_collectors, active_collectors, last_published_at,
                       config_sync_source, config_sync_state, config_sync_last_synced_at, config_sync_last_error
                from gateway_runtime_status
                order by updated_at desc
                limit 1
                """,
                (rs, rowNum) -> new GatewayRuntimeStatus(
                        rs.getString("gateway_id"),
                        rs.getString("mode"),
                        rs.getInt("configured_collectors"),
                        rs.getInt("active_collectors"),
                        rs.getLong("last_published_at"),
                        new GatewayRuntimeConfigSyncStatus(
                                rs.getString("config_sync_source"),
                                rs.getString("config_sync_state"),
                                rs.getLong("config_sync_last_synced_at"),
                                rs.getString("config_sync_last_error")
                        ),
                        loadCollectors(rs.getString("gateway_id"))
                )
        );
        return results.isEmpty() ? null : results.get(0);
    }

    private List<GatewayRuntimeCollectorStatus> loadCollectors(String gatewayId) {
        return jdbcTemplate.query(
                """
                select collector_id, protocol, enabled, state, last_collected_at, last_published_at, point_count, last_error
                from gateway_runtime_collectors
                where gateway_id = ?
                order by collector_id
                """,
                (rs, rowNum) -> new GatewayRuntimeCollectorStatus(
                        rs.getString("collector_id"),
                        rs.getString("protocol"),
                        rs.getBoolean("enabled"),
                        rs.getString("state"),
                        rs.getLong("last_collected_at"),
                        rs.getLong("last_published_at"),
                        rs.getInt("point_count"),
                        rs.getString("last_error")
                ),
                gatewayId
        );
    }
}
