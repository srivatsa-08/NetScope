package com.netscope.api.service;

import com.netscope.api.model.NetworkTopology;
import com.netscope.api.model.RouteComparison;
import com.netscope.api.model.RouteResult;
import com.netscope.api.model.RoutingAlgorithm;

/**
 * Contract for shortest-path calculation and algorithm comparison.
 * <p>
 * Assigned implementation module: {@code netscope-routing} (Lenovo LOQ teammate).
 * Implementations must ignore {@code DOWN} links and non-forwarding devices ({@code OFFLINE}/{@code MAINTENANCE}),
 * returning {@link RouteResult#unreachable} rather than {@code null} when no path exists.
 * Cost is dimensionless; latency is reported in milliseconds (ms).
 */
public interface RoutingService {

    RouteResult calculateRoute(
            NetworkTopology topology,
            String sourceDeviceId,
            String destinationDeviceId,
            RoutingAlgorithm algorithm
    );

    RouteComparison compareRoutes(
            NetworkTopology topology,
            String sourceDeviceId,
            String destinationDeviceId
    );

    default boolean isMockImplementation() {
        return false;
    }
}
