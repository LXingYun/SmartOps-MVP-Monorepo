package com.smartops.gateway.core;

import com.smartops.core.ControlCommand;
import com.smartops.gateway.spi.GatewayCollectorConfig;
import com.smartops.gateway.spi.GatewayPointBinding;
import com.smartops.gateway.spi.ProtocolCollector;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Locale;

@Service
public class GatewayCommandExecutor {

    private static final Logger log = LoggerFactory.getLogger(GatewayCommandExecutor.class);

    private final GatewayCollectorRegistry collectorRegistry;
    private final List<ProtocolCollector> collectors;

    public GatewayCommandExecutor(GatewayCollectorRegistry collectorRegistry, List<ProtocolCollector> collectors) {
        this.collectorRegistry = collectorRegistry;
        this.collectors = collectors;
    }

    public CommandExecutionResult execute(ControlCommand command) {
        log.info("Executing control command: id={}, project={}, device={}, point={}, action={}",
                command.commandId(), command.projectId(), command.deviceId(),
                command.pointCode(), command.action());

        GatewayProperties.CollectorDefinition definition = collectorRegistry.currentCollectors().stream()
                .filter(d -> command.deviceId().equals(d.getDeviceId()))
                .filter(d -> command.projectId().equals(d.getProjectId()))
                .findFirst()
                .orElse(null);

        if (definition == null) {
            String msg = "No collector configured for device " + command.deviceId() + " in project " + command.projectId();
            log.warn(msg);
            return new CommandExecutionResult(false, msg);
        }

        ProtocolCollector collector = collectors.stream()
                .filter(c -> c.supports(definition.getProtocol()))
                .findFirst()
                .orElse(null);

        if (collector == null) {
            String msg = "No driver available for protocol " + definition.getProtocol();
            log.warn(msg);
            return new CommandExecutionResult(false, msg);
        }

        GatewayCollectorConfig config = toCollectorConfig(definition);
        Object writeValue = extractWriteValue(command);

        ProtocolCollector.WriteResult result = collector.write(config, command.pointCode(), writeValue);
        log.info("Command {} result: success={}, message={}", command.commandId(), result.success(), result.message());

        return new CommandExecutionResult(result.success(), result.message());
    }

    private Object extractWriteValue(ControlCommand command) {
        if (command.payload() == null) return null;
        if (command.payload() instanceof java.util.Map<?,?> map) {
            return map.get("value");
        }
        return command.payload();
    }

    private GatewayCollectorConfig toCollectorConfig(GatewayProperties.CollectorDefinition definition) {
        List<GatewayPointBinding> points = definition.getPoints().stream()
                .map(p -> new GatewayPointBinding(p.getPointCode(), p.getAddress(), p.getUnit(), p.getScale()))
                .toList();

        return new GatewayCollectorConfig(
                definition.getCollectorId(),
                normalizeProtocol(definition.getProtocol()),
                definition.getProjectId(),
                definition.getDeviceId(),
                definition.getEndpoint(),
                definition.getUnitId(),
                definition.getUsername(),
                definition.getPassword(),
                definition.isEnabled(),
                points
        );
    }

    private String normalizeProtocol(String protocol) {
        return protocol == null ? "" : protocol.trim().toUpperCase(Locale.ROOT);
    }
}
