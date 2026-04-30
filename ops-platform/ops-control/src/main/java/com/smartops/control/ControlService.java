package com.smartops.control;

import com.smartops.admin.AssetCatalogService;
import com.smartops.core.ControlCommand;
import com.smartops.core.ControlCommandApprovedEvent;
import com.smartops.core.ControlResult;
import com.smartops.core.PointDefinition;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalTime;
import java.util.List;

@Service
public class ControlService {

    private final AssetCatalogService assetCatalogService;
    private final JdbcTemplate jdbcTemplate;
    private final ApplicationEventPublisher eventPublisher;

    public ControlService(AssetCatalogService assetCatalogService, JdbcTemplate jdbcTemplate, ApplicationEventPublisher eventPublisher) {
        this.assetCatalogService = assetCatalogService;
        this.jdbcTemplate = jdbcTemplate;
        this.eventPublisher = eventPublisher;
    }

    public synchronized ControlResult submit(ControlCommand command) {
        PointDefinition pointDefinition = assetCatalogService.findPoint(command.pointCode());
        boolean lowRisk = pointDefinition != null && pointDefinition.lowRiskWritable();
        boolean withinWindow = LocalTime.now().getHour() >= 6 && LocalTime.now().getHour() <= 23;
        boolean approved = lowRisk && withinWindow;
        String message = approved
                ? "Approved for low-risk execution and queued for gateway delivery."
                : "Rejected because the point is not low-risk writable or is outside the control window.";

        ControlResult result = new ControlResult(command.commandId(), approved, false, message);

        jdbcTemplate.update(
                """
                INSERT INTO control_audit (command_id, project_id, device_id, point_code, action, requested_by, approved, executed, message, submitted_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (command_id) DO NOTHING
                """,
                command.commandId(),
                command.projectId(),
                command.deviceId(),
                command.pointCode(),
                command.action(),
                command.requestedBy(),
                approved,
                false,
                message,
                System.currentTimeMillis()
        );

        if (approved) {
            eventPublisher.publishEvent(new ControlCommandApprovedEvent(command));
        }

        return result;
    }

    public void updateExecutionResult(String commandId, boolean executed, String message) {
        jdbcTemplate.update(
                "UPDATE control_audit SET executed = ?, message = ?, executed_at = ? WHERE command_id = ?",
                executed,
                message,
                System.currentTimeMillis(),
                commandId
        );
    }

    public ControlAuditContext findAuditContext(String commandId) {
        List<ControlAuditContext> results = jdbcTemplate.query(
                "select command_id, project_id, device_id from control_audit where command_id = ?",
                (rs, rowNum) -> new ControlAuditContext(
                        rs.getString("command_id"),
                        rs.getString("project_id"),
                        rs.getString("device_id")
                ),
                commandId
        );
        return results.isEmpty() ? null : results.get(0);
    }

    public List<ControlResult> auditTrail() {
        return jdbcTemplate.query(
                """
                SELECT command_id, approved, executed, message
                FROM control_audit
                ORDER BY submitted_at DESC
                """,
                (rs, rowNum) -> new ControlResult(
                        rs.getString("command_id"),
                        rs.getBoolean("approved"),
                        rs.getBoolean("executed"),
                        rs.getString("message")
                )
        );
    }
}
