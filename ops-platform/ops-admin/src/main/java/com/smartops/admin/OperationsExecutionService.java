package com.smartops.admin;

import com.smartops.core.PatrolTask;
import com.smartops.core.PatrolTaskStatus;
import com.smartops.core.WorkOrder;
import com.smartops.core.WorkOrderStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import jakarta.annotation.PostConstruct;
import java.util.List;
import java.util.NoSuchElementException;

@Service
public class OperationsExecutionService {

    private final JdbcTemplate jdbcTemplate;

    public OperationsExecutionService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @PostConstruct
    void seedIfEmpty() {
        Integer workOrderCount = jdbcTemplate.queryForObject("select count(*) from work_orders", Integer.class);
        if (workOrderCount != null && workOrderCount == 0) {
            long now = System.currentTimeMillis();
            insertWorkOrder(new WorkOrder(
                    "wo-1001",
                    "project-shanghai-mall",
                    "Verify after-hours lighting override for Zone L1",
                    "Li Wei",
                    WorkOrderStatus.IN_PROGRESS,
                    "alarm-lighting-l1",
                    now - 30 * 60 * 1000
            ));
            insertWorkOrder(new WorkOrder(
                    "wo-1002",
                    "project-shanghai-mall",
                    "Inspect AHU supply temperature sensor calibration",
                    "Chen Hao",
                    WorkOrderStatus.OPEN,
                    "alarm-ahu-temp",
                    now - 10 * 60 * 1000
            ));
        }

        Integer patrolCount = jdbcTemplate.queryForObject("select count(*) from patrol_tasks", Integer.class);
        if (patrolCount != null && patrolCount == 0) {
            long now = System.currentTimeMillis();
            insertPatrolTask(new PatrolTask(
                    "pt-2001",
                    "project-shanghai-mall",
                    "Night mechanical room patrol",
                    "B1 mechanical route",
                    "Zhang Min",
                    PatrolTaskStatus.PENDING,
                    now + 20 * 60 * 1000
            ));
            insertPatrolTask(new PatrolTask(
                    "pt-2002",
                    "project-shanghai-mall",
                    "Lighting shutdown confirmation",
                    "L1 retail corridor",
                    "Li Wei",
                    PatrolTaskStatus.IN_PROGRESS,
                    now + 5 * 60 * 1000
            ));
        }
    }

    public List<WorkOrder> listWorkOrders() {
        return jdbcTemplate.query(
                "select id, project_id, title, assignee, status, source_alarm_id, created_at from work_orders order by created_at desc",
                (rs, rowNum) -> new WorkOrder(
                        rs.getString("id"),
                        rs.getString("project_id"),
                        rs.getString("title"),
                        rs.getString("assignee"),
                        WorkOrderStatus.valueOf(rs.getString("status")),
                        rs.getString("source_alarm_id"),
                        rs.getLong("created_at")
                )
        );
    }

    public List<PatrolTask> listPatrolTasks() {
        return jdbcTemplate.query(
                "select id, project_id, title, route_name, assignee, status, planned_at from patrol_tasks order by planned_at",
                (rs, rowNum) -> new PatrolTask(
                        rs.getString("id"),
                        rs.getString("project_id"),
                        rs.getString("title"),
                        rs.getString("route_name"),
                        rs.getString("assignee"),
                        PatrolTaskStatus.valueOf(rs.getString("status")),
                        rs.getLong("planned_at")
                )
        );
    }

    public WorkOrder updateWorkOrderStatus(String workOrderId, WorkOrderStatus status) {
        int updated = jdbcTemplate.update("update work_orders set status = ? where id = ?", status.name(), workOrderId);
        if (updated == 0) {
            throw new NoSuchElementException("Unknown work order: " + workOrderId);
        }
        return jdbcTemplate.queryForObject(
                "select id, project_id, title, assignee, status, source_alarm_id, created_at from work_orders where id = ?",
                (rs, rowNum) -> new WorkOrder(
                        rs.getString("id"),
                        rs.getString("project_id"),
                        rs.getString("title"),
                        rs.getString("assignee"),
                        WorkOrderStatus.valueOf(rs.getString("status")),
                        rs.getString("source_alarm_id"),
                        rs.getLong("created_at")
                ),
                workOrderId
        );
    }

    public PatrolTask updatePatrolTaskStatus(String patrolTaskId, PatrolTaskStatus status) {
        int updated = jdbcTemplate.update("update patrol_tasks set status = ? where id = ?", status.name(), patrolTaskId);
        if (updated == 0) {
            throw new NoSuchElementException("Unknown patrol task: " + patrolTaskId);
        }
        return jdbcTemplate.queryForObject(
                "select id, project_id, title, route_name, assignee, status, planned_at from patrol_tasks where id = ?",
                (rs, rowNum) -> new PatrolTask(
                        rs.getString("id"),
                        rs.getString("project_id"),
                        rs.getString("title"),
                        rs.getString("route_name"),
                        rs.getString("assignee"),
                        PatrolTaskStatus.valueOf(rs.getString("status")),
                        rs.getLong("planned_at")
                ),
                patrolTaskId
        );
    }

    private void insertWorkOrder(WorkOrder workOrder) {
        jdbcTemplate.update(
                "insert into work_orders (id, project_id, title, assignee, status, source_alarm_id, created_at) values (?, ?, ?, ?, ?, ?, ?)",
                workOrder.id(),
                workOrder.projectId(),
                workOrder.title(),
                workOrder.assignee(),
                workOrder.status().name(),
                workOrder.sourceAlarmId(),
                workOrder.createdAt()
        );
    }

    private void insertPatrolTask(PatrolTask patrolTask) {
        jdbcTemplate.update(
                "insert into patrol_tasks (id, project_id, title, route_name, assignee, status, planned_at) values (?, ?, ?, ?, ?, ?, ?)",
                patrolTask.id(),
                patrolTask.projectId(),
                patrolTask.title(),
                patrolTask.routeName(),
                patrolTask.assignee(),
                patrolTask.status().name(),
                patrolTask.plannedAt()
        );
    }
}
