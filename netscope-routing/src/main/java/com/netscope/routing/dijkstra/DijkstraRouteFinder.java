package com.netscope.routing.dijkstra;

import com.netscope.api.model.Connection;
import com.netscope.api.model.Device;
import com.netscope.api.model.RouteResult;
import com.netscope.api.model.RoutingAlgorithm;
import com.netscope.routing.graph.TopologyGraph;

import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.PriorityQueue;

/**
 * Deterministic Dijkstra router optimizing for minimum weighted {@link Connection#effectiveCost()}.
 */
public final class DijkstraRouteFinder {

    private record NodeState(String deviceId, double totalCost, int hops) implements Comparable<NodeState> {
        private static final Comparator<NodeState> ORDER = Comparator
                .comparingDouble(NodeState::totalCost)
                .thenComparingInt(NodeState::hops)
                .thenComparing(NodeState::deviceId);

        @Override
        public int compareTo(NodeState other) {
            return ORDER.compare(this, other);
        }
    }

    /**
     * Computes a minimum-cost path from {@code sourceDeviceId} to {@code destinationDeviceId}.
     * Caller must ensure endpoints have already been validated via {@link TopologyGraph#validateEndpoints}.
     */
    public RouteResult findRoute(TopologyGraph graph, String sourceDeviceId, String destinationDeviceId) {
        long startNanos = System.nanoTime();

        Map<String, Double> bestCost = new HashMap<>();
        Map<String, Integer> bestHops = new HashMap<>();
        Map<String, String> parentDevice = new HashMap<>();
        Map<String, Connection> parentConnection = new HashMap<>();
        PriorityQueue<NodeState> pq = new PriorityQueue<>();

        bestCost.put(sourceDeviceId, 0.0);
        bestHops.put(sourceDeviceId, 0);
        pq.add(new NodeState(sourceDeviceId, 0.0, 0));

        boolean found = false;
        while (!pq.isEmpty()) {
            NodeState current = pq.poll();
            double recordedCost = bestCost.getOrDefault(current.deviceId(), Double.POSITIVE_INFINITY);
            int recordedHops = bestHops.getOrDefault(current.deviceId(), Integer.MAX_VALUE);
            if (current.totalCost() > recordedCost
                    || (Double.compare(current.totalCost(), recordedCost) == 0 && current.hops() > recordedHops)) {
                continue;
            }
            if (current.deviceId().equals(destinationDeviceId)) {
                found = true;
                break;
            }

            for (TopologyGraph.Edge edge : graph.neighbors(current.deviceId())) {
                double edgeCost = edge.effectiveCost();
                if (!Double.isFinite(edgeCost)) {
                    continue;
                }
                String next = edge.neighborId();
                double candidateCost = current.totalCost() + edgeCost;
                int candidateHops = current.hops() + 1;

                double prevBestCost = bestCost.getOrDefault(next, Double.POSITIVE_INFINITY);
                int prevBestHops = bestHops.getOrDefault(next, Integer.MAX_VALUE);

                boolean strictlyCheaper = candidateCost < prevBestCost;
                boolean equalCostFewerHops = Double.compare(candidateCost, prevBestCost) == 0
                        && candidateHops < prevBestHops;

                if (strictlyCheaper || equalCostFewerHops) {
                    bestCost.put(next, candidateCost);
                    bestHops.put(next, candidateHops);
                    parentDevice.put(next, current.deviceId());
                    parentConnection.put(next, edge.connection());
                    pq.add(new NodeState(next, candidateCost, candidateHops));
                }
            }
        }

        if (!found) {
            Device src = graph.findDevice(sourceDeviceId);
            Device dst = graph.findDevice(destinationDeviceId);
            String srcName = src != null ? src.name() : sourceDeviceId;
            String dstName = dst != null ? dst.name() : destinationDeviceId;
            return RouteResult.unreachable(
                    RoutingAlgorithm.DIJKSTRA,
                    sourceDeviceId,
                    destinationDeviceId,
                    "Dijkstra: No active path between " + srcName + " and " + dstName + "."
            );
        }

        long elapsedNanos = System.nanoTime() - startNanos;
        return graph.reconstructRoute(
                RoutingAlgorithm.DIJKSTRA,
                sourceDeviceId,
                destinationDeviceId,
                parentDevice,
                parentConnection,
                elapsedNanos
        );
    }
}
