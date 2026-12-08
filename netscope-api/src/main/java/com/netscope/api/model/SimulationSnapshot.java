package com.netscope.api.model;

import java.util.List;
import java.util.Objects;

/**
 * Point-in-time view of simulation progress consumed by the UI and analytics modules.
 */
public record SimulationSnapshot(
        SimulationState state,
        long currentTick,
        RoutingAlgorithm activeAlgorithm,
        List<Packet> packets,
        List<SimulationEvent> recentEvents,
        int deliveredCount,
        int droppedCount,
        int queuedCount,
        int inTransitCount,
        double averageLatencyMs,
        double throughputMbps,
        boolean mockData
) {
    public SimulationSnapshot {
        Objects.requireNonNull(state, "Simulation state must not be null");
        Objects.requireNonNull(activeAlgorithm, "Active algorithm must not be null");
        packets = packets == null ? List.of() : List.copyOf(packets);
        recentEvents = recentEvents == null ? List.of() : List.copyOf(recentEvents);
    }

    public static SimulationSnapshot idle(RoutingAlgorithm algorithm, boolean mockData) {
        return new SimulationSnapshot(
                SimulationState.IDLE,
                0L,
                algorithm == null ? RoutingAlgorithm.DIJKSTRA : algorithm,
                List.of(),
                List.of(),
                0,
                0,
                0,
                0,
                0.0,
                0.0,
                mockData
        );
    }
}
