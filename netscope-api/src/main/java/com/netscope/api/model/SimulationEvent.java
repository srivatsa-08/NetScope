package com.netscope.api.model;

import java.time.Instant;
import java.util.Objects;

/**
 * Immutable audit record emitted during packet simulation.
 */
public record SimulationEvent(
        String id,
        long tick,
        Instant timestamp,
        SimulationEventType type,
        String packetId,
        String deviceId,
        String connectionId,
        String message
) {
    public SimulationEvent {
        Objects.requireNonNull(id, "Event id must not be null");
        Objects.requireNonNull(type, "Event type must not be null");
        timestamp = timestamp == null ? Instant.now() : timestamp;
        message = message == null ? "" : message;
    }
}
