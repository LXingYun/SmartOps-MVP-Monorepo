package com.smartops.ingest;

import com.smartops.core.TelemetryEnvelope;
import com.smartops.rules.RuleEngineService;
import com.smartops.timeseries.TelemetryStoreService;
import org.springframework.stereotype.Service;

@Service
public class TelemetryIngestService {

    private final TelemetryStoreService telemetryStoreService;
    private final RuleEngineService ruleEngineService;

    public TelemetryIngestService(TelemetryStoreService telemetryStoreService, RuleEngineService ruleEngineService) {
        this.telemetryStoreService = telemetryStoreService;
        this.ruleEngineService = ruleEngineService;
    }

    public void ingest(TelemetryEnvelope envelope) {
        telemetryStoreService.save(envelope);
        ruleEngineService.evaluate(envelope);
    }
}
