package com.smartops.gateway.core;

import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.RequestEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Map;

@Service
public class PlatformGatewayConfigClient {

    private final RestTemplate restTemplate;
    private final GatewayProperties properties;

    private String bearerToken;
    private long tokenExpiresAt;

    public PlatformGatewayConfigClient(RestTemplateBuilder builder, GatewayProperties properties) {
        this.restTemplate = builder
                .setConnectTimeout(Duration.ofSeconds(5))
                .setReadTimeout(Duration.ofSeconds(10))
                .build();
        this.properties = properties;
    }

    public List<GatewayProperties.CollectorDefinition> listCollectors() {
        String token = loginIfNeeded();
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(token);

        RequestEntity<Void> request = new RequestEntity<>(
                headers,
                HttpMethod.GET,
                URI.create(properties.getPlatformBaseUrl() + "/api/gateway/collectors")
        );

        GatewayCollectorResponse[] response = restTemplate.exchange(
                request,
                GatewayCollectorResponse[].class
        ).getBody();

        if (response == null) {
            return List.of();
        }

        return List.of(response).stream().map(GatewayCollectorResponse::toCollectorDefinition).toList();
    }

    private String loginIfNeeded() {
        if (bearerToken != null && System.currentTimeMillis() < tokenExpiresAt - 30_000L) {
            return bearerToken;
        }

        GatewayProperties.RemoteConfig remoteConfig = properties.getRemoteConfig();
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        HttpEntity<Map<String, String>> request = new HttpEntity<>(
                Map.of(
                        "username", remoteConfig.getUsername(),
                        "password", remoteConfig.getPassword()
                ),
                headers
        );

        LoginResponse response = restTemplate.postForObject(
                properties.getPlatformBaseUrl() + "/api/auth/login",
                request,
                LoginResponse.class
        );

        if (response == null || response.token() == null || response.token().isBlank()) {
            throw new IllegalStateException("Platform login returned no token.");
        }

        bearerToken = response.token();
        tokenExpiresAt = response.expiresAt();
        return bearerToken;
    }

    private record LoginResponse(String token, long expiresAt) {
    }

    private record GatewayCollectorResponse(
            String collectorId,
            String protocol,
            String projectId,
            String deviceId,
            String endpoint,
            Integer unitId,
            String username,
            String password,
            boolean enabled,
            List<GatewayCollectorPointResponse> points
    ) {
        private GatewayProperties.CollectorDefinition toCollectorDefinition() {
            GatewayProperties.CollectorDefinition definition = new GatewayProperties.CollectorDefinition();
            definition.setCollectorId(collectorId);
            definition.setProtocol(protocol);
            definition.setProjectId(projectId);
            definition.setDeviceId(deviceId);
            definition.setEndpoint(endpoint);
            definition.setUnitId(unitId);
            definition.setUsername(username);
            definition.setPassword(password);
            definition.setEnabled(enabled);
            definition.setPoints(points == null ? List.of() : points.stream()
                    .map(GatewayCollectorPointResponse::toPointDefinition)
                    .toList());
            return definition;
        }
    }

    private record GatewayCollectorPointResponse(
            String pointCode,
            String address,
            String unit,
            double scale
    ) {
        private GatewayProperties.PointDefinition toPointDefinition() {
            GatewayProperties.PointDefinition point = new GatewayProperties.PointDefinition();
            point.setPointCode(pointCode);
            point.setAddress(address);
            point.setUnit(unit);
            point.setScale(scale);
            return point;
        }
    }
}
