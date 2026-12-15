package com.netscope.api.model;

import java.util.Objects;

/**
 * Side-by-side comparison between BFS and Dijkstra routes for the same source-destination pair.
 */
public record RouteComparison(
        String sourceDeviceId,
        String destinationDeviceId,
        RouteResult bfsRoute,
        RouteResult dijkstraRoute,
        double costDifference,
        int hopDifference,
        String recommendation
) {
    public RouteComparison {
        Objects.requireNonNull(sourceDeviceId, "Source device id must not be null");
        Objects.requireNonNull(destinationDeviceId, "Destination device id must not be null");
        Objects.requireNonNull(bfsRoute, "BFS route must not be null");
        Objects.requireNonNull(dijkstraRoute, "Dijkstra route must not be null");
        recommendation = recommendation == null ? "" : recommendation;
    }
}
