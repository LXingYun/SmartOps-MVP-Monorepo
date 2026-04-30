package com.smartops.gateway.core;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.List;

@ConfigurationProperties(prefix = "smartops.gateway")
public class GatewayProperties {

    private String gatewayId = "gw-sh-mall-01";
    private String platformBaseUrl = "http://localhost:8080";
    private Polling polling = new Polling();
    private Mqtt mqtt = new Mqtt();
    private RemoteConfig remoteConfig = new RemoteConfig();
    private OfflineQueue offlineQueue = new OfflineQueue();
    private List<CollectorDefinition> collectors = new ArrayList<>();

    public String getGatewayId() {
        return gatewayId;
    }

    public void setGatewayId(String gatewayId) {
        this.gatewayId = gatewayId;
    }

    public String getPlatformBaseUrl() {
        return platformBaseUrl;
    }

    public void setPlatformBaseUrl(String platformBaseUrl) {
        this.platformBaseUrl = platformBaseUrl;
    }

    public Polling getPolling() {
        return polling;
    }

    public void setPolling(Polling polling) {
        this.polling = polling;
    }

    public Mqtt getMqtt() {
        return mqtt;
    }

    public void setMqtt(Mqtt mqtt) {
        this.mqtt = mqtt;
    }

    public RemoteConfig getRemoteConfig() {
        return remoteConfig;
    }

    public void setRemoteConfig(RemoteConfig remoteConfig) {
        this.remoteConfig = remoteConfig;
    }

    public OfflineQueue getOfflineQueue() {
        return offlineQueue;
    }

    public void setOfflineQueue(OfflineQueue offlineQueue) {
        this.offlineQueue = offlineQueue;
    }

    public List<CollectorDefinition> getCollectors() {
        return collectors;
    }

    public void setCollectors(List<CollectorDefinition> collectors) {
        this.collectors = collectors;
    }

    public static class Polling {
        private boolean enabled = false;
        private long fixedDelayMillis = 30000;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public long getFixedDelayMillis() {
            return fixedDelayMillis;
        }

        public void setFixedDelayMillis(long fixedDelayMillis) {
            this.fixedDelayMillis = fixedDelayMillis;
        }
    }

    public static class Mqtt {
        private boolean enabled = false;
        private String brokerUrl = "tcp://localhost:1883";
        private String clientId = "";
        private String username = "";
        private String password = "";
        private int qos = 1;
        private boolean httpFallbackEnabled = true;
        private String telemetryTopicTemplate = "telemetry/v1/%s/%s";
        private String statusTopicTemplate = "gateway/v1/%s/status";

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public String getBrokerUrl() {
            return brokerUrl;
        }

        public void setBrokerUrl(String brokerUrl) {
            this.brokerUrl = brokerUrl;
        }

        public String getClientId() {
            return clientId;
        }

        public void setClientId(String clientId) {
            this.clientId = clientId;
        }

        public String getUsername() {
            return username;
        }

        public void setUsername(String username) {
            this.username = username;
        }

        public String getPassword() {
            return password;
        }

        public void setPassword(String password) {
            this.password = password;
        }

        public int getQos() {
            return qos;
        }

        public void setQos(int qos) {
            this.qos = qos;
        }

        public boolean isHttpFallbackEnabled() {
            return httpFallbackEnabled;
        }

        public void setHttpFallbackEnabled(boolean httpFallbackEnabled) {
            this.httpFallbackEnabled = httpFallbackEnabled;
        }

        public String getTelemetryTopicTemplate() {
            return telemetryTopicTemplate;
        }

        public void setTelemetryTopicTemplate(String telemetryTopicTemplate) {
            this.telemetryTopicTemplate = telemetryTopicTemplate;
        }

        public String getStatusTopicTemplate() {
            return statusTopicTemplate;
        }

        public void setStatusTopicTemplate(String statusTopicTemplate) {
            this.statusTopicTemplate = statusTopicTemplate;
        }
    }

    public static class RemoteConfig {
        private boolean enabled = true;
        private boolean localFallbackEnabled = true;
        private String username = "ops.admin";
        private String password = "smartops123";
        private long syncIntervalMillis = 60000;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public boolean isLocalFallbackEnabled() {
            return localFallbackEnabled;
        }

        public void setLocalFallbackEnabled(boolean localFallbackEnabled) {
            this.localFallbackEnabled = localFallbackEnabled;
        }

        public String getUsername() {
            return username;
        }

        public void setUsername(String username) {
            this.username = username;
        }

        public String getPassword() {
            return password;
        }

        public void setPassword(String password) {
            this.password = password;
        }

        public long getSyncIntervalMillis() {
            return syncIntervalMillis;
        }

        public void setSyncIntervalMillis(long syncIntervalMillis) {
            this.syncIntervalMillis = syncIntervalMillis;
        }
    }

    public static class OfflineQueue {
        private String path = "./data/offline-queue.jsonl";
        private int maxSize = 10000;

        public String getPath() {
            return path;
        }

        public void setPath(String path) {
            this.path = path;
        }

        public int getMaxSize() {
            return maxSize;
        }

        public void setMaxSize(int maxSize) {
            this.maxSize = maxSize;
        }
    }

    public static class CollectorDefinition {
        private String collectorId;
        private String protocol;
        private String projectId;
        private String deviceId;
        private String endpoint;
        private Integer unitId;
        private String username;
        private String password;
        private boolean enabled = true;
        private List<PointDefinition> points = new ArrayList<>();

        public String getCollectorId() {
            return collectorId;
        }

        public void setCollectorId(String collectorId) {
            this.collectorId = collectorId;
        }

        public String getProtocol() {
            return protocol;
        }

        public void setProtocol(String protocol) {
            this.protocol = protocol;
        }

        public String getProjectId() {
            return projectId;
        }

        public void setProjectId(String projectId) {
            this.projectId = projectId;
        }

        public String getDeviceId() {
            return deviceId;
        }

        public void setDeviceId(String deviceId) {
            this.deviceId = deviceId;
        }

        public String getEndpoint() {
            return endpoint;
        }

        public void setEndpoint(String endpoint) {
            this.endpoint = endpoint;
        }

        public Integer getUnitId() {
            return unitId;
        }

        public void setUnitId(Integer unitId) {
            this.unitId = unitId;
        }

        public String getUsername() {
            return username;
        }

        public void setUsername(String username) {
            this.username = username;
        }

        public String getPassword() {
            return password;
        }

        public void setPassword(String password) {
            this.password = password;
        }

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public List<PointDefinition> getPoints() {
            return points;
        }

        public void setPoints(List<PointDefinition> points) {
            this.points = points;
        }
    }

    public static class PointDefinition {
        private String pointCode;
        private String address;
        private String unit = "";
        private double scale = 1.0d;

        public String getPointCode() {
            return pointCode;
        }

        public void setPointCode(String pointCode) {
            this.pointCode = pointCode;
        }

        public String getAddress() {
            return address;
        }

        public void setAddress(String address) {
            this.address = address;
        }

        public String getUnit() {
            return unit;
        }

        public void setUnit(String unit) {
            this.unit = unit;
        }

        public double getScale() {
            return scale;
        }

        public void setScale(double scale) {
            this.scale = scale;
        }
    }
}
