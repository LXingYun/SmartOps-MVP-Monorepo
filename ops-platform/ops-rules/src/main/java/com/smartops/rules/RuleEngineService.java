package com.smartops.rules;

import com.smartops.admin.AssetCatalogService;
import com.smartops.core.AlarmEvent;
import com.smartops.core.AlarmGeneratedEvent;
import com.smartops.core.AlarmSeverity;
import com.smartops.core.AlarmStatus;
import com.smartops.core.PointDefinition;
import com.smartops.core.PointQuality;
import com.smartops.core.PointReading;
import com.smartops.core.Recommendation;
import com.smartops.core.TelemetryEnvelope;
import jakarta.annotation.PostConstruct;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;

@Service
public class RuleEngineService {

    private final AssetCatalogService assetCatalogService;
    private final JdbcTemplate jdbcTemplate;
    private final ApplicationEventPublisher eventPublisher;

    public RuleEngineService(AssetCatalogService assetCatalogService, JdbcTemplate jdbcTemplate, ApplicationEventPublisher eventPublisher) {
        this.assetCatalogService = assetCatalogService;
        this.jdbcTemplate = jdbcTemplate;
        this.eventPublisher = eventPublisher;
    }

    @PostConstruct
    void seedIfEmpty() {
        Integer count = jdbcTemplate.queryForObject("select count(*) from alarm_events", Integer.class);
        if (count != null && count > 0) {
            return;
        }

        AlarmEvent seededAlarm = new AlarmEvent(
                "alarm-lighting-l1",
                "project-shanghai-mall",
                "light-panel-01",
                "lighting_zone_l1_kw",
                "Lighting load still high after business hours",
                AlarmSeverity.MEDIUM,
                AlarmStatus.OPEN,
                "Power draw remains elevated after the expected shutdown window.",
                System.currentTimeMillis()
        );
        saveAlarm(seededAlarm);
        eventPublisher.publishEvent(new AlarmGeneratedEvent(seededAlarm));
        saveRecommendation(
                "alarm-lighting-l1",
                new Recommendation(
                        "rec-lighting-l1",
                        "project-shanghai-mall",
                        "LIGHTING_SCHEDULE",
                        "Confirm lighting schedule for Zone L1",
                        "Review the time schedule and occupancy override before dispatching a technician.",
                        "Expected saving: 18-25 kWh during nightly idle hours",
                        true
                )
        );
    }

    public void evaluate(TelemetryEnvelope envelope) {
        for (PointReading point : envelope.points()) {
            if (point.quality() != PointQuality.GOOD) {
                continue;
            }
            PointDefinition definition = assetCatalogService.findPoint(point.pointCode());
            if (definition == null) {
                continue;
            }
            double scaledValue = point.value() * point.scale();
            if (definition.highThreshold() != null && scaledValue > definition.highThreshold()) {
                Integer existingOpen = jdbcTemplate.queryForObject(
                        "select count(*) from alarm_events where project_id = ? and device_id = ? and point_code = ? and status = 'OPEN'",
                        Integer.class,
                        envelope.projectId(), envelope.deviceId(), point.pointCode()
                );
                if (existingOpen != null && existingOpen > 0) {
                    continue;
                }

                String alarmId = UUID.randomUUID().toString();
                AlarmEvent alarm = new AlarmEvent(
                        alarmId,
                        envelope.projectId(),
                        envelope.deviceId(),
                        point.pointCode(),
                        definition.displayName() + " above threshold",
                        AlarmSeverity.HIGH,
                        AlarmStatus.OPEN,
                        "Current value " + scaledValue + definition.unit() + " exceeds configured threshold",
                        envelope.ts()
                );
                saveAlarm(alarm);
                eventPublisher.publishEvent(new AlarmGeneratedEvent(alarm));
                saveRecommendation(
                        alarmId,
                        new Recommendation(
                                UUID.randomUUID().toString(),
                                envelope.projectId(),
                                "ENERGY_ANOMALY",
                                "Review " + definition.displayName(),
                                "Check control schedule, sensor validity, and occupancy mode before dispatching field staff.",
                                "Reduce unnecessary energy usage and shorten troubleshooting time",
                                true
                        )
                );
            }
        }
    }

