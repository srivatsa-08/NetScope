package com.netscope.app;

import com.netscope.api.exception.SimulationException;
import com.netscope.api.exception.TopologyException;
import com.netscope.api.exception.ValidationException;
import com.netscope.api.model.AnalyticsReport;
import com.netscope.api.model.Connection;
import com.netscope.api.model.DataProvenance;
import com.netscope.api.model.Device;
import com.netscope.api.model.DeviceStatus;
import com.netscope.api.model.DeviceType;
import com.netscope.api.model.NetworkSnapshot;
import com.netscope.api.model.NetworkTopology;
import com.netscope.api.model.PacketProtocol;
import com.netscope.api.model.RouteComparison;
import com.netscope.api.model.RouteResult;
import com.netscope.api.model.RoutingAlgorithm;
import com.netscope.api.model.SaveSlotInfo;
import com.netscope.api.model.SimulationConfig;
import com.netscope.api.model.SimulationEventType;
import com.netscope.api.model.SimulationSnapshot;
import com.netscope.api.model.SimulationState;
import com.netscope.api.sample.SampleTopologies;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class MockServicesIntegrationTest {

    private ServiceRegistry registry;

    @BeforeEach
    void setUp() {
        registry = ServiceRegistry.createWithMocks();
    }

    @AfterEach
    void tearDown() {
        registry.close();
    }

    @Test
    void serviceRegistryWiresAllSixContracts() {
        assertNotNull(registry.networkService());
        assertNotNull(registry.routingService());
        assertNotNull(registry.simulationService());
        assertNotNull(registry.analyticsService());
        assertNotNull(registry.storageService());
        assertNotNull(registry.templateService());
        assertEquals(5, registry.templateService().getTemplates().size());
    }

    @Test
    void networkServiceSupportsAddMoveRemoveAndUndoRedo() {
        int initialDevices = registry.networkService().getDevices().size();
        Device added = registry.networkService().addDevice(DeviceType.COMPUTER, "QA-PC", 120, 120);
        assertEquals(initialDevices + 1, registry.networkService().getDevices().size());

        registry.networkService().moveDevice(added.id(), 240, 300);
        assertEquals(240, registry.networkService().findDevice(added.id()).orElseThrow().x(), 0.01);

        assertTrue(registry.networkService().undo());
        assertEquals(120, registry.networkService().findDevice(added.id()).orElseThrow().x(), 0.01);

        assertTrue(registry.networkService().redo());
        assertEquals(240, registry.networkService().findDevice(added.id()).orElseThrow().x(), 0.01);

        Connection conn = registry.networkService().addConnection(added.id(), "sw-1");
        assertTrue(registry.networkService().findConnection(conn.id()).isPresent());

        registry.networkService().removeDevice(added.id());
        assertTrue(registry.networkService().findDevice(added.id()).isEmpty());
        assertTrue(registry.networkService().findConnection(conn.id()).isEmpty());
    }

    @Test
    void routingServiceDistinguishesBfsAndDijkstraAndHandlesUnreachable() {
        NetworkTopology office = SampleTopologies.officeNetwork();
        RouteComparison cmp = registry.routingService().compareRoutes(office, "pc-1", "srv-1");

        assertTrue(cmp.bfsRoute().reachable());
        assertTrue(cmp.dijkstraRoute().reachable());
        // BFS takes 4 hops via MPLS backup (pc-1 -> sw-1 -> rtr-1 -> srv-1 = 3 hops), Dijkstra takes 4 hops via fiber
        assertTrue(cmp.bfsRoute().hopCount() <= cmp.dijkstraRoute().hopCount());
        assertTrue(cmp.dijkstraRoute().totalCost() < cmp.bfsRoute().totalCost());

        // Break all links into srv-1 to verify unreachable handling
        registry.networkService().loadTopology(office);
        registry.simulationService().failConnection("c-5");
        registry.simulationService().failConnection("c-10");
        RouteResult unreachable = registry.routingService().calculateRoute(
                registry.networkService().getTopology(), "pc-1", "srv-1", RoutingAlgorithm.DIJKSTRA);
        assertFalse(unreachable.reachable());
        assertTrue(unreachable.devicePath().isEmpty());
    }

    @Test
    void simulationServiceStepsDeliverPacketsAndReportsAnalyticsProvenance() {
        NetworkTopology star = SampleTopologies.starTopology();
        registry.networkService().loadTopology(star);

        AnalyticsReport baseline = registry.analyticsService().generateReport(
                registry.networkService().getTopology(), registry.simulationService().getSnapshot());
        assertEquals(DataProvenance.MOCK_DATA, baseline.provenance());

        SimulationConfig cfg = new SimulationConfig(
                "star-pc1", "star-srv", RoutingAlgorithm.DIJKSTRA,
                PacketProtocol.TCP, 512, 2, 16, 2.0, false
        );
        registry.simulationService().start(star, cfg);
        registry.simulationService().pause();

        for (int i = 0; i < 20; i++) {
            SimulationSnapshot snap = registry.simulationService().step();
            if (snap.state() == SimulationState.COMPLETED) {
                break;
            }
        }

        SimulationSnapshot finalSnap = registry.simulationService().getSnapshot();
        assertEquals(SimulationState.COMPLETED, finalSnap.state());
        assertEquals(2, finalSnap.deliveredCount());
        assertEquals(0, finalSnap.droppedCount());

        AnalyticsReport postSim = registry.analyticsService().generateReport(
                registry.networkService().getTopology(), finalSnap);
        assertEquals(DataProvenance.HYBRID, postSim.provenance());
        assertEquals(100.0, postSim.packetDeliveryRatePercent(), 0.01);
    }

    @Test
    void storageServiceRoundTripsSnapshotsAndJson() {
        NetworkTopology ring = SampleTopologies.ringTopology();
        SaveSlotInfo slot = registry.storageService().saveTopology(ring, "Ring Backup");
        assertNotNull(slot.id());

        List<SaveSlotInfo> list = registry.storageService().listSavedTopologies();
        assertTrue(list.stream().anyMatch(s -> s.id().equals(slot.id())));

        NetworkSnapshot loaded = registry.storageService().loadTopology(slot.id());
        assertEquals(ring.devices().size(), loaded.topology().devices().size());

        String json = registry.storageService().exportTopologyJson(ring);
        NetworkTopology reimported = registry.storageService().importTopologyJson(json);
        assertEquals(ring.devices().size(), reimported.devices().size());
        assertEquals(ring.connections().size(), reimported.connections().size());

        registry.storageService().deleteSavedTopology(slot.id());
        assertFalse(registry.storageService().listSavedTopologies().stream().anyMatch(s -> s.id().equals(slot.id())));
    }

    @Test
    void allMockServicesIdentifyAsMocks() {
        assertTrue(registry.networkService().isMockImplementation());
        assertTrue(registry.routingService().isMockImplementation());
        assertTrue(registry.simulationService().isMockImplementation());
        assertTrue(registry.analyticsService().isMockImplementation());
        assertTrue(registry.storageService().isMockImplementation());
        assertTrue(registry.templateService().isMockImplementation());
    }

    @Test
    void rejectsInvalidTopologyMutationsAndEmptySimulation() {
        assertThrows(ValidationException.class, () -> registry.networkService().addConnection("pc-1", "pc-1"));
        assertThrows(TopologyException.class, () -> registry.networkService().addConnection("pc-1", "sw-1"));
        assertThrows(TopologyException.class, () -> registry.networkService().addConnection("pc-1", "does-not-exist"));

        registry.networkService().clearTopology();
        SimulationConfig cfg = new SimulationConfig("a", "b", RoutingAlgorithm.BFS, PacketProtocol.ICMP, 128, 1, 16, 1.0, false);
        assertThrows(ValidationException.class, () -> registry.simulationService().start(registry.networkService().getTopology(), cfg));
    }

    @Test
    void simulationStepLifecycleLinkFailureAndOfflineDeviceHandling() {
        assertThrows(SimulationException.class, () -> registry.simulationService().step());

        NetworkTopology star = SampleTopologies.starTopology();
        registry.networkService().loadTopology(star);
        SimulationConfig cfg = new SimulationConfig(
                "star-pc1", "star-srv", RoutingAlgorithm.BFS,
                PacketProtocol.ICMP, 128, 1, 16, 1.0, false
        );
        registry.simulationService().start(star, cfg);
        registry.simulationService().pause();

        SimulationSnapshot afterOneStep = registry.simulationService().step();
        assertEquals(1L, afterOneStep.currentTick());
        assertTrue(afterOneStep.recentEvents().stream().anyMatch(e -> e.type() == SimulationEventType.SIMULATION_STEPPED));
        assertTrue(afterOneStep.recentEvents().stream().anyMatch(e -> e.type() == SimulationEventType.PACKET_TRANSMITTED));

        // Fail the hub link mid-transit so the packet drops cleanly
        registry.simulationService().failConnection("star-c1");
        SimulationSnapshot finalSnap = afterOneStep;
        for (int i = 0; i < 12 && finalSnap.state() != SimulationState.COMPLETED; i++) {
            finalSnap = registry.simulationService().step();
        }
        assertEquals(SimulationState.COMPLETED, finalSnap.state());
        assertEquals(1, finalSnap.droppedCount());

        // Restore link, mark central switch OFFLINE, and verify routing sees unreachable
        registry.simulationService().restoreConnection("star-c1");
        Device hub = registry.networkService().findDevice("star-hub").orElseThrow();
        registry.networkService().updateDevice(hub.withStatus(DeviceStatus.OFFLINE));
        RouteResult blocked = registry.routingService().calculateRoute(
                registry.networkService().getTopology(), "star-pc1", "star-srv", RoutingAlgorithm.BFS);
        assertFalse(blocked.reachable());

        registry.simulationService().reset();
        assertEquals(SimulationState.IDLE, registry.simulationService().getSnapshot().state());
        assertEquals(0L, registry.simulationService().getSnapshot().currentTick());
    }

    @Test
    void storageRejectsMalformedJsonAndGeneratesUniqueSaveIds() {
        NetworkTopology bus = SampleTopologies.busTopology();
        SaveSlotInfo s1 = registry.storageService().saveTopology(bus, "Bus A");
        SaveSlotInfo s2 = registry.storageService().saveTopology(bus, "Bus B");
        assertNotEquals(s1.id(), s2.id());

        assertThrows(ValidationException.class, () -> registry.storageService().saveTopology(bus, "   "));
        assertThrows(TopologyException.class, () -> registry.storageService().loadTopology("missing-slot"));
        assertThrows(ValidationException.class, () -> registry.storageService().importTopologyJson("{malformed"));
        assertThrows(ValidationException.class, () -> registry.storageService().importTopologyJson("{\"id\":\"x\"}"));
        assertThrows(ValidationException.class, () -> registry.storageService().importTopologyJson(
                "{\"id\":\"x\",\"name\":\"Bad\",\"devices\":[{\"id\":\"d1\",\"name\":\"N\",\"type\":\"UNKNOWN\"}],\"connections\":[]}"));
    }
}
