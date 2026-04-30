package com.smartops.api;

import com.smartops.admin.AssetCatalogService;
import com.smartops.admin.GatewayConfigService;
import com.smartops.admin.OperationsExecutionService;
import com.smartops.auth.AccessService;
import com.smartops.control.ControlService;
import com.smartops.core.AlarmEvent;
import com.smartops.core.AlarmStatus;
import com.smartops.core.ControlCommand;
import com.smartops.core.ControlResult;
import com.smartops.core.GatewayCollectorConfig;
import com.smartops.core.GatewayRuntimeStatus;
import com.smartops.core.PatrolTask;
import com.smartops.core.PatrolTaskStatus;
import com.smartops.core.PointDefinition;
import com.smartops.core.TelemetryEnvelope;
import com.smartops.core.WorkOrder;
import com.smartops.core.WorkOrderStatus;
import com.smartops.ingest.TelemetryIngestService;
import com.smartops.rules.RuleEngineService;
import com.smartops.timeseries.TelemetryStoreService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class PlatformController {

    private final AssetCatalogService assetCatalogService;
    private final TelemetryIngestService telemetryIngestService;
    private final TelemetryStoreService telemetryStoreService;
    private final RuleEngineService ruleEngineService;
    private final ControlService controlService;
    private final AccessService accessService;
    private final OperationsExecutionService operationsExecutionService;
    private final GatewayConfigService gatewayConfigService;
    private final GatewayRuntimeService gatewayRuntimeService;

    public PlatformController(
            AssetCatalogService assetCatalogService,
            TelemetryIngestService telemetryIngestService,
            TelemetryStoreService telemetryStoreService,
            RuleEngineService ruleEngineService,
            ControlService controlService,
            AccessService accessService,
            OperationsExecutionService operationsExecutionService,
            GatewayConfigService gatewayConfigService,
            GatewayRuntimeService gatewayRuntimeService
    ) {
        this.assetCatalogService = assetCatalogService;
        this.telemetryIngestService = telemetryIngestService;
        this.telemetryStoreService = telemetryStoreService;
        this.ruleEngineService = ruleEngineService;
        this.controlService = controlService;
        this.accessService = accessService;
        this.operationsExecutionService = operationsExecutionService;
        this.gatewayConfigService = gatewayConfigService;
        this.gatewayRuntimeService = gatewayRuntimeService;
    }

    @GetMapping("/overview")
    public Map<String, Object> overview() {
        String projectId = "project-shanghai-mall";
        return Map.of(
                "profile", accessService.currentProfile(),
                "alarmOverview", ruleEngineService.alarmOverview(),
                "energy", telemetryStoreService.buildEnergySnapshot(projectId),
                "hourlyTrend", telemetryStoreService.hourlyTrend(projectId),
                "workOrderCount", operationsExecutionService.listWorkOrders().size(),
                "patrolCount", operationsExecutionService.listPatrolTasks().size()
        );
    }

    @GetMapping("/assets")
    public List<?> assets() {
        return assetCatalogService.listAssets();
    }

    @GetMapping("/points")
    public List<PointDefinition> points() {
        return assetCatalogService.listPoints();
    }

    @GetMapping("/gateway/collectors")
    public List<GatewayCollectorConfig> gatewayCollectors() {
        return gatewayConfigService.listCollectors();
    }

    @GetMapping("/gateway/collectors/{collectorId}")
    public GatewayCollectorConfig gatewayCollector(@PathVariable String collectorId) {
        return gatewayConfigService.findCollector(collectorId);
    }

    @PostMapping("/gateway/collectors")
    public Map<String, Object> upsertGatewayCollector(@RequestBody GatewayCollectorConfig collectorConfig) {
        List<String> issues = gatewayConfigService.validateCollector(collectorConfig);
        if (!issues.isEmpty()) {
            return Map.of("accepted", false, "issues", issues);
        }
        gatewayConfigService.upsertCollector(collectorConfig);
        return Map.of("accepted", true, "collector", gatewayConfigService.findCollector(collectorConfig.collectorId()));
    }

    @PostMapping("/gateway/collectors/{collectorId}/enabled/{enabled}")
    public GatewayCollectorConfig updateGatewayCollectorEnabled(@PathVariable String collectorId, @PathVariable boolean enabled) {
        return gatewayConfigService.updateEnabled(collectorId, enabled);
    }

    @GetMapping("/gateway/status")
    public GatewayRuntimeStatus gatewayStatus() {
        return gatewayRuntimeService.status();
    }

    @PostMapping("/gateway/status/sync")
    public GatewayRuntimeStatus syncGatewayStatus() {
        return gatewayRuntimeService.syncNow();
    }

    @GetMapping("/alarms")
    public List<?> alarms() {
        return ruleEngineService.listAlarms();
    }

    @PostMapping("/alarms/{alarmId}/ack")
    public AlarmEvent acknowledgeAlarm(@PathVariable String alarmId) {
        return ruleEngineService.updateAlarmStatus(alarmId, AlarmStatus.ACKNOWLEDGED);
    }

    @GetMapping("/recommendations")
    public List<?> recommendations() {
        return ruleEngineService.listRecommendations();
    }

    @GetMapping("/work-orders")
    public List<WorkOrder> workOrders() {
        return operationsExecutionService.listWorkOrders();
    }

    @PostMapping("/work-orders/{workOrderId}/status/{status}")
    public WorkOrder updateWorkOrderStatus(@PathVariable String workOrderId, @PathVariable WorkOrderStatus status) {
        return operationsExecutionService.updateWorkOrderStatus(workOrderId, status);
    }

    @GetMapping("/patrol-tasks")
    public List<PatrolTask> patrolTasks() {
        return operationsExecutionService.listPatrolTasks();
    }

    @PostMapping("/patrol-tasks/{patrolTaskId}/status/{status}")
    public PatrolTask updatePatrolTaskStatus(@PathVariable String patrolTaskId, @PathVariable PatrolTaskStatus status) {
        return operationsExecutionService.updatePatrolTaskStatus(patrolTaskId, status);
    }

    @GetMapping("/telemetry/{projectId}")
    public List<?> telemetry(@PathVariable String projectId) {
        return telemetryStoreService.latestByProject(projectId);
    }

    @PostMapping("/telemetry")
    public Map<String, Object> ingest(@Valid @RequestBody TelemetryEnvelope envelope) {
        telemetryIngestService.ingest(envelope);
        return Map.of(
                "status", "accepted",
                "projectId", envelope.projectId(),
                "deviceId", envelope.deviceId(),
                "pointCount", envelope.points().size()
        );
    }

    @PostMapping("/points/import")
    public Map<String, Object> importPoints(@RequestBody List<PointDefinition> pointDefinitions) {
        List<String> issues = assetCatalogService.validatePointImports(pointDefinitions);
        if (!issues.isEmpty()) {
            return Map.of("accepted", false, "issues", issues);
        }
        pointDefinitions.forEach(assetCatalogService::upsertPoint);
        return Map.of("accepted", true, "count", pointDefinitions.size());
    }

    @PostMapping("/control")
    public ControlResult control(@RequestBody ControlCommand command) {
        return controlService.submit(command);
    }

    @GetMapping("/control/audit")
    public List<ControlResult> controlAudit() {
        return controlService.auditTrail();
    }
}
