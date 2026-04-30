package com.smartops.timeseries;

import com.smartops.core.PointQuality;
import com.smartops.core.TelemetryEnvelope;
import com.smartops.core.TelemetryRecord;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

@Service
@ConditionalOnProperty(prefix = "smartops.tdengine", name = "enabled", havingValue = "true")
public class TdengineTelemetryStoreService extends AbstractTelemetryStoreService {

    private final JdbcTemplate tdengineJdbcTemplate;
    private final Set<String> ensuredTables = ConcurrentHashMap.newKeySet();

    public TdengineTelemetryStoreService(
            @Qualifier("jdbcTemplate") JdbcTemplate businessJdbcTemplate,
            @Qualifier("tdengineJdbcTemplate") JdbcTemplate tdengineJdbcTemplate
    ) {
        super(businessJdbcTemplate);
        this.tdengineJdbcTemplate = tdengineJdbcTemplate;
    }

    @Override
    public void save(TelemetryEnvelope envelope) {
        try {
            envelope.points().forEach(point -> {
                String tableName = TdengineSqlSupport.telemetryTableName(
                        envelope.projectId(),
                        envelope.deviceId(),
                        point.pointCode()
                );
                ensureTable(tableName, envelope.projectId(), envelope.deviceId(), point.pointCode());
                tdengineJdbcTemplate.update(
                        "insert into " + tableName + " (ts, reading_value, quality, unit) values (?, ?, ?, ?)",
                        envelope.ts(),
                        point.value() * point.scale(),
                        point.quality().name(),
                        point.unit()
                );
            });
        } catch (DataAccessException exception) {
            throw new IllegalStateException("TDengine telemetry write failed.", exception);
        }
    }

    @Override
    public List<TelemetryRecord> latestByProject(String projectId) {
        try {
            return tdengineJdbcTemplate.query(
                    """
                    select project_id, device_id, point_code, ts, reading_value, quality, unit
                    from telemetry_points
                    where project_id = ?
                    order by ts desc
                    limit 50
                    """,
                    (rs, rowNum) -> new TelemetryRecord(
                            rs.getString("project_id"),
                            rs.getString("device_id"),
                            rs.getString("point_code"),
                            rs.getTimestamp("ts").getTime(),
                            rs.getDouble("reading_value"),
                            PointQuality.valueOf(rs.getString("quality")),
                            rs.getString("unit")
                    ),
                    projectId
            );
        } catch (DataAccessException exception) {
            throw new IllegalStateException("TDengine telemetry query failed.", exception);
        }
    }

    @Override
    protected List<TelemetryRecord> fetchProjectRecords(String projectId) {
        try {
            return tdengineJdbcTemplate.query(
                    """
                    select project_id, device_id, point_code, ts, reading_value, quality, unit
                    from telemetry_points
                    where project_id = ?
                    order by point_code, ts
                    """,
                    (rs, rowNum) -> new TelemetryRecord(
                            rs.getString("project_id"),
                            rs.getString("device_id"),
                            rs.getString("point_code"),
                            rs.getTimestamp("ts").getTime(),
                            rs.getDouble("reading_value"),
                            PointQuality.valueOf(rs.getString("quality")),
                            rs.getString("unit")
                    ),
                    projectId
            );
        } catch (DataAccessException exception) {
            throw new IllegalStateException("TDengine energy query failed.", exception);
        }
    }

    private void ensureTable(String tableName, String projectId, String deviceId, String pointCode) {
        if (ensuredTables.contains(tableName)) {
            return;
        }
        String sql = "create table if not exists " + tableName
                + " using " + TdengineSqlSupport.STABLE_NAME
                + " tags ("
                + TdengineSqlSupport.sqlString(projectId) + ", "
                + TdengineSqlSupport.sqlString(deviceId) + ", "
                + TdengineSqlSupport.sqlString(pointCode)
                + ")";
        tdengineJdbcTemplate.execute(sql);
        ensuredTables.add(tableName);
    }
}
