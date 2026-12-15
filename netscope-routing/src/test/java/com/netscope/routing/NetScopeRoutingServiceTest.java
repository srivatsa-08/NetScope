package com.netscope.routing;

import com.netscope.api.model.Connection;
import com.netscope.api.model.ConnectionStatus;
import com.netscope.api.model.Device;
import com.netscope.api.model.DeviceStatus;
import com.netscope.api.model.DeviceType;
import com.netscope.api.model.NetworkTopology;
import com.netscope.api.model.RouteComparison;
import com.netscope.api.model.RouteResult;
import com.netscope.api.model.RoutingAlgorithm;
import com.netscope.api.sample.SampleTopologies;
import com.netscope.api.service.RoutingService;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class NetScopeRoutingServiceTest {

    private final RoutingService routingService = new NetScopeRoutingService();

    @Test
    void identifiesAsProductionImplementation() {
        assertFalse(routingService.isMockImplementation());
    }

    @Test
    void officeNetworkSeparatesBfsMinHopFromDijkstraMinCost() {
        NetworkTopology office = SampleTopologies.officeNetwork();

        RouteComparison comparison = routingService.compareRoutes(office, "pc-1", "srv-1");
        RouteResult bfs = comparison.bfsRoute();
        RouteResult dijkstra = comparison.dijkstraRoute();

        assertTrue(bfs.reachable());
        assertEquals(List.of("pc-1", "sw-1", "rtr-1", "srv-1"), bfs.devicePath());
        assertEquals(List.of("c-1", "c-3", "c-5"), bfs.connectionPath());
        assertEquals(3, bfs.hopCount());
        assertEquals(40.0, bfs.totalCost(), 0.001);
        assertEquals(34.5, bfs.estimatedLatencyMs(), 0.001);

        assertTrue(dijkstra.reachable());
        assertEquals(List.of("pc-1", "sw-1", "rtr-1", "rtr-3", "srv-1"), dijkstra.devicePath());
        assertEquals(List.of("c-1", "c-3", "c-6", "c-10"), dijkstra.connectionPath());
        assertEquals(4, dijkstra.hopCount());
        assertEquals(10.5, dijkstra.totalCost(), 0.001);
        assertEquals(12.0, dijkstra.estimatedLatencyMs(), 0.001);

        assertEquals(29.5, comparison.costDifference(), 0.001);
        assertEquals(1, comparison.hopDifference());
        assertFalse(comparison.recommendation().isBlank());
    }

    @Test
    void handlesAllSampleTopologiesCleanly() {
        for (var template : SampleTopologies.allTemplates()) {
            NetworkTopology topology = template.topology();
            String src = topology.devices().getFirst().id();
            String dst = topology.devices().getLast().id();

            for (RoutingAlgorithm alg : RoutingAlgorithm.values()) {
                RouteResult result = routingService.calculateRoute(topology, src, dst, alg);
                assertTrue(result.reachable(), "Expected reachable path in " + template.name() + " for " + alg);
                assertEquals(src, result.devicePath().getFirst());
                assertEquals(dst, result.devicePath().getLast());
                assertEquals(result.hopCount() + 1, result.devicePath().size());
                assertEquals(result.hopCount(), result.connectionPath().size());
            }
        }
    }

    @Test
    void recalculatesWhenLinkBecomesDegradedOrDown() {
        NetworkTopology diamond = new NetworkTopology(
                "diamond",
                "Diamond",
                "",
                List.of(
                        onlineDevice("a", DeviceType.COMPUTER),
                        onlineDevice("b", DeviceType.ROUTER),
                        onlineDevice("c", DeviceType.ROUTER),
                        onlineDevice("d", DeviceType.SERVER)
                ),
                List.of(
                        link("ab", "a", "b", 5.0, 5.0, ConnectionStatus.ACTIVE),
                        link("bd", "b", "d", 5.0, 5.0, ConnectionStatus.ACTIVE),
                        link("ac", "a", "c", 8.0, 8.0, ConnectionStatus.ACTIVE),
                        link("cd", "c", "d", 8.0, 8.0, ConnectionStatus.ACTIVE)
                ),
                Instant.now()
        );

        RouteResult initial = routingService.calculateRoute(diamond, "a", "d", RoutingAlgorithm.DIJKSTRA);
        assertEquals(List.of("a", "b", "d"), initial.devicePath());
        assertEquals(10.0, initial.totalCost(), 0.001);

        // Degrade ab (5.0 * 2.5 = 12.5 => a->b->d becomes 17.5 > 16.0 via a->c->d)
        NetworkTopology degraded = withConnectionStatus(diamond, "ab", ConnectionStatus.DEGRADED);
        RouteResult afterDegrade = routingService.calculateRoute(degraded, "a", "d", RoutingAlgorithm.DIJKSTRA);
        assertEquals(List.of("a", "c", "d"), afterDegrade.devicePath());
        assertEquals(16.0, afterDegrade.totalCost(), 0.001);

        // Take ac DOWN -> Dijkstra falls back to degraded a->b->d
        NetworkTopology linkDown = withConnectionStatus(degraded, "ac", ConnectionStatus.DOWN);
        RouteResult afterDown = routingService.calculateRoute(linkDown, "a", "d", RoutingAlgorithm.DIJKSTRA);
        assertEquals(List.of("a", "b", "d"), afterDown.devicePath());
        assertEquals(17.5, afterDown.totalCost(), 0.001);
    }

    @Test
    void ignoresOfflineAndMaintenanceDevicesWhileAllowingCongested() {
        NetworkTopology office = SampleTopologies.officeNetwork();

        // Mark rtr-3 OFFLINE -> Dijkstra must avoid rtr-3 and reroute via sw-2 or MPLS
        NetworkTopology rtr3Offline = withDeviceStatus(office, "rtr-3", DeviceStatus.OFFLINE);
        RouteResult rerouted = routingService.calculateRoute(rtr3Offline, "pc-1", "srv-1", RoutingAlgorithm.DIJKSTRA);
        assertTrue(rerouted.reachable());
        assertFalse(rerouted.devicePath().contains("rtr-3"));

        // Mark rtr-1 MAINTENANCE -> traffic reroutes via rtr-2 -> sw-2 -> rtr-3 -> srv-1
        NetworkTopology rtr1Maint = withDeviceStatus(office, "rtr-1", DeviceStatus.MAINTENANCE);
        RouteResult viaBackupRouter = routingService.calculateRoute(rtr1Maint, "pc-1", "srv-1", RoutingAlgorithm.BFS);
        assertTrue(viaBackupRouter.reachable());
        assertFalse(viaBackupRouter.devicePath().contains("rtr-1"));

        // Mark rtr-3 CONGESTED -> still forwards traffic
        NetworkTopology rtr3Congested = withDeviceStatus(office, "rtr-3", DeviceStatus.CONGESTED);
        RouteResult congested = routingService.calculateRoute(rtr3Congested, "pc-1", "srv-1", RoutingAlgorithm.DIJKSTRA);
        assertTrue(congested.reachable());
        assertTrue(congested.devicePath().contains("rtr-3"));
    }

    @Test
    void selectsLowestCostAmongParallelLinksAndBreaksEqualCostTiesByFewerHops() {
        NetworkTopology parallelAndTied = new NetworkTopology(
                "parallel",
                "Parallel & Tied",
                "",
                List.of(
                        onlineDevice("s", DeviceType.COMPUTER),
                        onlineDevice("m", DeviceType.ROUTER),
                        onlineDevice("t", DeviceType.SERVER)
                ),
                List.of(
                        link("sm-slow", "s", "m", 40.0, 40.0, ConnectionStatus.ACTIVE),
                        link("sm-fast", "s", "m", 5.0, 5.0, ConnectionStatus.ACTIVE),
                        link("mt-1", "m", "t", 5.0, 5.0, ConnectionStatus.ACTIVE),
                        // Direct link with identical total cost (10.0) but fewer hops (1 vs 2)
                        link("st-direct", "s", "t", 10.0, 10.0, ConnectionStatus.ACTIVE)
                ),
                Instant.now()
        );

        RouteResult direct = routingService.calculateRoute(parallelAndTied, "s", "t", RoutingAlgorithm.DIJKSTRA);
        assertEquals(List.of("s", "t"), direct.devicePath());
        assertEquals(1, direct.hopCount());
        assertEquals(10.0, direct.totalCost(), 0.001);

        // Verify parallel link selection from s to m picks sm-fast
        RouteResult toMidBfs = routingService.calculateRoute(parallelAndTied, "s", "m", RoutingAlgorithm.BFS);
        RouteResult toMidDijkstra = routingService.calculateRoute(parallelAndTied, "s", "m", RoutingAlgorithm.DIJKSTRA);
        assertEquals(List.of("sm-fast"), toMidBfs.connectionPath());
        assertEquals(List.of("sm-fast"), toMidDijkstra.connectionPath());
    }

    @Test
    void handlesUnreachableEmptyNullAndSameNodeEdgeCases() {
        RouteResult nullTopo = routingService.calculateRoute(null, "a", "b", RoutingAlgorithm.BFS);
        assertFalse(nullTopo.reachable());

        NetworkTopology empty = NetworkTopology.empty("empty", "Empty");
        assertFalse(routingService.calculateRoute(empty, "a", "b", RoutingAlgorithm.DIJKSTRA).reachable());

        NetworkTopology bus = SampleTopologies.busTopology();
        RouteResult sameNode = routingService.calculateRoute(bus, "bus-pc1", "bus-pc1", RoutingAlgorithm.DIJKSTRA);
        assertTrue(sameNode.reachable());
        assertEquals(0, sameNode.hopCount());
        assertEquals(0.0, sameNode.totalCost(), 0.001);
        assertEquals(List.of("bus-pc1"), sameNode.devicePath());
        assertTrue(sameNode.connectionPath().isEmpty());

        // Missing ID
        assertFalse(routingService.calculateRoute(bus, "bus-pc1", "missing", RoutingAlgorithm.BFS).reachable());

        // Offline source or destination
        NetworkTopology srcOffline = withDeviceStatus(bus, "bus-pc1", DeviceStatus.OFFLINE);
        assertFalse(routingService.calculateRoute(srcOffline, "bus-pc1", "bus-srv", RoutingAlgorithm.BFS).reachable());

        // Cut bridge link -> partitioned graph
        NetworkTopology partitioned = withConnectionStatus(bus, "bus-c2", ConnectionStatus.DOWN);
        RouteComparison cmp = routingService.compareRoutes(partitioned, "bus-pc1", "bus-srv");
        assertFalse(cmp.bfsRoute().reachable());
        assertFalse(cmp.dijkstraRoute().reachable());
        assertEquals(0.0, cmp.costDifference(), 0.001);
        assertEquals(0, cmp.hopDifference());
        assertTrue(cmp.recommendation().contains("unreachable"));
    }

    @Test
    void reportsHigherLatencyAccuratelyWhenCheaperPathHasHigherLatency() {
        NetworkTopology asymmetric = new NetworkTopology(
                "asymmetric",
                "Cost vs Latency",
                "",
                List.of(
                        onlineDevice("src", DeviceType.COMPUTER),
                        onlineDevice("mid1", DeviceType.ROUTER),
                        onlineDevice("mid2", DeviceType.ROUTER),
                        onlineDevice("dst", DeviceType.SERVER)
                ),
                List.of(
                        // Direct link: expensive cost (20.0), low latency (2.0 ms)
                        link("direct", "src", "dst", 2.0, 20.0, ConnectionStatus.ACTIVE),
                        // Multi-hop: cheap cost (3.0 total), high latency (40.0 ms)
                        link("h1", "src", "mid1", 15.0, 1.0, ConnectionStatus.ACTIVE),
                        link("h2", "mid1", "mid2", 15.0, 1.0, ConnectionStatus.ACTIVE),
                        link("h3", "mid2", "dst", 10.0, 1.0, ConnectionStatus.ACTIVE)
                ),
                Instant.now()
        );

        RouteComparison cmp = routingService.compareRoutes(asymmetric, "src", "dst");
        assertEquals(List.of("src", "dst"), cmp.bfsRoute().devicePath());
        assertEquals(List.of("src", "mid1", "mid2", "dst"), cmp.dijkstraRoute().devicePath());
        assertTrue(cmp.costDifference() > 0.0);
        assertEquals(2, cmp.hopDifference());
        assertTrue(cmp.recommendation().contains("higher latency"),
                "Expected recommendation to mention higher latency, got: " + cmp.recommendation());
    }

    @Test
    void reroutesCleanlyOnRingAndMeshFailuresAndRejectsNullAlgorithm() {
        NetworkTopology ring = SampleTopologies.ringTopology();
        RouteResult ringInitial = routingService.calculateRoute(ring, "ring-r1", "ring-r4", RoutingAlgorithm.DIJKSTRA);
        assertEquals(List.of("ring-r1", "ring-r2", "ring-r3", "ring-r4"), ringInitial.devicePath());

        // Cut ring-c2 -> Dijkstra must reroute counter-clockwise via ring-r6 -> ring-r5 -> ring-r4
        NetworkTopology ringCut = withConnectionStatus(ring, "ring-c2", ConnectionStatus.DOWN);
        RouteResult ringRerouted = routingService.calculateRoute(ringCut, "ring-r1", "ring-r4", RoutingAlgorithm.DIJKSTRA);
        assertTrue(ringRerouted.reachable());
        assertEquals(List.of("ring-r1", "ring-r6", "ring-r5", "ring-r4"), ringRerouted.devicePath());

        NetworkTopology mesh = SampleTopologies.meshTopology();
        NetworkTopology meshDegraded = withConnectionStatus(
                withConnectionStatus(mesh, "mesh-c1", ConnectionStatus.DOWN),
                "mesh-c4",
                ConnectionStatus.DEGRADED
        );
        RouteResult meshRerouted = routingService.calculateRoute(meshDegraded, "mesh-1", "mesh-3", RoutingAlgorithm.DIJKSTRA);
        assertTrue(meshRerouted.reachable());

        assertThrows(NullPointerException.class,
                () -> routingService.calculateRoute(ring, "ring-r1", "ring-r4", null));
    }

    private static Device onlineDevice(String id, DeviceType type) {
        return new Device(id, id.toUpperCase(), type, DeviceStatus.ONLINE,
                "10.0.0.1", "255.255.255.0", "02:00:00:00:00:01", 0, 0, 64, 1.0, "");
    }

    private static Connection link(String id, String a, String b, double latencyMs, double cost, ConnectionStatus status) {
        return new Connection(id, a, b, id, 1000, latencyMs, 0.0, cost, status);
    }

    private static NetworkTopology withConnectionStatus(NetworkTopology topo, String connId, ConnectionStatus status) {
        List<Connection> updated = topo.connections().stream()
                .map(c -> c.id().equals(connId) ? c.withStatus(status) : c)
                .toList();
        return new NetworkTopology(topo.id(), topo.name(), topo.description(), topo.devices(), updated, Instant.now());
    }

    private static NetworkTopology withDeviceStatus(NetworkTopology topo, String deviceId, DeviceStatus status) {
        List<Device> updated = topo.devices().stream()
                .map(d -> d.id().equals(deviceId) ? d.withStatus(status) : d)
                .toList();
        return new NetworkTopology(topo.id(), topo.name(), topo.description(), updated, topo.connections(), Instant.now());
    }
}
