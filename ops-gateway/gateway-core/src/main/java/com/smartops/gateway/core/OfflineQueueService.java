package com.smartops.gateway.core;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import jakarta.annotation.PostConstruct;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;

@Service
public class OfflineQueueService {

    private static final Logger log = LoggerFactory.getLogger(OfflineQueueService.class);

    private final ObjectMapper objectMapper;
    private final Path queuePath;
    private final int maxSize;

    public OfflineQueueService(ObjectMapper objectMapper, GatewayProperties properties) {
        this.objectMapper = objectMapper;
        this.queuePath = Paths.get(properties.getOfflineQueue().getPath());
        this.maxSize = properties.getOfflineQueue().getMaxSize();
    }

    @PostConstruct
    void init() {
        try {
            Path parent = queuePath.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            if (!Files.exists(queuePath)) {
                Files.createFile(queuePath);
            }
            log.info("Offline queue initialized at {}", queuePath.toAbsolutePath());
        } catch (IOException exception) {
            log.error("Failed to initialize offline queue at {}: {}", queuePath, exception.getMessage());
        }
    }

    public synchronized void enqueue(String topic, byte[] payload, int qos) {
        try {
            OfflineMessage message = new OfflineMessage(topic, payload, qos, System.currentTimeMillis());
            String json = objectMapper.writeValueAsString(message);

            // Trim if at capacity
            if (size() >= maxSize) {
                trimOldest();
            }

            try (BufferedWriter writer = Files.newBufferedWriter(queuePath, StandardCharsets.UTF_8, StandardOpenOption.APPEND)) {
                writer.write(json);
                writer.newLine();
            }
            log.debug("Enqueued offline message to {} (queue size: {})", topic, size());
        } catch (IOException exception) {
            log.warn("Failed to enqueue offline message: {}", exception.getMessage());
        }
    }

    public synchronized List<OfflineMessage> drain() {
        List<OfflineMessage> messages = new ArrayList<>();
        if (!Files.exists(queuePath) || size() == 0) {
            return messages;
        }

        try (BufferedReader reader = Files.newBufferedReader(queuePath, StandardCharsets.UTF_8)) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (!line.isBlank()) {
                    try {
                        messages.add(objectMapper.readValue(line, OfflineMessage.class));
                    } catch (Exception exception) {
                        log.warn("Skipping malformed offline queue entry: {}", exception.getMessage());
                    }
                }
            }
        } catch (IOException exception) {
            log.warn("Failed to read offline queue: {}", exception.getMessage());
        }

        // Clear the file after draining
        try {
            Files.write(queuePath, new byte[0], StandardOpenOption.TRUNCATE_EXISTING);
        } catch (IOException exception) {
            log.warn("Failed to truncate offline queue after drain: {}", exception.getMessage());
        }

        log.info("Drained {} messages from offline queue", messages.size());
        return messages;
    }

    public synchronized int size() {
        if (!Files.exists(queuePath)) {
            return 0;
        }
        try (BufferedReader reader = Files.newBufferedReader(queuePath, StandardCharsets.UTF_8)) {
            int count = 0;
            while (reader.readLine() != null) {
                count++;
            }
            return count;
        } catch (IOException exception) {
            return 0;
        }
    }

    private void trimOldest() throws IOException {
        List<String> lines = Files.readAllLines(queuePath, StandardCharsets.UTF_8);
        if (lines.isEmpty()) {
            return;
        }
        // Remove oldest 10% or at least 1
        int removeCount = Math.max(1, lines.size() / 10);
        List<String> kept = lines.subList(removeCount, lines.size());
        Files.write(queuePath, kept, StandardCharsets.UTF_8, StandardOpenOption.TRUNCATE_EXISTING);
        log.warn("Trimmed {} oldest messages from offline queue", removeCount);
    }

    public record OfflineMessage(String topic, byte[] payload, int qos, long enqueuedAt) {}
}
