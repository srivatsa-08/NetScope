package com.netscope.api.model;

import java.util.List;
import java.util.Objects;

/**
 * Immutable snapshot of a simulated network packet at a discrete simulation tick.
 */
public record Packet(
        String id,
        String sourceDeviceId,
        String destinationDeviceId,
        PacketProtocol protocol,
        int sizeBytes,
        int ttl,
        int priority,
        PacketStatus status,
        List<String> routePath,
        int currentHopIndex,
        double hopProgress,
        long createdTick,
        long updatedTick,
        double accumulatedLatencyMs,
        String dropReason
) {
    public Packet {
        Objects.requireNonNull(id, "Packet id must not be null");
        Objects.requireNonNull(sourceDeviceId, "Source device id must not be null");
        Objects.requireNonNull(destinationDeviceId, "Destination device id must not be null");
        Objects.requireNonNull(protocol, "Protocol must not be null");
        Objects.requireNonNull(status, "Status must not be null");
        if (sizeBytes <= 0) {
            throw new IllegalArgumentException("Packet size must be positive");
        }
        if (ttl <= 0) {
            throw new IllegalArgumentException("TTL must be positive");
        }
        routePath = routePath == null ? List.of() : List.copyOf(routePath);
        hopProgress = Math.max(0.0, Math.min(1.0, hopProgress));
        dropReason = dropReason == null ? "" : dropReason;
    }

    public String currentDeviceId() {
        if (routePath.isEmpty()) {
            return sourceDeviceId;
        }
        int idx = Math.max(0, Math.min(currentHopIndex, routePath.size() - 1));
        return routePath.get(idx);
    }

    public String nextDeviceId() {
        if (routePath.isEmpty() || currentHopIndex + 1 >= routePath.size()) {
            return currentDeviceId();
        }
        return routePath.get(currentHopIndex + 1);
    }
}
