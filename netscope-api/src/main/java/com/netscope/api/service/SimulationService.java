package com.netscope.api.service;

import com.netscope.api.model.NetworkTopology;
import com.netscope.api.model.SimulationConfig;
import com.netscope.api.model.SimulationSnapshot;

/**
 * Contract for discrete-event packet simulation lifecycle and real-time updates.
 * <p>
 * Assigned implementation module: {@code netscope-engine} (Acer Nitro teammate).
 * Implementations may invoke {@link SimulationListener#onSnapshotUpdated} from background worker
 * threads; daemon threads and {@link AutoCloseable} cleanup are expected for clean shutdown.
 * Packet sizes are in bytes, latency in ms, and throughput in Mbps.
 */
public interface SimulationService {

    @FunctionalInterface
    interface SimulationListener {
        void onSnapshotUpdated(SimulationSnapshot snapshot);
    }

    SimulationSnapshot getSnapshot();

    void start(NetworkTopology topology, SimulationConfig config);

    void pause();

    void resume();

    SimulationSnapshot step();

    void reset();

    void updateSpeed(double speedMultiplier);

    void failConnection(String connectionId);

    void restoreConnection(String connectionId);

    void addListener(SimulationListener listener);

    void removeListener(SimulationListener listener);

    default boolean isMockImplementation() {
        return false;
    }
}
