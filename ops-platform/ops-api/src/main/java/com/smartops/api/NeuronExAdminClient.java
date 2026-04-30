package com.smartops.api;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Service
public class NeuronExAdminClient {

    private final RestClient restClient;
    private final NeuronExProperties properties;

    private String bearerToken;

    public NeuronExAdminClient(RestClient.Builder builder, NeuronExProperties properties) {
        this.restClient = builder
                .baseUrl(properties.getBaseUrl())
                .build();
        this.properties = properties;
    }

    public boolean isEnabled() {
        return properties.isEnabled();
    }

    public void ensureSouthNode(String nodeName, String pluginName) {
        try {
            post("/api/neuron/node", Map.of("name", nodeName, "plugin", pluginName));
        } catch (HttpClientErrorException.Conflict ignored) {
            // Existing node is fine for idempotent sync.
        }
    }

    public void ensureNorthNode(String nodeName, String pluginName) {
        ensureSouthNode(nodeName, pluginName);
    }

    public void configureNode(String nodeName, Map<String, Object> params) {
        post("/api/neuron/node/setting", Map.of("node", nodeName, "params", params));
    }

    public void ensureGroup(String nodeName, String groupName, long intervalMillis) {
        Map<String, Object> request = Map.of(
                "node", nodeName,
                "group", groupName,
                "interval", intervalMillis
        );
        try {
            post("/api/neuron/group", request);
        } catch (HttpClientErrorException.Conflict ignored) {
            put("/api/neuron/group", Map.of(
                    "node", nodeName,
                    "group", groupName,
                    "new_name", groupName,
                    "interval", intervalMillis
            ));
        }
    }

    public List<String> getTagNames(String nodeName, String groupName) {
        JsonNode response;
        try {
            response = get("/api/neuron/tags?node={node}&group={group}", nodeName, groupName);
        } catch (HttpClientErrorException.NotFound | HttpClientErrorException.BadRequest ignored) {
            return List.of();
        }
        List<String> names = new ArrayList<>();
        JsonNode tags = response.path("tags");
        if (tags.isArray()) {
            for (JsonNode tag : tags) {
                String name = tag.path("name").asText("");
                if (!name.isBlank()) {
                    names.add(name);
                }
            }
        }
        return names;
    }

    public void addTags(String nodeName, String groupName, List<Map<String, Object>> tags) {
        if (tags.isEmpty()) {
            return;
        }
        post("/api/neuron/tags", Map.of(
                "node", nodeName,
                "group", groupName,
                "tags", tags
        ));
    }

    public void updateTags(String nodeName, String groupName, List<Map<String, Object>> tags) {
        if (tags.isEmpty()) {
            return;
        }
        put("/api/neuron/tags", Map.of(
                "node", nodeName,
                "group", groupName,
                "tags", tags
        ));
    }

    public List<NeuronExSubscription> getSubscriptions(String appName) {
        JsonNode response;
        try {
            response = get("/api/neuron/subscribe?app={app}", appName);
        } catch (HttpClientErrorException.NotFound | HttpClientErrorException.BadRequest ignored) {
            return List.of();
        }
        List<NeuronExSubscription> subscriptions = new ArrayList<>();
        JsonNode groups = response.path("groups");
        if (groups.isArray()) {
            for (JsonNode group : groups) {
                subscriptions.add(new NeuronExSubscription(
                        group.path("driver").asText(""),
                        group.path("group").asText(""),
                        group.path("params").path("topic").asText("")
                ));
            }
        }
        return subscriptions;
    }

    public void ensureSubscription(String appName, String driver, String group, String topic) {
        Map<String, Object> request = Map.of(
                "app", appName,
                "driver", driver,
                "group", group,
                "params", Map.of("topic", topic)
        );
        boolean exists = getSubscriptions(appName).stream()
                .anyMatch(item -> item.driver().equals(driver) && item.group().equals(group));
        if (exists) {
            put("/api/neuron/subscribe", request);
            return;
        }
        post("/api/neuron/subscribe", request);
    }

    public void startNode(String nodeName) {
        post("/api/neuron/node/ctl", Map.of("node", nodeName, "cmd", 0));
    }

    public void stopNode(String nodeName) {
        post("/api/neuron/node/ctl", Map.of("node", nodeName, "cmd", 1));
    }

    public List<NeuronExNodeState> getNodeStates() {
        JsonNode response = get("/api/neuron/node/state");
        List<NeuronExNodeState> states = new ArrayList<>();
        JsonNode items = response.path("states");
        if (items.isArray()) {
            for (JsonNode state : items) {
                states.add(new NeuronExNodeState(
                        state.path("node").asText(""),
                        state.path("running").asInt(0),
                        state.path("link").asInt(0),
                        state.path("rtt").asLong(0L)
                ));
            }
        }
        return states;
    }

    private JsonNode get(String uriTemplate, Object... uriVariables) {
        return withAuthRetry(() -> restClient.get()
                .uri(uriTemplate, uriVariables)
                .accept(MediaType.APPLICATION_JSON)
                .headers(headers -> headers.setBearerAuth(loginIfNeeded()))
                .retrieve()
                .body(JsonNode.class));
    }

    private void post(String uri, Object body) {
        withAuthRetry(() -> {
            restClient.post()
                    .uri(URI.create(uri))
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .headers(headers -> headers.setBearerAuth(loginIfNeeded()))
                    .body(body)
                    .retrieve()
                    .toBodilessEntity();
            return null;
        });
    }

    private void put(String uri, Object body) {
        withAuthRetry(() -> {
            restClient.put()
                    .uri(URI.create(uri))
                    .contentType(MediaType.APPLICATION_JSON)
                    .accept(MediaType.APPLICATION_JSON)
                    .headers(headers -> headers.setBearerAuth(loginIfNeeded()))
                    .body(body)
                    .retrieve()
                    .toBodilessEntity();
            return null;
        });
    }

    private String loginIfNeeded() {
        if (bearerToken != null && !bearerToken.isBlank()) {
            return bearerToken;
        }

        LoginResponse response = restClient.post()
                .uri("/api/login")
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)
                .body(Map.of(
                        "name", properties.getUsername(),
                        "password", properties.getPassword()
                ))
                .retrieve()
                .body(LoginResponse.class);

        if (response == null || response.token() == null || response.token().isBlank()) {
            throw new IllegalStateException("NeuronEX login returned no token.");
        }

        bearerToken = response.token();
        return bearerToken;
    }

    private <T> T withAuthRetry(NeuronExCall<T> action) {
        try {
            return action.run();
        } catch (HttpClientErrorException.Unauthorized unauthorized) {
            bearerToken = null;
            return action.run();
        }
    }

    private record LoginResponse(String token, String role) {
    }

    @FunctionalInterface
    private interface NeuronExCall<T> {
        T run();
    }

    public record NeuronExNodeState(
            String node,
            int running,
            int link,
            long rtt
    ) {
    }

    public record NeuronExSubscription(
            String driver,
            String group,
            String topic
    ) {
    }
}
