package com.netscope.routing.bfs;

import com.netscope.api.model.Connection;
import com.netscope.api.model.Device;
import com.netscope.api.model.RouteResult;
import com.netscope.api.model.RoutingAlgorithm;
import com.netscope.routing.graph.TopologyGraph;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Queue;
import java.util.Set;

/**
 * Deterministic Breadth-First Search router optimizing for minimum hop count across active links.
 */
public final class BfsRouteFinder {

    /**
     * Computes a minimum-hop path from {@code sourceDeviceId} to {@code destinationDeviceId}.
     * Caller must ensure endpoints have already been validated via {@link TopologyGraph#validateEndpoints}.
     */
    public RouteResult findRoute(TopologyGraph graph, String sourceDeviceId, String destinationDeviceId) {
        long startNanos = System.nanoTime();

        Queue<String> queue = new ArrayDeque<>();
        Set<String> visited = new HashSet<>();
        Map<String, String> parentDevice = new HashMap<>();
        Map<String, Connection> parentConnection = new HashMap<>();

        queue.add(sourceDeviceId);
        visited.add(sourceDeviceId);

        boolean found = false;
        while (!queue.isEmpty()) {
            String current = queue.poll();
            if (current.equals(destinationDeviceId)) {
                found = true;
                break;
            }
            for (TopologyGraph.Edge edge : graph.neighbors(current)) {
                String next = edge.neighborId();
                // Neighbors are sorted by (neighborId, effectiveCost, connectionId), so the
                // first active link to an unvisited neighbor also picks the lowest-cost parallel link.
                if (visited.add(next)) {
                    parentDevice.put(next, current);
                    parentConnection.put(next, edge.connection());
                    queue.add(next);
                }
            }
        }

        if (!found) {
            Device src = graph.findDevice(sourceDeviceId);
            Device dst = graph.findDevice(destinationDeviceId);
            String srcName = src != null ? src.name() : sourceDeviceId;
            String dstName = dst != null ? dst.name() : destinationDeviceId;
            return RouteResult.unreachable(
                    RoutingAlgorithm.BFS,
                    sourceDeviceId,
                    destinationDeviceId,
                    "BFS: No active path between " + srcName + " and " + dstName + "."
            );
        }

        long elapsedNanos = System.nanoTime() - startNanos;
        return graph.reconstructRoute(
                RoutingAlgorithm.BFS,
                sourceDeviceId,
                destinationDeviceId,
                parentDevice,
                parentConnection,
                elapsedNanos
        );
    }
}
