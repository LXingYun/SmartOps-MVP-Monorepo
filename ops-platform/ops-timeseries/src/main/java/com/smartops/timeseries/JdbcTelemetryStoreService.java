package com.smartops.timeseries;

import com.smartops.core.PointQuality;
import com.smartops.core.TelemetryEnvelope;
import com.smartops.core.TelemetryRecord;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.List;

@Service
@ConditionalOnProperty(prefix = "smartops.tdengine", name = "enabled", havingValue = "false", matchIfMissing = true)
public class JdbcTelemetryStoreService extends AbstractTelemetryStoreService {

    private final JdbcTemplate jdbcTemplate;

    public JdbcTelemetryStoreService(@Qualifier("jdbcTemplate") JdbcTemplate jdbcTemplate) {
        super(jdbcTemplate);
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void save(TelemetryEnvelope envelope) {
        envelope.points().forEach(point -> {
            try {
                jdbcTemplate.update(
                        """
                        insert into telemetry_records (project_id, device_id, point_code, ts, reading_value, quality, unit)
                        values (?, ?, ?, ?, ?, ?, ?)
                        """,
                        envelope.projectId(),
                        envelope.deviceId(),
                        point.pointCode(),
                        envelope.ts(),
                        point.value() * point.scale(),
                        point.quality().name(),
                        point.unit()
                );
            } catch (DuplicateKeyException ignored) {
                jdbcTemplate.update(
                        "update telemetry_records set reading_value = ?, quality = ?, unit = ? where project_id = ? and device_id = ? and point_code = ? and ts = ?",
                        point.value() * point.scale(),
                        point.quality().name(),
                        point.unit(),
                        envelope.projectId(),
                        envelope.deviceId(),
                        point.pointCode(),
                        envelope.ts()
                );
            }
        });
    }

    @Override
    public List<TelemetryRecord> latestByProject(String projectId) {
        return jdbcTemplate.query(
                """
                select project_id, device_id, point_code, ts, reading_value, quality, unit
                from telemetry_records
                where project_id = ?
                order by ts desc
                limit 50
                """,
                (rs, rowNum) -> new TelemetryRecord(
                        rs.getString("project_id"),
                        rs.getString("device_id"),
                        rs.getString("point_code"),
                        rs.getLong("ts"),
                        rs.getDouble("reading_value"),
                        PointQuality.valueOf(rs.getString("quality")),
                        rs.getString("unit")
                ),
                projectId
        );
    }

    @Override
    protected List<TelemetryRecord> fetchProjectRecords(String projectId) {
        return jdbcTemplate.query(
                """
                select project_id, device_id, point_code, ts, reading_value, quality, unit
                from telemetry_records
                where project_id = ?
                order by point_code, ts
                """,
                (rs, rowNum) -> new TelemetryRecord(
                        rs.getString("project_id"),
                        rs.getString("device_id"),
                        rs.getString("point_code"),
                        rs.getLong("ts"),
                        rs.getDouble("reading_value"),
                        PointQuality.valueOf(rs.getString("quality")),
                        rs.getString("unit")
                ),
                projectId
        );
    }
}
