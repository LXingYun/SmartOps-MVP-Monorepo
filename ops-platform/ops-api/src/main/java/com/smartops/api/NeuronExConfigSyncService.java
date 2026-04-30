package com.smartops.api;

import com.smartops.admin.GatewayConfigService;
import com.smartops.core.GatewayCollectorConfig;
import com.smartops.core.GatewayCollectorPoint;
import com.smartops.core.GatewayRuntimeConfigSyncStatus;
import com.smartops.core.GatewayRuntimeStatus;
import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
public class NeuronExConfigSyncService {

    private static final Logger log = LoggerFactory.getLogger(NeuronExConfigSyncService.class);

    private final NeuronExAdminClient adminClient;
    private final NeuronExProperties properties;
    private final GatewayConfigService gatewayConfigService;
    private final GatewayRuntimeSnapshotService gatewayRuntimeSnapshotService;
    private final NeuronExRuntimeMapper runtimeMapper;
    private final String mqttBrokerUrl;
    private final String mqttUsername;
    private final String mqttPassword;
    private final int mqttQos;

    public NeuronExConfigSyncService(
            NeuronExAdminClient adminClient,
            NeuronExProperties properties,
            GatewayConfigService gatewayConfigService,
            GatewayRuntimeSnapshotService gatewayRuntimeSnapshotService,
            NeuronExRuntimeMapper runtimeMapper,
            @Value("${smartops.mqtt.ingest.broker-url:tcp://localhost:1883}") String mqttBrokerUrl,
            @Value("${smartops.mqtt.ingest.username:}") String mqttUsername,
            @Value("${smartops.mqtt.ingest.password:}") String mqttPassword,
            @Value("${smartops.mqtt.ingest.qos:1}") int mqttQos
    ) {
        this.adminClient = adminClient;
        this.properties = properties;
        this.gatewayConfigService = gatewayConfigService;
        this.gatewayRuntimeSnapshotService = gatewayRuntimeSnapshotService;
        this.runtimeMapper = runtimeMapper;
        this.mqttBrokerUrl = mqttBrokerUrl;
        this.mqttUsername = mqttUsername;
        this.mqttPassword = mqttPassword;
        this.mqttQos = mqttQos;
    }

    @PostConstruct
    void syncOnStartup() {
        if (!properties.isEnabled()) {
            return;
        }
        try {
            syncNow();
        } catch (RuntimeException exception) {
            log.warn("NeuronEX startup sync failed: {}", exception.getMessage());
        }
    }

    public GatewayRuntimeStatus syncNow() {
        long now = System.currentTimeMillis();
        List<GatewayCollectorConfig> collectors = gatewayConfigService.listCollectors();
        List<String> issues = new ArrayList<>();

        ensureNorthApp();

        for (GatewayCollectorConfig collector : collectors) {
            if (!runtimeMapper.isManagedProtocol(collector.protocol())) {
                issues.add("Skipped unsupported protocol for collector " + collector.collectorId() + ": " + collector.protocol());
                continue;
            }
            try {
                syncCollector(collector);
            } catch (RuntimeException exception) {
                issues.add("Collector " + collector.collectorId() + ": " + exception.getMessage());
            }
        }

        GatewayRuntimeConfigSyncStatus configSync = new GatewayRuntimeConfigSyncStatus(
                "NEURONEX",
                issues.isEmpty() ? "SYNCED" : "ERROR",
                now,
                String.join(" | ", issues)
        );

        GatewayRuntimeStatus previous = gatewayRuntimeSnapshotService.latest();
        List<NeuronExAdminClient.NeuronExNodeState> nodeStates = safeNodeStates(issues);
        GatewayRuntimeStatus status = runtimeMapper.buildStatus(
                gatewayId(),
                collectors,
                nodeStates,
                configSync,
                previous,
                now
        );
        gatewayRuntimeSnapshotService.save(status);
        return status;
    }

    private void syncCollector(GatewayCollectorConfig collector) {
        adminClient.ensureSouthNode(collector.collectorId(), pluginName(collector.protocol()));
        adminClient.configureNode(collector.collectorId(), southNodeParams(collector));
        adminClient.ensureGroup(collector.collectorId(), properties.getDefaultGroup(), collector.pollIntervalMillis());
        syncTags(collector);
        adminClient.ensureSubscription(
                properties.getNorthAppName(),
                collector.collectorId(),
                properties.getDefaultGroup(),
                properties.getUplinkTopic()
        );
        if (collector.enabled()) {
            adminClient.startNode(collector.collectorId());
        } else {
            adminClient.stopNode(collector.collectorId());
        }
    }

