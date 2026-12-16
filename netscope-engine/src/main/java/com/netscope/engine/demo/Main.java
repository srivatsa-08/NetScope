package com.netscope.engine.demo;

import com.netscope.api.model.Device;
import com.netscope.api.model.DeviceType;
import com.netscope.api.model.Packet;
import com.netscope.api.model.PacketProtocol;
import com.netscope.api.model.RoutingAlgorithm;
import com.netscope.api.model.SimulationConfig;
import com.netscope.api.model.SimulationEvent;
import com.netscope.api.model.SimulationSnapshot;
import com.netscope.api.model.SimulationState;
import com.netscope.engine.EngineNetworkService;
import com.netscope.engine.EngineSimulationService;

/**
 * Standalone headless console demo for {@code netscope-engine}.
 */
public class Main {

    public static void main(String[] args) {
        EngineNetworkService networkService = new EngineNetworkService();
        Device pc1 = networkService.addDevice(DeviceType.COMPUTER, "PC-1", 0, 0);
        Device router = networkService.addDevice(DeviceType.ROUTER, "Router-1", 100, 0);
        Device pc2 = networkService.addDevice(DeviceType.COMPUTER, "PC-2", 200, 0);

        networkService.addConnection(pc1.id(), router.id());
        networkService.addConnection(router.id(), pc2.id());

        SimulationConfig config = new SimulationConfig(
                pc1.id(),
                pc2.id(),
                RoutingAlgorithm.DIJKSTRA,
                PacketProtocol.ICMP,
                512,
                3,
                16,
                1.0,
                false
        );

        try (EngineSimulationService sim = new EngineSimulationService()) {
            sim.start(networkService.getTopology(), config);
            sim.pause();

            System.out.println("=== NetScope Engine Console Demo ===");
            System.out.println("Topology: " + pc1.name() + " -> " + router.name() + " -> " + pc2.name());

            int printedEvents = 0;
            SimulationSnapshot snapshot = sim.getSnapshot();
            while (snapshot.state() != SimulationState.COMPLETED) {
                snapshot = sim.step();
                var events = snapshot.recentEvents();
                for (int i = printedEvents; i < events.size(); i++) {
                    SimulationEvent evt = events.get(i);
                    System.out.printf("[Tick %02d] %-20s | %s%n",
                            evt.tick(), evt.type(), evt.message());
                }
                printedEvents = events.size();
            }

            System.out.println("\n=== Final Metrics ===");
            System.out.println("State:           " + snapshot.state());
            System.out.println("Total Ticks:     " + snapshot.currentTick());
            System.out.println("Delivered:       " + snapshot.deliveredCount());
            System.out.println("Dropped:         " + snapshot.droppedCount());
            System.out.printf("Avg Latency:     %.2f ms%n", snapshot.averageLatencyMs());
            System.out.printf("Throughput:      %.4f Mbps%n", snapshot.throughputMbps());
            for (Packet p : snapshot.packets()) {
                System.out.printf("  %s -> %s (latency=%.2f ms)%n", p.id(), p.status(), p.accumulatedLatencyMs());
            }
        }
    }
}
