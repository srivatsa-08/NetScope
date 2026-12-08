package com.netscope.api.model;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Result of a path calculation between two devices using a specific routing algorithm.
 */
public record RouteResult(
        RoutingAlgorithm algorithm,
        String sourceDeviceId,
        String destinationDeviceId,
        boolean reachable,
        List<String> devicePath,
        List<String> connectionPath,
        int hopCount,
        double totalCost,
        double estimatedLatencyMs,
        String summary,
        Instant computedAt
) {
    public RouteResult {
        Objects.requireNonNull(algorithm, "Algorithm must not be null");
        Objects.requireNonNull(sourceDeviceId, "Source device id must not be null");
        Objects.requireNonNull(destinationDeviceId, "Destination device id must not be null");
        devicePath = devicePath == null ? List.of() : List.copyOf(devicePath);
        connectionPath = connectionPath == null ? List.of() : List.copyOf(connectionPath);
        summary = summary == null ? "" : summary;
        computedAt = computedAt == null ? Instant.now() : computedAt;
    }

    public static RouteResult unreachable(RoutingAlgorithm algorithm, String sourceId, String destinationId, String reason) {
        return new RouteResult(
                algorithm,
                sourceId,
                destinationId,
                false,
                List.of(),
                List.of(),
                0,
                Double.POSITIVE_INFINITY,
                Double.POSITIVE_INFINITY,
                reason == null ? "Destination unreachable" : reason,
                Instant.now()
        );
    }
}