    public List<AlarmEvent> listAlarms() {
        return jdbcTemplate.query(
                """
                select id, project_id, device_id, point_code, title, severity, status, message, opened_at
                from alarm_events
                order by opened_at desc
                """,
                (rs, rowNum) -> new AlarmEvent(
                        rs.getString("id"),
                        rs.getString("project_id"),
                        rs.getString("device_id"),
                        rs.getString("point_code"),
                        rs.getString("title"),
                        AlarmSeverity.valueOf(rs.getString("severity")),
                        AlarmStatus.valueOf(rs.getString("status")),
                        rs.getString("message"),
                        rs.getLong("opened_at")
                )
        );
    }

    public List<Recommendation> listRecommendations() {
        return jdbcTemplate.query(
                """
                select id, project_id, scene_code, title, summary, expected_benefit, manual_confirmation_required
                from recommendations
                order by id
                """,
                (rs, rowNum) -> new Recommendation(
                        rs.getString("id"),
                        rs.getString("project_id"),
                        rs.getString("scene_code"),
                        rs.getString("title"),
                        rs.getString("summary"),
                        rs.getString("expected_benefit"),
                        rs.getBoolean("manual_confirmation_required")
                )
        );
    }

    public Map<String, Object> alarmOverview() {
        long critical = countBySeverity(AlarmSeverity.CRITICAL);
        long high = countBySeverity(AlarmSeverity.HIGH);
        long open = countByStatus(AlarmStatus.OPEN);
        return Map.of(
                "critical", critical,
                "high", high,
                "open", open,
                "updatedAt", Instant.now().toString()
        );
    }

    public AlarmEvent updateAlarmStatus(String alarmId, AlarmStatus status) {
        int updated = jdbcTemplate.update("update alarm_events set status = ? where id = ?", status.name(), alarmId);
        if (updated == 0) {
            throw new NoSuchElementException("Unknown alarm: " + alarmId);
        }
        return jdbcTemplate.queryForObject(
                """
                select id, project_id, device_id, point_code, title, severity, status, message, opened_at
                from alarm_events where id = ?
                """,
                (rs, rowNum) -> new AlarmEvent(
                        rs.getString("id"),
                        rs.getString("project_id"),
                        rs.getString("device_id"),
                        rs.getString("point_code"),
                        rs.getString("title"),
                        AlarmSeverity.valueOf(rs.getString("severity")),
                        AlarmStatus.valueOf(rs.getString("status")),
                        rs.getString("message"),
                        rs.getLong("opened_at")
                ),
                alarmId
        );
    }

    private long countBySeverity(AlarmSeverity severity) {
        Long count = jdbcTemplate.queryForObject(
                "select count(*) from alarm_events where severity = ?",
                Long.class,
                severity.name()
        );
        return count == null ? 0 : count;
    }

    private long countByStatus(AlarmStatus status) {
        Long count = jdbcTemplate.queryForObject(
                "select count(*) from alarm_events where status = ?",
                Long.class,
                status.name()
        );
        return count == null ? 0 : count;
    }

    private void saveAlarm(AlarmEvent alarmEvent) {
        jdbcTemplate.update(
                """
                insert into alarm_events (id, project_id, device_id, point_code, title, severity, status, message, opened_at)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                alarmEvent.id(),
                alarmEvent.projectId(),
                alarmEvent.deviceId(),
                alarmEvent.pointCode(),
                alarmEvent.title(),
                alarmEvent.severity().name(),
                alarmEvent.status().name(),
                alarmEvent.message(),
                alarmEvent.openedAt()
        );
    }

    private void saveRecommendation(String alarmId, Recommendation recommendation) {
        jdbcTemplate.update(
                """
                insert into recommendations
                (id, alarm_id, project_id, scene_code, title, summary, expected_benefit, manual_confirmation_required)
                values (?, ?, ?, ?, ?, ?, ?, ?)
                """,
                recommendation.id(),
                alarmId,
                recommendation.projectId(),
                recommendation.sceneCode(),
                recommendation.title(),
                recommendation.summary(),
                recommendation.expectedBenefit(),
                recommendation.manualConfirmationRequired()
        );
    }
}
