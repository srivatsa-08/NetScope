package com.netscope.api.model;

import java.util.Objects;

/**
 * Parameters used to launch or step a packet simulation run.
 */
public record SimulationConfig(
        String sourceDeviceId,
        String destinationDeviceId,
        RoutingAlgorithm algorithm,
        PacketProtocol protocol,
        int packetSizeBytes,
        int packetCount,
        int ttl,
        double speedMultiplier,
        boolean simulateLinkJitter
) {
    public SimulationConfig {
        Objects.requireNonNull(sourceDeviceId, "Source device id must not be null");
        Objects.requireNonNull(destinationDeviceId, "Destination device id must not be null");
        Objects.requireNonNull(algorithm, "Routing algorithm must not be null");
        Objects.requireNonNull(protocol, "Protocol must not be null");
        if (sourceDeviceId.isBlank() || destinationDeviceId.isBlank()) {
            throw new IllegalArgumentException("Source and destination device ids must not be blank");
        }
        if (packetSizeBytes < 64 || packetSizeBytes > 65535) {
            throw new IllegalArgumentException("Packet size must be between 64 and 65535 bytes");
        }
        if (packetCount < 1 || packetCount > 500) {
            throw new IllegalArgumentException("Packet count must be between 1 and 500");
        }
        if (ttl < 1 || ttl > 255) {
            throw new IllegalArgumentException("TTL must be between 1 and 255");
        }
        if (!Double.isFinite(speedMultiplier) || speedMultiplier <= 0.0 || speedMultiplier > 10.0) {
            throw new IllegalArgumentException("Speed multiplier must be finite and between 0.0 (exclusive) and 10.0");
        }
    }
}
