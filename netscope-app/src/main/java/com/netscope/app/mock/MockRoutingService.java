package com.netscope.app.mock;

import com.netscope.api.model.Connection;
import com.netscope.api.model.ConnectionStatus;
import com.netscope.api.model.Device;
import com.netscope.api.model.NetworkTopology;
import com.netscope.api.model.RouteComparison;
import com.netscope.api.model.RouteResult;
import com.netscope.api.model.RoutingAlgorithm;
import com.netscope.api.service.RoutingService;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Queue;
import java.util.Set;

/**
 * Temporary mock RoutingService used by the UI until netscope-routing (Lenovo LOQ teammate) is integrated.
 * Implements deterministic BFS and Dijkstra traversal for realistic frontend verification.
 */
public class MockRoutingService implements RoutingService {

    @Override
    public RouteResult calculateRoute(
            NetworkTopology topology,
            String sourceDeviceId,
            String destinationDeviceId,
            RoutingAlgorithm algorithm
    ) {
        if (topology == null || topology.devices().isEmpty()) {
            return RouteResult.unreachable(algorithm, safeId(sourceDeviceId), safeId(destinationDeviceId),
                    "Network topology is empty.");
        }
        Map<String, Device> deviceMap = new HashMap<>();
        for (Device d : topology.devices()) {
            deviceMap.put(d.id(), d);
        }
        Device src = deviceMap.get(sourceDeviceId);
        Device dst = deviceMap.get(destinationDeviceId);
        if (src == null || dst == null) {
            return RouteResult.unreachable(algorithm, safeId(sourceDeviceId), safeId(destinationDeviceId),
                    "Source or destination device is not present in the topology.");
        }
        if (!src.canForwardTraffic()) {
            return RouteResult.unreachable(algorithm, sourceDeviceId, destinationDeviceId,
                    "Source device " + src.name() + " is " + src.status().getLabel() + ".");
        }
        if (!dst.canForwardTraffic()) {
            return RouteResult.unreachable(algorithm, sourceDeviceId, destinationDeviceId,
                    "Destination device " + dst.name() + " is " + dst.status().getLabel() + ".");
        }
        if (sourceDeviceId.equals(destinationDeviceId)) {
            return new RouteResult(algorithm, sourceDeviceId, destinationDeviceId, true,
                    List.of(sourceDeviceId), List.of(), 0, 0.0, 0.0,
                    "[Mock] Source and destination are the same node (0 hops).", Instant.now());
        }

        Map<String, List<Connection>> adjacency = buildActiveAdjacency(topology, deviceMap);
        return switch (algorithm) {
            case BFS -> runBfs(adjacency, deviceMap, sourceDeviceId, destinationDeviceId);
            case DIJKSTRA -> runDijkstra(adjacency, deviceMap, sourceDeviceId, destinationDeviceId);
        };
    }

    @Override
    public RouteComparison compareRoutes(NetworkTopology topology, String sourceDeviceId, String destinationDeviceId) {
        RouteResult bfs = calculateRoute(topology, sourceDeviceId, destinationDeviceId, RoutingAlgorithm.BFS);
        RouteResult dijkstra = calculateRoute(topology, sourceDeviceId, destinationDeviceId, RoutingAlgorithm.DIJKSTRA);

        if (!bfs.reachable() && !dijkstra.reachable()) {
            return new RouteComparison(
                    safeId(sourceDeviceId),
                    safeId(destinationDeviceId),
                    bfs,
                    dijkstra,
                    0.0,
                    0,
                    "[Mock] Destination is unreachable by both algorithms. Check offline devices or DOWN links."
            );
        }

        double costDiff = bfs.totalCost() - dijkstra.totalCost();
        int hopDiff = dijkstra.hopCount() - bfs.hopCount();
        String recommendation;
        if (Math.abs(costDiff) < 0.01 && hopDiff == 0) {
            recommendation = "[Mock] Both BFS and Dijkstra selected the identical optimal path.";
        } else if (costDiff > 0.5) {
            recommendation = String.format(
                    "[Mock] Dijkstra saves %.1f path cost (%.1f ms lower latency) by avoiding high-weight links (+%d hop%s).",
                    costDiff, Math.max(0.0, bfs.estimatedLatencyMs() - dijkstra.estimatedLatencyMs()),
                    Math.max(0, hopDiff), hopDiff == 1 ? "" : "s"
            );
        } else {
            recommendation = "[Mock] BFS minimizes hop count while keeping comparable path cost.";
        }

        return new RouteComparison(sourceDeviceId, destinationDeviceId, bfs, dijkstra, costDiff, hopDiff, recommendation);
    }

    @Override
    public boolean isMockImplementation() {
        return true;
    }