    private void syncTags(GatewayCollectorConfig collector) {
        List<String> existingTagNames = adminClient.getTagNames(collector.collectorId(), properties.getDefaultGroup());
        Set<String> existing = new HashSet<>(existingTagNames);
        List<Map<String, Object>> addRequests = new ArrayList<>();
        List<Map<String, Object>> updateRequests = new ArrayList<>();

        for (GatewayCollectorPoint point : collector.points()) {
            Map<String, Object> tagRequest = Map.of(
                    "name", point.pointCode(),
                    "address", point.address(),
                    "attribute", point.attribute().code(),
                    "type", point.dataType().code(),
                    "precision", 0,
                    "decimal", 0,
                    "bias", 0,
                    "description", point.unit()
            );
            if (existing.contains(point.pointCode())) {
                updateRequests.add(tagRequest);
            } else {
                addRequests.add(tagRequest);
            }
        }

        adminClient.addTags(collector.collectorId(), properties.getDefaultGroup(), addRequests);
        adminClient.updateTags(collector.collectorId(), properties.getDefaultGroup(), updateRequests);
    }

    private void ensureNorthApp() {
        adminClient.ensureNorthNode(properties.getNorthAppName(), "MQTT");
        adminClient.configureNode(properties.getNorthAppName(), northAppParams());
        adminClient.startNode(properties.getNorthAppName());
    }

    private Map<String, Object> northAppParams() {
        URI brokerUri = URI.create(mqttBrokerUrl);
        boolean ssl = isSslScheme(brokerUri.getScheme());
        int port = brokerUri.getPort() > 0 ? brokerUri.getPort() : (ssl ? 8883 : 1883);
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("client-id", properties.getNorthAppName());
        params.put("qos", mqttQos);
        params.put("format", 0);
        params.put("upload-topic", properties.getUplinkTopic());
        params.put("write-request-topic", properties.getWriteReqTopic());
        params.put("write-response-topic", properties.getWriteRespTopic());
        params.put("status-report", true);
        params.put("status-report-topic", properties.getStatusTopic());
        params.put("status-report-interval", properties.getStatusReportIntervalSeconds());
        params.put("cache-mem-size", properties.getCacheMemorySizeMb());
        params.put("cache-disk-size", properties.getCacheDiskSizeMb());
        params.put("cache-sync-interval", properties.getCacheSyncIntervalMs());
        params.put("host", brokerUri.getHost());
        params.put("port", port);
        params.put("username", blankIfNull(mqttUsername));
        params.put("password", blankIfNull(mqttPassword));
        params.put("ssl", ssl);
        return params;
    }

    private Map<String, Object> southNodeParams(GatewayCollectorConfig collector) {
        return switch (collector.protocol().trim().toUpperCase()) {
            case "MODBUS_TCP" -> modbusParams(collector.endpoint());
            case "OPC_UA" -> opcUaParams(collector);
            case "BACNET" -> bacnetParams(collector.endpoint());
            default -> throw new IllegalArgumentException("Unsupported NeuronEX protocol: " + collector.protocol());
        };
    }

    private Map<String, Object> modbusParams(String endpoint) {
        URI uri = URI.create(endpoint);
        return Map.of(
                "connection_mode", 0,
                "host", uri.getHost(),
                "port", uri.getPort() > 0 ? uri.getPort() : 502,
                "timeout", 3000,
                "interval", 20,
                "transport_mode", 0,
                "max_retries", 0,
                "retry_interval", 0
        );
    }

    private Map<String, Object> opcUaParams(GatewayCollectorConfig collector) {
        return Map.of(
                "url", collector.endpoint(),
                "username", blankIfNull(collector.username()),
                "password", blankIfNull(collector.password())
        );
    }

    private Map<String, Object> bacnetParams(String endpoint) {
        URI uri = URI.create(endpoint);
        return Map.of(
                "host", uri.getHost(),
                "port", uri.getPort() > 0 ? uri.getPort() : 47808
        );
    }

    private List<NeuronExAdminClient.NeuronExNodeState> safeNodeStates(List<String> issues) {
        try {
            return adminClient.getNodeStates();
        } catch (RuntimeException exception) {
            issues.add("Runtime state refresh failed: " + exception.getMessage());
            return List.of();
        }
    }

    private String pluginName(String protocol) {
        return switch (protocol == null ? "" : protocol.trim().toUpperCase()) {
            case "MODBUS_TCP" -> "Modbus TCP";
            case "OPC_UA" -> "OPC UA";
            case "BACNET" -> "BACnet/IP";
            default -> throw new IllegalArgumentException("Unsupported NeuronEX protocol: " + protocol);
        };
    }

    private boolean isSslScheme(String scheme) {
        if (scheme == null) {
            return false;
        }
        return switch (scheme.toLowerCase()) {
            case "ssl", "tls", "mqtts" -> true;
            default -> false;
        };
    }

    private String gatewayId() {
        return "neuronex";
    }

    private String blankIfNull(String value) {
        return value == null ? "" : value;
    }
}
