package com.smartops.api;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class MqttCompatibilityAckPublisher {

    private static final Logger log = LoggerFactory.getLogger(MqttCompatibilityAckPublisher.class);

    private final MqttCommandPublisher mqttCommandPublisher;
    private final String controlAckTopicTemplate;
    private final int controlAckQos;

    public MqttCompatibilityAckPublisher(
            MqttCommandPublisher mqttCommandPublisher,
            @Value("${smartops.mqtt.publish.control-ack-topic-template:control_ack/v1/%s/%s}") String controlAckTopicTemplate,
            @Value("${smartops.mqtt.publish.control-ack-qos:1}") int controlAckQos
    ) {
        this.mqttCommandPublisher = mqttCommandPublisher;
        this.controlAckTopicTemplate = controlAckTopicTemplate;
        this.controlAckQos = controlAckQos;
    }

    public void publishAck(String projectId, String deviceId, Object payload) {
        try {
            String topic = String.format(controlAckTopicTemplate, projectId, deviceId);
            mqttCommandPublisher.publishJson(topic, payload, controlAckQos);
        } catch (Exception exception) {
            log.warn("Failed to publish compatibility control ACK for {}/{}: {}", projectId, deviceId, exception.getMessage());
        }
    }
}
