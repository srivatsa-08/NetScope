package com.netscope.routing.graph;

import com.netscope.api.model.Connection;
import com.netscope.api.model.ConnectionStatus;
import com.netscope.api.model.Device;
import com.netscope.api.model.NetworkTopology;
import com.netscope.api.model.RouteResult;
import com.netscope.api.model.RoutingAlgorithm;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable, deterministic adjacency projection of a {@link NetworkTopology}.
 * <p>
 * Filters out {@link ConnectionStatus#DOWN} links and links attached to non-forwarding devices
 * ({@code OFFLINE} or {@code MAINTENANCE}), while supporting parallel undirected links between
 * the same pair of devices.
 */
public final class TopologyGraph {

    /**
     * Directed view of an undirected active connection from a source node to {@code neighborId}.
     */
    public record Edge(String neighborId, Connection connection) {
        public double effectiveCost() {
            return connection.effectiveCost();
        }
    }

    private static final Comparator<Edge> EDGE_ORDER = Comparator
            .comparing(Edge::neighborId)
            .thenComparingDouble(Edge::effectiveCost)
            .thenComparing(edge -> edge.connection().id());

    private final Map<String, Device> devicesById;
    private final Map<String, List<Edge>> adjacency;

    private TopologyGraph(Map<String, Device> devicesById, Map<String, List<Edge>> adjacency) {
        this.devicesById = devicesById;
        this.adjacency = adjacency;
    }

    /**
     * Projects a live {@link NetworkTopology} snapshot into an immutable routing graph.
     */
    public static TopologyGraph from(NetworkTopology topology) {
        if (topology == null || topology.devices().isEmpty()) {
            return new TopologyGraph(Map.of(), Map.of());
        }

        Map<String, Device> devices = new HashMap<>();
        Map<String, List<Edge>> mutableAdj = new HashMap<>();
        for (Device device : topology.devices()) {
            devices.put(device.id(), device);
            mutableAdj.put(device.id(), new ArrayList<>());
        }

        for (Connection connection : topology.connections()) {
            if (connection.status() == ConnectionStatus.DOWN) {
                continue;
            }
            Device a = devices.get(connection.sourceDeviceId());
            Device b = devices.get(connection.targetDeviceId());
            if (a != null && b != null && a.canForwardTraffic() && b.canForwardTraffic()) {
                mutableAdj.get(a.id()).add(new Edge(b.id(), connection));
                mutableAdj.get(b.id()).add(new Edge(a.id(), connection));
            }
        }

        Map<String, List<Edge>> immutableAdj = new HashMap<>(mutableAdj.size());
        for (Map.Entry<String, List<Edge>> entry : mutableAdj.entrySet()) {
            List<Edge> edges = entry.getValue();
            edges.sort(EDGE_ORDER);
            immutableAdj.put(entry.getKey(), List.copyOf(edges));
        }

        return new TopologyGraph(Collections.unmodifiableMap(devices), Collections.unmodifiableMap(immutableAdj));
    }

    public boolean isEmpty() {
        return devicesById.isEmpty();
    }

    public Device findDevice(String deviceId) {
        return deviceId == null ? null : devicesById.get(deviceId);
    }

    public List<Edge> neighbors(String deviceId) {
        return adjacency.getOrDefault(deviceId, List.of());
    }

    /**
     * Validates topology and endpoints prior to path search, returning a terminal
     * {@link RouteResult} for empty, missing, disabled, or trivial same-node queries,
     * or {@code null} when graph search should proceed.
     */
    public RouteResult validateEndpoints(
            RoutingAlgorithm algorithm,
            String sourceDeviceId,
            String destinationDeviceId
    ) {
        Objects.requireNonNull(algorithm, "Routing algorithm must not be null");
        String safeSource = sourceDeviceId == null ? "" : sourceDeviceId;
        String safeDestination = destinationDeviceId == null ? "" : destinationDeviceId;

        if (isEmpty()) {
            return RouteResult.unreachable(algorithm, safeSource, safeDestination,
                    "Network topology is empty.");
        }
        if (safeSource.isBlank() || safeDestination.isBlank()) {
            return RouteResult.unreachable(algorithm, safeSource, safeDestination,
                    "Source and destination device IDs must not be blank.");
        }

        Device source = findDevice(sourceDeviceId);
        Device destination = findDevice(destinationDeviceId);
        if (source == null || destination == null) {
            return RouteResult.unreachable(algorithm, sourceDeviceId, destinationDeviceId,
                    "Source or destination device is not present in the topology.");
        }
        if (!source.canForwardTraffic()) {
            return RouteResult.unreachable(algorithm, sourceDeviceId, destinationDeviceId,
                    "Source device " + source.name() + " is " + source.status().getLabel() + ".");
        }
        if (!destination.canForwardTraffic()) {
            return RouteResult.unreachable(algorithm, sourceDeviceId, destinationDeviceId,
                    "Destination device " + destination.name() + " is " + destination.status().getLabel() + ".");
        }
        if (sourceDeviceId.equals(destinationDeviceId)) {
            return new RouteResult(
                    algorithm,
                    sourceDeviceId,
                    destinationDeviceId,
                    true,
                    List.of(sourceDeviceId),
                    List.of(),
                    0,
                    0.0,
                    0.0,
                    algorithm.name() + ": 0 hops (source and destination are identical)",
                    Instant.now()
            );
        }
        return null;
    }

    /**
     * Reconstructs a reachable {@link RouteResult} from parent pointers produced by a path finder.
     */
    public RouteResult reconstructRoute(
            RoutingAlgorithm algorithm,
            String sourceDeviceId,
            String destinationDeviceId,
            Map<String, String> parentDevice,
            Map<String, Connection> parentConnection,
            long elapsedNanos
    ) {
        List<String> devicePath = new ArrayList<>();
        List<String> connectionPath = new ArrayList<>();
        double totalCost = 0.0;
        double totalLatencyMs = 0.0;

        String current = destinationDeviceId;
        while (current != null) {
            devicePath.add(current);
            Connection conn = parentConnection.get(current);
            if (conn != null) {
                connectionPath.add(conn.id());
                totalCost += conn.effectiveCost();
                Device currentDevice = devicesById.get(current);
                double processingDelay = currentDevice != null ? currentDevice.processingDelayMs() : 0.0;
                totalLatencyMs += conn.latencyMs() + processingDelay;
            }
            current = parentDevice.get(current);
        }

        Collections.reverse(devicePath);
        Collections.reverse(connectionPath);

        double computeMs = elapsedNanos / 1_000_000.0;
        String summary = String.format(
                "%s: %d hop%s • Cost %.1f • Est. Latency %.1f ms (%.2f ms compute)",
                algorithm.name(),
                connectionPath.size(),
                connectionPath.size() == 1 ? "" : "s",
                totalCost,
                totalLatencyMs,
                computeMs
        );

        return new RouteResult(
                algorithm,
                sourceDeviceId,
                destinationDeviceId,
                true,
                devicePath,
                connectionPath,
                connectionPath.size(),
                totalCost,
                totalLatencyMs,
                summary,
                Instant.now()
        );
    }
}
