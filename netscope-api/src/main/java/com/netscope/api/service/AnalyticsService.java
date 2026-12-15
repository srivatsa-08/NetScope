package com.netscope.api.service;

import com.netscope.api.model.AnalyticsReport;
import com.netscope.api.model.NetworkTopology;
import com.netscope.api.model.SimulationSnapshot;

/**
 * Contract for aggregating topology health and packet simulation telemetry into dashboard reports.
 * <p>
 * Assigned implementation module: {@code netscope-routing} (Lenovo LOQ teammate).
 * Implementations must consume only shared {@link NetworkTopology} and {@link SimulationSnapshot}
 * models from {@code netscope-api} without depending on {@code netscope-engine}, and must set
 * {@code provenance} accurately to distinguish live simulation metrics from mock baselines.
 */
public interface AnalyticsService {

    AnalyticsReport generateReport(NetworkTopology topology, SimulationSnapshot simulationSnapshot);

    default boolean isMockImplementation() {
        return false;
    }
}
