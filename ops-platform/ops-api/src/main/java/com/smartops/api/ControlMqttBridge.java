package com.smartops.api;

import com.smartops.core.ControlCommandApprovedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

@Service
public class ControlMqttBridge {

    private static final Logger log = LoggerFactory.getLogger(ControlMqttBridge.class);

    private final MqttCommandPublisher mqttCommandPublisher;
    private final NeuronExProperties neuronExProperties;

    public ControlMqttBridge(MqttCommandPublisher mqttCommandPublisher, NeuronExProperties neuronExProperties) {
        this.mqttCommandPublisher = mqttCommandPublisher;
        this.neuronExProperties = neuronExProperties;
    }

    @EventListener(ControlCommandApprovedEvent.class)
    public void onCommandApproved(ControlCommandApprovedEvent event) {
        if (neuronExProperties.isEnabled()) {
            return;
        }
        if (!mqttCommandPublisher.isEnabled()) {
            log.debug("MQTT command publishing disabled, skipping command {}", event.command().commandId());
            return;
        }
        mqttCommandPublisher.publishCommand(event.command());
    }
}
