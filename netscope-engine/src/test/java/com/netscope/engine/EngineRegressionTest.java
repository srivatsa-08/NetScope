package com.netscope.engine;

import com.netscope.api.exception.SimulationException;
import com.netscope.api.exception.TopologyException;
import com.netscope.api.exception.ValidationException;
import com.netscope.api.model.Connection;
import com.netscope.api.model.ConnectionStatus;
import com.netscope.api.model.Device;
import com.netscope.api.model.DeviceType;
import com.netscope.api.model.NetworkTopology;
import com.netscope.api.model.Packet;
import com.netscope.api.model.PacketProtocol;
import com.netscope.api.model.PacketStatus;
import com.netscope.api.model.RouteComparison;
import com.netscope.api.model.RouteResult;
import com.netscope.api.model.RoutingAlgorithm;
import com.netscope.api.model.SimulationConfig;
import com.netscope.api.model.SimulationSnapshot;
import com.netscope.api.model.SimulationState;
import com.netscope.api.service.RoutingService;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class EngineRegressionTest {

    @Test
    void addDeviceSupportsNullNameUniqueIpsAndRejectsDuplicateUndirectedLinks() {
        EngineNetworkService network = new EngineNetworkService();

        Device first = network.addDevice(DeviceType.COMPUTER, null, 40, 60);
        Device second = network.addDevice(DeviceType.COMPUTER, "  ", 140, 60);

        assertFalse(first.name().isBlank());
        assertFalse(second.name().isBlank());
        assertNotEquals(first.name(), second.name());
        assertNotEquals(first.ipAddress(), second.ipAddress());

        Connection link = network.addConnection(first.id(), second.id());
        assertNotNull(link);

        assertThrows(TopologyException.class, () -> network.addConnection(first.id(), second.id()));
        assertThrows(TopologyException.class, () -> network.addConnection(second.id(), first.id()));
        assertThrows(ValidationException.class, () -> network.addConnection(first.id(), first.id()));
        assertThrows(TopologyException.class, () -> network.removeDevice("missing-dev"));
        assertThrows(TopologyException.class, () -> network.removeConnection("missing-conn"));
    }

    @Test
    void injectedRoutingServiceControlsBfsVsDijkstraAndSyncsLinkFailures() {
        EngineNetworkService network = new EngineNetworkService();
        Device src = network.addDevice(DeviceType.COMPUTER, "SRC", 0, 0);
        Device cheapMid1 = network.addDevice(DeviceType.ROUTER, "M1", 100, -50);
        Device cheapMid2 = network.addDevice(DeviceType.ROUTER, "M2", 200, -50);
        Device directExpensiveMid = network.addDevice(DeviceType.ROUTER, "EXP", 150, 50);
        Device dst = network.addDevice(DeviceType.SERVER, "DST", 300, 0);

        // 3-hop low total cost path: SRC -> M1 -> M2 -> DST (cost 3.0 total)
        Connection c1 = network.addConnection(new Connection("c-cheap-1", src.id(), cheapMid1.id(), "L1", 10000, 1.0, 0.0, 1.0, ConnectionStatus.ACTIVE));
        network.addConnection(new Connection("c-cheap-2", cheapMid1.id(), cheapMid2.id(), "L2", 10000, 1.0, 0.0, 1.0, ConnectionStatus.ACTIVE));
        network.addConnection(new Connection("c-cheap-3", cheapMid2.id(), dst.id(), "L3", 10000, 1.0, 0.0, 1.0, ConnectionStatus.ACTIVE));

        // 2-hop higher cost alternate path: SRC -> EXP -> DST (cost 40.0 total)
        network.addConnection(new Connection("c-alt-1", src.id(), directExpensiveMid.id(), "Alt1", 100, 10.0, 0.0, 20.0, ConnectionStatus.ACTIVE));
        network.addConnection(new Connection("c-alt-2", directExpensiveMid.id(), dst.id(), "Alt2", 100, 10.0, 0.0, 20.0, ConnectionStatus.ACTIVE));

        RoutingService stubRouting = new RoutingService() {
            @Override
            public RouteResult calculateRoute(NetworkTopology topology, String sourceId, String targetId, RoutingAlgorithm algorithm) {
                boolean link1Active = topology.connections().stream()
                        .anyMatch(c -> c.id().equals(c1.id()) && c.status() != ConnectionStatus.DOWN);
                if (algorithm == RoutingAlgorithm.BFS) {
                    List<String> path = List.of(src.id(), directExpensiveMid.id(), dst.id());
                    return new RouteResult(algorithm, sourceId, targetId, true, path, List.of("c-alt-1", "c-alt-2"), 2, 40.0, 20.0, "BFS 2-hop", null);
                }
                if (link1Active && sourceId.equals(src.id())) {
                    List<String> path = List.of(src.id(), cheapMid1.id(), cheapMid2.id(), dst.id());
                    return new RouteResult(algorithm, sourceId, targetId, true, path, List.of("c-cheap-1", "c-cheap-2", "c-cheap-3"), 3, 3.0, 3.0, "Dijkstra 3-hop cheap", null);
                }
                if (sourceId.equals(src.id())) {
                    List<String> path = List.of(src.id(), directExpensiveMid.id(), dst.id());
                    return new RouteResult(algorithm, sourceId, targetId, true, path, List.of("c-alt-1", "c-alt-2"), 2, 40.0, 20.0, "Rerouted 2-hop", null);
                }
                return RouteResult.unreachable(algorithm, sourceId, targetId, "No route");
            }

            @Override
            public RouteComparison compareRoutes(NetworkTopology topology, String sourceId, String targetId) {
                RouteResult bfs = calculateRoute(topology, sourceId, targetId, RoutingAlgorithm.BFS);
                RouteResult dij = calculateRoute(topology, sourceId, targetId, RoutingAlgorithm.DIJKSTRA);
                return new RouteComparison(sourceId, targetId, bfs, dij, bfs.totalCost() - dij.totalCost(), dij.hopCount() - bfs.hopCount(), "Stub");
            }
        };

        try (EngineSimulationService sim = new EngineSimulationService(network, stubRouting)) {
            assertThrows(SimulationException.class, sim::step);

            SimulationConfig bfsConfig = new SimulationConfig(src.id(), dst.id(), RoutingAlgorithm.BFS, PacketProtocol.ICMP, 256, 1, 16, 1.0, false);
            sim.start(network.getTopology(), bfsConfig);
            sim.pause();
            Packet bfsPkt = sim.getSnapshot().packets().get(0);
            assertEquals(List.of(src.id(), directExpensiveMid.id(), dst.id()), bfsPkt.routePath());

            SimulationConfig dijkstraConfig = new SimulationConfig(src.id(), dst.id(), RoutingAlgorithm.DIJKSTRA, PacketProtocol.TCP, 512, 1, 16, 1.0, false);
            sim.start(network.getTopology(), dijkstraConfig);
            // Calling step while RUNNING must pause scheduler and step cleanly
            SimulationSnapshot step1 = sim.step();
            assertEquals(SimulationState.PAUSED, step1.state());
            assertEquals(PacketStatus.IN_TRANSIT, step1.packets().get(0).status());

            // Fail c-cheap-1 mid-flight while packet is IN_TRANSIT from SRC -> M1; engine must sync with NetworkService and reroute via EXP
            sim.failConnection(c1.id());
            assertEquals(ConnectionStatus.DOWN, network.findConnection(c1.id()).orElseThrow().status());

            SimulationSnapshot snap = sim.getSnapshot();
            for (int i = 0; i < 30 && snap.state() != SimulationState.COMPLETED; i++) {
                snap = sim.step();
            }
            assertEquals(SimulationState.COMPLETED, snap.state());
            assertEquals(1, snap.deliveredCount());
            assertEquals(0, snap.droppedCount());
            assertEquals(List.of(src.id(), directExpensiveMid.id(), dst.id()), snap.packets().get(0).routePath());

            sim.restoreConnection(c1.id());
            assertEquals(ConnectionStatus.ACTIVE, network.findConnection(c1.id()).orElseThrow().status());
        }
    }
}
