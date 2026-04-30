package com.smartops.api;

import com.smartops.core.GatewayRuntimeCollectorStatus;
import com.smartops.core.GatewayRuntimeConfigSyncStatus;
import com.smartops.core.GatewayRuntimeStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.List;

@Service
public class GatewayRuntimeService {

    private final GatewayRuntimeSnapshotService gatewayRuntimeSnapshotService;
    private final NeuronExProperties neuronExProperties;
    private final NeuronExRuntimeService neuronExRuntimeService;
    private final RestClient restClient;
    private final String runtimeBaseUrl;

    public GatewayRuntimeService(
            GatewayRuntimeSnapshotService gatewayRuntimeSnapshotService,
            NeuronExProperties neuronExProperties,
            NeuronExRuntimeService neuronExRuntimeService,
            @Value("${smartops.gateway.runtime-base-url:http://localhost:8090}") String runtimeBaseUrl
    ) {
        this.gatewayRuntimeSnapshotService = gatewayRuntimeSnapshotService;
        this.neuronExProperties = neuronExProperties;
        this.neuronExRuntimeService = neuronExRuntimeService;
        this.runtimeBaseUrl = runtimeBaseUrl;
        this.restClient = RestClient.builder()
                .baseUrl(runtimeBaseUrl)
                .build();
    }

    public GatewayRuntimeStatus status() {
        if (neuronExProperties.isEnabled()) {
            return neuronExRuntimeService.status();
        }
        GatewayRuntimeStatus cachedStatus = gatewayRuntimeSnapshotService.latest();
        if (cachedStatus != null) {
            return cachedStatus;
        }

        try {
            return fetchLiveStatus();
        } catch (RestClientException exception) {
            return unavailable(exception.getMessage());
        }
    }

    public GatewayRuntimeStatus syncNow() {
        if (neuronExProperties.isEnabled()) {
            return neuronExRuntimeService.syncNow();
        }
        try {
            GatewayRuntimeConfigSyncStatus configSync = restClient.post()
                    .uri("/gateway/config/sync")
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(GatewayRuntimeConfigSyncStatus.class);
            GatewayRuntimeStatus latestStatus = fetchLiveStatus();
            if (configSync == null) {
                return latestStatus;
            }
            GatewayRuntimeStatus mergedStatus = new GatewayRuntimeStatus(
                    latestStatus.gatewayId(),
                    latestStatus.mode(),
                    latestStatus.configuredCollectors(),
                    latestStatus.activeCollectors(),
                    latestStatus.lastPublishedAt(),
                    configSync,
                    latestStatus.collectors()
            );
            gatewayRuntimeSnapshotService.save(mergedStatus);
            return mergedStatus;
        } catch (RestClientException exception) {
            return unavailable(exception.getMessage());
        }
    }

    private GatewayRuntimeStatus fetchLiveStatus() {
        GatewayRuntimeStatus status = restClient.get()
                .uri("/gateway/status")
                .accept(MediaType.APPLICATION_JSON)
                .retrieve()
                .body(GatewayRuntimeStatus.class);
        if (status == null) {
            throw new RestClientException("Gateway returned empty status payload.");
        }
        gatewayRuntimeSnapshotService.save(status);
        return status;
    }

    private GatewayRuntimeStatus unavailable(String errorMessage) {
        return new GatewayRuntimeStatus(
                runtimeBaseUrl,
                "UNREACHABLE",
                0,
                0,
                0L,
                new GatewayRuntimeConfigSyncStatus("PLATFORM_PROXY", "ERROR", System.currentTimeMillis(), errorMessage),
                List.of(new GatewayRuntimeCollectorStatus(
                        "platform-gateway-link",
                        "N/A",
                        false,
                        "ERROR",
                        0L,
                        0L,
                        0,
                        errorMessage
                ))
        );
    }
}
