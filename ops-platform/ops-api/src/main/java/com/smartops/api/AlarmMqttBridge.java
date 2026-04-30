package com.smartops.api;

import com.smartops.core.AlarmGeneratedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

@Service
public class AlarmMqttBridge {

    private static final Logger log = LoggerFactory.getLogger(AlarmMqttBridge.class);

    private final MqttEventPublisher mqttEventPublisher;

    public AlarmMqttBridge(MqttEventPublisher mqttEventPublisher) {
        this.mqttEventPublisher = mqttEventPublisher;
    }

    @EventListener(AlarmGeneratedEvent.class)
    public void onAlarmGenerated(AlarmGeneratedEvent event) {
        if (!mqttEventPublisher.isEnabled()) {
            return;
        }
        mqttEventPublisher.publishAlarmEvent(event.alarmEvent());
    }
}
