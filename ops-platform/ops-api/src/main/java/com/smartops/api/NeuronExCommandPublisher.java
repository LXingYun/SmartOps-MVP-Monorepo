package com.smartops.api;

import com.smartops.admin.GatewayConfigService;
import com.smartops.core.ControlCommandApprovedEvent;
import com.smartops.core.GatewayCollectorConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;

@Service
public class NeuronExCommandPublisher {

    private static final Logger log = LoggerFactory.getLogger(NeuronExCommandPublisher.class);

    private final NeuronExProperties properties;
    private final GatewayConfigService gatewayConfigService;
    private final MqttCommandPublisher mqttCommandPublisher;

    public NeuronExCommandPublisher(
            NeuronExProperties properties,
            GatewayConfigService gatewayConfigService,
            MqttCommandPublisher mqttCommandPublisher
    ) {
        this.properties = properties;
        this.gatewayConfigService = gatewayConfigService;
        this.mqttCommandPublisher = mqttCommandPublisher;
    }

    @EventListener(ControlCommandApprovedEvent.class)
    public void onCommandApproved(ControlCommandApprovedEvent event) {
        if (!properties.isEnabled()) {
            return;
        }

        GatewayCollectorConfig collector = gatewayConfigService.listCollectors().stream()
                .filter(item -> event.command().deviceId().equals(item.deviceId()))
                .filter(item -> event.command().projectId().equals(item.projectId()))
                .findFirst()
                .orElse(null);
        if (collector == null) {
            log.warn("No collector mapping found for approved NeuronEX command {}", event.command().commandId());
            return;
        }

        Object value = event.command().payload() == null ? null : event.command().payload().get("value");
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("uuid", event.command().commandId());
        payload.put("node", collector.collectorId());
        payload.put("group", properties.getDefaultGroup());
        payload.put("tag", event.command().pointCode());
        payload.put("value", value);

        try {
            mqttCommandPublisher.publishJson(properties.getWriteReqTopic(), payload, 1);
            log.info("Published NeuronEX write request {} to {}", event.command().commandId(), properties.getWriteReqTopic());
        } catch (Exception exception) {
            log.warn("Failed to publish NeuronEX write request {}: {}", event.command().commandId(), exception.getMessage());
        }
    }
}
