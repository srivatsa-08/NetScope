package com.netscope.routing;

import com.netscope.api.model.NetworkTopology;
import com.netscope.api.model.RouteComparison;
import com.netscope.api.model.RouteResult;
import com.netscope.api.model.RoutingAlgorithm;
import com.netscope.api.service.RoutingService;
import com.netscope.routing.bfs.BfsRouteFinder;
import com.netscope.routing.dijkstra.DijkstraRouteFinder;
import com.netscope.routing.graph.TopologyGraph;

/**
 * Production {@link RoutingService} implementation providing deterministic BFS (minimum-hop)
 * and Dijkstra (minimum weighted cost) routing, failure-aware recalculation, and route comparison.
 */
public final class NetScopeRoutingService implements RoutingService {

    private final BfsRouteFinder bfsRouteFinder = new BfsRouteFinder();
    private final DijkstraRouteFinder dijkstraRouteFinder = new DijkstraRouteFinder();

    @Override
    public RouteResult calculateRoute(
            NetworkTopology topology,
            String sourceDeviceId,
            String destinationDeviceId,
            RoutingAlgorithm algorithm
    ) {
        TopologyGraph graph = TopologyGraph.from(topology);
        return calculateWithGraph(graph, sourceDeviceId, destinationDeviceId, algorithm);
    }

    @Override
    public RouteComparison compareRoutes(
            NetworkTopology topology,
            String sourceDeviceId,
            String destinationDeviceId
    ) {
        TopologyGraph graph = TopologyGraph.from(topology);
        RouteResult bfs = calculateWithGraph(graph, sourceDeviceId, destinationDeviceId, RoutingAlgorithm.BFS);
        RouteResult dijkstra = calculateWithGraph(graph, sourceDeviceId, destinationDeviceId, RoutingAlgorithm.DIJKSTRA);

        String safeSource = sourceDeviceId == null ? "" : sourceDeviceId;
        String safeDestination = destinationDeviceId == null ? "" : destinationDeviceId;

        if (!bfs.reachable() || !dijkstra.reachable()) {
            String reason = !bfs.reachable() ? bfs.summary() : dijkstra.summary();
            return new RouteComparison(
                    safeSource,
                    safeDestination,
                    bfs,
                    dijkstra,
                    0.0,
                    0,
                    "Destination unreachable: " + reason
            );
        }

        double costDifference = bfs.totalCost() - dijkstra.totalCost();
        int hopDifference = dijkstra.hopCount() - bfs.hopCount();
        String recommendation = buildRecommendation(bfs, dijkstra, costDifference, hopDifference);

        return new RouteComparison(
                safeSource,
                safeDestination,
                bfs,
                dijkstra,
                costDifference,
                hopDifference,
                recommendation
        );
    }

    @Override
    public boolean isMockImplementation() {
        return false;
    }

    private RouteResult calculateWithGraph(
            TopologyGraph graph,
            String sourceDeviceId,
            String destinationDeviceId,
            RoutingAlgorithm algorithm
    ) {
        RouteResult terminal = graph.validateEndpoints(algorithm, sourceDeviceId, destinationDeviceId);
        if (terminal != null) {
            return terminal;
        }
        return switch (algorithm) {
            case BFS -> bfsRouteFinder.findRoute(graph, sourceDeviceId, destinationDeviceId);
            case DIJKSTRA -> dijkstraRouteFinder.findRoute(graph, sourceDeviceId, destinationDeviceId);
        };
    }

    private String buildRecommendation(
            RouteResult bfs,
            RouteResult dijkstra,
            double costDifference,
            int hopDifference
    ) {
        if (bfs.devicePath().equals(dijkstra.devicePath())
                && bfs.connectionPath().equals(dijkstra.connectionPath())) {
            return String.format(
                    "BFS and Dijkstra selected the identical optimal path (%d hop%s, cost %.1f, %.1f ms).",
                    dijkstra.hopCount(),
                    dijkstra.hopCount() == 1 ? "" : "s",
                    dijkstra.totalCost(),
                    dijkstra.estimatedLatencyMs()
            );
        }
        if (costDifference > 0.01) {
            double latencyDiff = bfs.estimatedLatencyMs() - dijkstra.estimatedLatencyMs();
            String latencyNote;
            if (latencyDiff > 0.05) {
                latencyNote = String.format("%.1f ms lower latency", latencyDiff);
            } else if (latencyDiff < -0.05) {
                latencyNote = String.format("%.1f ms higher latency", -latencyDiff);
            } else {
                latencyNote = "equivalent estimated latency";
            }
            return String.format(
                    "Dijkstra saves %.1f path cost (%s) over BFS with %+d hop%s.",
                    costDifference,
                    latencyNote,
                    hopDifference,
                    Math.abs(hopDifference) == 1 ? "" : "s"
            );
        }
        return String.format(
                "BFS achieves minimum hop count (%d vs %d) with comparable path cost (%.1f vs %.1f).",
                bfs.hopCount(),
                dijkstra.hopCount(),
                bfs.totalCost(),
                dijkstra.totalCost()
        );
    }
}
