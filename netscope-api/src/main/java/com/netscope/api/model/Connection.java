package com.netscope.api.model;

import java.util.Objects;

/**
 * Immutable representation of an undirected network link between two devices.
 */
public record Connection(
        String id,
        String sourceDeviceId,
        String targetDeviceId,
        String label,
        int bandwidthMbps,
        double latencyMs,
        double packetLossRate,
        double cost,
        ConnectionStatus status
) {
    public Connection {
        Objects.requireNonNull(id, "Connection id must not be null");
        Objects.requireNonNull(sourceDeviceId, "Source device id must not be null");
        Objects.requireNonNull(targetDeviceId, "Target device id must not be null");
        Objects.requireNonNull(status, "Connection status must not be null");
        if (id.isBlank()) {
            throw new IllegalArgumentException("Connection id must not be blank");
        }
        if (sourceDeviceId.equals(targetDeviceId)) {
            throw new IllegalArgumentException("Self-connections are not permitted");
        }
        if (bandwidthMbps <= 0) {
            throw new IllegalArgumentException("Bandwidth must be positive");
        }
        if (!Double.isFinite(latencyMs) || latencyMs < 0) {
            throw new IllegalArgumentException("Latency must be finite and non-negative");
        }
        if (!Double.isFinite(packetLossRate) || packetLossRate < 0.0 || packetLossRate > 1.0) {
            throw new IllegalArgumentException("Packet loss rate must be finite and between 0.0 and 1.0");
        }
        if (!Double.isFinite(cost) || cost <= 0) {
            throw new IllegalArgumentException("Link cost must be finite and positive");
        }
        label = label == null ? "" : label;
    }

    public boolean connects(String deviceA, String deviceB) {
        return (sourceDeviceId.equals(deviceA) && targetDeviceId.equals(deviceB))
                || (sourceDeviceId.equals(deviceB) && targetDeviceId.equals(deviceA));
    }

    public boolean involves(String deviceId) {
        return sourceDeviceId.equals(deviceId) || targetDeviceId.equals(deviceId);
    }

    public String otherEndpoint(String deviceId) {
        if (sourceDeviceId.equals(deviceId)) {
            return targetDeviceId;
        }
        if (targetDeviceId.equals(deviceId)) {
            return sourceDeviceId;
        }
        throw new IllegalArgumentException("Device " + deviceId + " is not an endpoint of connection " + id);
    }

    public double effectiveCost() {
        return switch (status) {
            case ACTIVE -> cost;
            case DEGRADED -> cost * 2.5;
            case DOWN -> Double.POSITIVE_INFINITY;
        };
    }

    public Connection withStatus(ConnectionStatus newStatus) {
        return new Connection(id, sourceDeviceId, targetDeviceId, label, bandwidthMbps, latencyMs, packetLossRate, cost, newStatus);
    }

    public Connection withMetrics(int newBandwidthMbps, double newLatencyMs, double newLossRate, double newCost) {
        return new Connection(id, sourceDeviceId, targetDeviceId, label, newBandwidthMbps, newLatencyMs, newLossRate, newCost, status);
    }
}
