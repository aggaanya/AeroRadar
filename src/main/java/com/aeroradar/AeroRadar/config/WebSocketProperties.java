package com.aeroradar.AeroRadar.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

@ConfigurationProperties("aeroradar.websocket")
public record WebSocketProperties(
        @DefaultValue("64") int queueCapacity,
        @DefaultValue("16") int maxSessions,
        @DefaultValue("2s") Duration sendTimeout
) {
    public WebSocketProperties {
        if (queueCapacity < 1 || maxSessions < 1) {
            throw new IllegalArgumentException("WebSocket queue capacity and session limit must be positive");
        }
        if (sendTimeout == null || sendTimeout.compareTo(Duration.ofMillis(1)) < 0
                || sendTimeout.compareTo(Duration.ofSeconds(10)) > 0
                || sendTimeout.getNano() % 1_000_000 != 0) {
            throw new IllegalArgumentException("WebSocket send timeout must be between 1ms and 10s in whole milliseconds");
        }
    }
}
