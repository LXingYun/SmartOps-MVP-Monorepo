package com.smartops.timeseries;

import com.smartops.core.EnergySnapshot;
import com.smartops.core.TelemetryEnvelope;
import com.smartops.core.TelemetryRecord;

import java.util.List;
import java.util.Map;

public interface TelemetryStoreService {

    void save(TelemetryEnvelope envelope);

    List<TelemetryRecord> latestByProject(String projectId);

    EnergySnapshot buildEnergySnapshot(String projectId);

    List<Map<String, Object>> hourlyTrend(String projectId);
}