    private Map<String, List<Connection>> buildActiveAdjacency(NetworkTopology topology, Map<String, Device> deviceMap) {
        Map<String, List<Connection>> adj = new HashMap<>();
        for (Device d : topology.devices()) {
            adj.put(d.id(), new ArrayList<>());
        }
        for (Connection c : topology.connections()) {
            if (c.status() == ConnectionStatus.DOWN) {
                continue;
            }
            Device a = deviceMap.get(c.sourceDeviceId());
            Device b = deviceMap.get(c.targetDeviceId());
            if (a != null && b != null && a.canForwardTraffic() && b.canForwardTraffic()) {
                adj.get(a.id()).add(c);
                adj.get(b.id()).add(c);
            }
        }
        return adj;
    }

    private RouteResult runBfs(
            Map<String, List<Connection>> adj,
            Map<String, Device> deviceMap,
            String src,
            String dst
    ) {
        Queue<String> queue = new ArrayDeque<>();
        Set<String> visited = new HashSet<>();
        Map<String, String> parentDevice = new HashMap<>();
        Map<String, Connection> parentConnection = new HashMap<>();

        queue.add(src);
        visited.add(src);

        boolean found = false;
        while (!queue.isEmpty()) {
            String curr = queue.poll();
            if (curr.equals(dst)) {
                found = true;
                break;
            }
            for (Connection edge : adj.getOrDefault(curr, List.of())) {
                String next = edge.otherEndpoint(curr);
                if (visited.add(next)) {
                    parentDevice.put(next, curr);
                    parentConnection.put(next, edge);
                    queue.add(next);
                }
            }
        }

        if (!found) {
            return RouteResult.unreachable(RoutingAlgorithm.BFS, src, dst,
                    "[Mock BFS] No active path between " + deviceMap.get(src).name() + " and " + deviceMap.get(dst).name() + ".");
        }
        return reconstructPath(RoutingAlgorithm.BFS, src, dst, parentDevice, parentConnection, deviceMap);
    }

    private RouteResult runDijkstra(
            Map<String, List<Connection>> adj,
            Map<String, Device> deviceMap,
            String src,
            String dst
    ) {
        Map<String, Double> dist = new HashMap<>();
        Map<String, String> parentDevice = new HashMap<>();
        Map<String, Connection> parentConnection = new HashMap<>();
        PriorityQueue<NodeDist> pq = new PriorityQueue<>(Comparator.comparingDouble(NodeDist::cost));

        dist.put(src, 0.0);
        pq.add(new NodeDist(src, 0.0));

        while (!pq.isEmpty()) {
            NodeDist curr = pq.poll();
            if (curr.cost() > dist.getOrDefault(curr.id(), Double.POSITIVE_INFINITY)) {
                continue;
            }
            if (curr.id().equals(dst)) {
                break;
            }
            for (Connection edge : adj.getOrDefault(curr.id(), List.of())) {
                String next = edge.otherEndpoint(curr.id());
                double newCost = curr.cost() + edge.effectiveCost();
                if (newCost < dist.getOrDefault(next, Double.POSITIVE_INFINITY)) {
                    dist.put(next, newCost);
                    parentDevice.put(next, curr.id());
                    parentConnection.put(next, edge);
                    pq.add(new NodeDist(next, newCost));
                }
            }
        }

        if (!dist.containsKey(dst)) {
            return RouteResult.unreachable(RoutingAlgorithm.DIJKSTRA, src, dst,
                    "[Mock Dijkstra] No active path between " + deviceMap.get(src).name() + " and " + deviceMap.get(dst).name() + ".");
        }
        return reconstructPath(RoutingAlgorithm.DIJKSTRA, src, dst, parentDevice, parentConnection, deviceMap);
    }

    private RouteResult reconstructPath(
            RoutingAlgorithm algorithm,
            String src,
            String dst,
            Map<String, String> parentDevice,
            Map<String, Connection> parentConnection,
            Map<String, Device> deviceMap
    ) {
        List<String> devicePath = new ArrayList<>();
        List<String> connPath = new ArrayList<>();
        double totalCost = 0.0;
        double totalLatency = 0.0;

        String curr = dst;
        while (curr != null) {
            devicePath.add(curr);
            Connection conn = parentConnection.get(curr);
            if (conn != null) {
                connPath.add(conn.id());
                totalCost += conn.effectiveCost();
                totalLatency += conn.latencyMs() + deviceMap.get(curr).processingDelayMs();
            }
            curr = parentDevice.get(curr);
        }
        Collections.reverse(devicePath);
        Collections.reverse(connPath);

        String summary = String.format("[Mock %s] %d hops • Cost %.1f • Est. Latency %.1f ms",
                algorithm.name(), connPath.size(), totalCost, totalLatency);

        return new RouteResult(
                algorithm,
                src,
                dst,
                true,
                devicePath,
                connPath,
                connPath.size(),
                totalCost,
                totalLatency,
                summary,
                Instant.now()
        );
    }

    private String safeId(String id) {
        return id == null ? "" : id;
    }

    private record NodeDist(String id, double cost) {
    }
}
