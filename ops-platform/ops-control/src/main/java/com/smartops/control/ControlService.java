package com.smartops.control;

import com.smartops.admin.AssetCatalogService;
import com.smartops.core.ControlCommand;
import com.smartops.core.ControlResult;
import com.smartops.core.PointDefinition;
import org.springframework.stereotype.Service;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

@Service
public class ControlService {

    private final AssetCatalogService assetCatalogService;
    private final List<ControlResult> auditTrail = new ArrayList<>();

    public ControlService(AssetCatalogService assetCatalogService) {
        this.assetCatalogService = assetCatalogService;
    }

    public synchronized ControlResult submit(ControlCommand command) {
        PointDefinition pointDefinition = assetCatalogService.findPoint(command.pointCode());
        boolean lowRisk = pointDefinition != null && pointDefinition.lowRiskWritable();
        boolean withinWindow = LocalTime.now().getHour() >= 6 && LocalTime.now().getHour() <= 23;
        boolean approved = lowRisk && withinWindow;
        ControlResult result = new ControlResult(
                command.commandId(),
                approved,
                approved,
                approved
                        ? "Approved for low-risk execution and queued for gateway delivery."
                        : "Rejected because the point is not low-risk writable or is outside the control window."
        );
        auditTrail.add(result);
        return result;
    }

    public synchronized List<ControlResult> auditTrail() {
        return auditTrail.stream()
                .sorted(Comparator.comparing(ControlResult::commandId))
                .toList();
    }
}
