package com.smartops.api;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "smartops.neuronex")
public class NeuronExProperties {

    private boolean enabled;
    private String baseUrl = "http://localhost:8085";
    private String username = "admin";
    private String password = "0000";
    private String uplinkTopic = "neuronex/v1/uplink";
    private String statusTopic = "neuronex/v1/status";
    private String writeReqTopic = "neuronex/v1/write/req";
    private String writeRespTopic = "neuronex/v1/write/resp";
    private String northAppName = "smartops-mqtt";
    private String defaultGroup = "default";
    private int statusReportIntervalSeconds = 5;
    private int cacheMemorySizeMb = 32;
    private int cacheDiskSizeMb = 128;
    private int cacheSyncIntervalMs = 250;

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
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

    public String getUplinkTopic() {
        return uplinkTopic;
    }

    public void setUplinkTopic(String uplinkTopic) {
        this.uplinkTopic = uplinkTopic;
    }

    public String getStatusTopic() {
        return statusTopic;
    }

    public void setStatusTopic(String statusTopic) {
        this.statusTopic = statusTopic;
    }

    public String getWriteReqTopic() {
        return writeReqTopic;
    }

    public void setWriteReqTopic(String writeReqTopic) {
        this.writeReqTopic = writeReqTopic;
    }

    public String getWriteRespTopic() {
        return writeRespTopic;
    }

    public void setWriteRespTopic(String writeRespTopic) {
        this.writeRespTopic = writeRespTopic;
    }

    public String getNorthAppName() {
        return northAppName;
    }

    public void setNorthAppName(String northAppName) {
        this.northAppName = northAppName;
    }

    public String getDefaultGroup() {
        return defaultGroup;
    }

    public void setDefaultGroup(String defaultGroup) {
        this.defaultGroup = defaultGroup;
    }

    public int getStatusReportIntervalSeconds() {
        return statusReportIntervalSeconds;
    }

    public void setStatusReportIntervalSeconds(int statusReportIntervalSeconds) {
        this.statusReportIntervalSeconds = statusReportIntervalSeconds;
    }

    public int getCacheMemorySizeMb() {
        return cacheMemorySizeMb;
    }

    public void setCacheMemorySizeMb(int cacheMemorySizeMb) {
        this.cacheMemorySizeMb = cacheMemorySizeMb;
    }

    public int getCacheDiskSizeMb() {
        return cacheDiskSizeMb;
    }

    public void setCacheDiskSizeMb(int cacheDiskSizeMb) {
        this.cacheDiskSizeMb = cacheDiskSizeMb;
    }

    public int getCacheSyncIntervalMs() {
        return cacheSyncIntervalMs;
    }

    public void setCacheSyncIntervalMs(int cacheSyncIntervalMs) {
        this.cacheSyncIntervalMs = cacheSyncIntervalMs;
    }
}
