package com.netscope.app;

import com.netscope.api.exception.SimulationException;
import com.netscope.api.exception.TopologyException;
import com.netscope.api.exception.ValidationException;
import com.netscope.api.model.AnalyticsReport;
import com.netscope.api.model.Connection;
import com.netscope.api.model.ConnectionStatus;
import com.netscope.api.model.DataProvenance;
import com.netscope.api.model.Device;
import com.netscope.api.model.DeviceStatus;
import com.netscope.api.model.DeviceType;
import com.netscope.api.model.NetworkSnapshot;
import com.netscope.api.model.NetworkTopology;
import com.netscope.api.model.PacketProtocol;
import com.netscope.api.model.PacketStatus;
import com.netscope.api.model.RouteComparison;
import com.netscope.api.model.RouteResult;
import com.netscope.api.model.RoutingAlgorithm;
import com.netscope.api.model.SaveSlotInfo;
import com.netscope.api.model.SimulationConfig;
import com.netscope.api.model.SimulationSnapshot;
import com.netscope.api.model.SimulationState;
import com.netscope.api.model.TopologyTemplate;
import com.netscope.storage.snapshot.FileStorageService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * End-to-end integration tests verifying all six production modules wired through {@link ServiceRegistry}.
 */
class ProductionIntegrationTest {

    @TempDir
    Path tempStorageDir;

    private ServiceRegistry registry;

    @BeforeEach
    void setUp() {
        registry = ServiceRegistry.createProduction(tempStorageDir);
    }

    @AfterEach
    void tearDown() {
        registry.close();
    }

    @Test
    void productionRegistryWiresNonMockServicesAcrossAllSixContracts() {
        assertFalse(registry.networkService().isMockImplementation());
        assertFalse(registry.routingService().isMockImplementation());
        assertFalse(registry.simulationService().isMockImplementation());
        assertFalse(registry.analyticsService().isMockImplementation());
        assertFalse(registry.storageService().isMockImplementation());
        assertFalse(registry.templateService().isMockImplementation());
        assertEquals(5, registry.templateService().getTemplates().size());
    }

    @Test
    void customDevicesConnectionsPacketDeliveryAndAnalyticsWorkEndToEnd() {
        registry.networkService().clearTopology();

        Device pc = registry.networkService().addDevice(DeviceType.COMPUTER, null, 80, 120);
        Device r1 = registry.networkService().addDevice(DeviceType.ROUTER, null, 240, 120);
        Device srv = registry.networkService().addDevice(DeviceType.SERVER, "App-Server", 400, 120);

        Connection c1 = registry.networkService().addConnection(pc.id(), r1.id());
        Connection c2 = registry.networkService().addConnection(r1.id(), srv.id());

        assertThrows(TopologyException.class, () -> registry.networkService().addConnection(pc.id(), r1.id()));
        assertThrows(ValidationException.class, () -> registry.networkService().addConnection(pc.id(), pc.id()));

        SimulationConfig config = new SimulationConfig(
                pc.id(), srv.id(), RoutingAlgorithm.DIJKSTRA, PacketProtocol.TCP,
                1024, 3, 16, 2.0, false
        );

        registry.simulationService().start(registry.networkService().getTopology(), config);
        registry.simulationService().pause();

        SimulationSnapshot snap = stepUntilDone(40);
        assertEquals(SimulationState.COMPLETED, snap.state());
        assertEquals(3, snap.deliveredCount());
        assertEquals(0, snap.droppedCount());
        assertFalse(snap.mockData());
        assertEquals(List.of(pc.id(), r1.id(), srv.id()), snap.packets().get(0).routePath());

        AnalyticsReport report = registry.analyticsService().generateReport(
                registry.networkService().getTopology(), snap);
        assertEquals(DataProvenance.LIVE_SIMULATION, report.provenance());
        assertEquals(3, report.totalDevices());
        assertEquals(2, report.totalConnections());
        assertEquals(2, report.activeConnections());
        assertEquals(3, report.deliveredPackets());
        assertEquals(0, report.droppedPackets());
        assertEquals(100.0, report.packetDeliveryRatePercent(), 0.01);
        assertTrue(report.averageLatencyMs() > 0.0);
        assertNotNull(c1.id());
        assertNotNull(c2.id());
    }

    @Test
    void bfsAndDijkstraSelectDistinctRoutesAndDriveSimulationPaths() {
        registry.networkService().clearTopology();
        Device src = registry.networkService().addDevice(DeviceType.COMPUTER, "Client", 50, 100);
        Device hopA = registry.networkService().addDevice(DeviceType.ROUTER, "Fast-A", 180, 40);
        Device hopB = registry.networkService().addDevice(DeviceType.ROUTER, "Fast-B", 310, 40);
        Device slowHop = registry.networkService().addDevice(DeviceType.ROUTER, "Slow-Direct", 240, 200);
        Device dst = registry.networkService().addDevice(DeviceType.SERVER, "Target", 450, 100);

        // 3 hops, very low cost (3.0)
        registry.networkService().addConnection(new Connection("f1", src.id(), hopA.id(), "F1", 10000, 1.0, 0.0, 1.0, ConnectionStatus.ACTIVE));
        registry.networkService().addConnection(new Connection("f2", hopA.id(), hopB.id(), "F2", 10000, 1.0, 0.0, 1.0, ConnectionStatus.ACTIVE));
        registry.networkService().addConnection(new Connection("f3", hopB.id(), dst.id(), "F3", 10000, 1.0, 0.0, 1.0, ConnectionStatus.ACTIVE));

        // 2 hops, high cost (50.0)
        registry.networkService().addConnection(new Connection("s1", src.id(), slowHop.id(), "S1", 100, 15.0, 0.0, 25.0, ConnectionStatus.ACTIVE));
        registry.networkService().addConnection(new Connection("s2", slowHop.id(), dst.id(), "S2", 100, 15.0, 0.0, 25.0, ConnectionStatus.ACTIVE));

        RouteComparison cmp = registry.routingService().compareRoutes(
                registry.networkService().getTopology(), src.id(), dst.id());
        assertTrue(cmp.bfsRoute().reachable());
        assertTrue(cmp.dijkstraRoute().reachable());
        assertEquals(2, cmp.bfsRoute().hopCount());
        assertEquals(3, cmp.dijkstraRoute().hopCount());
        assertEquals(List.of(src.id(), slowHop.id(), dst.id()), cmp.bfsRoute().devicePath());
        assertEquals(List.of(src.id(), hopA.id(), hopB.id(), dst.id()), cmp.dijkstraRoute().devicePath());

        // Simulation with BFS must follow the 2-hop path
        registry.simulationService().start(registry.networkService().getTopology(),
                new SimulationConfig(src.id(), dst.id(), RoutingAlgorithm.BFS, PacketProtocol.UDP, 512, 1, 16, 1.0, false));
        registry.simulationService().pause();
        SimulationSnapshot bfsSnap = stepUntilDone(40);
        assertEquals(1, bfsSnap.deliveredCount());
        assertEquals(cmp.bfsRoute().devicePath(), bfsSnap.packets().get(0).routePath());

        // Simulation with Dijkstra must follow the 3-hop low-cost path
        registry.simulationService().start(registry.networkService().getTopology(),
                new SimulationConfig(src.id(), dst.id(), RoutingAlgorithm.DIJKSTRA, PacketProtocol.UDP, 512, 1, 16, 1.0, false));
        registry.simulationService().pause();
        SimulationSnapshot dijSnap = stepUntilDone(40);
        assertEquals(1, dijSnap.deliveredCount());
        assertEquals(cmp.dijkstraRoute().devicePath(), dijSnap.packets().get(0).routePath());
    }

    @Test
    void intermediateLinkFailureReroutesToDestinationAndOfflineDestinationDropsPackets() {
        registry.networkService().clearTopology();
        Device src = registry.networkService().addDevice(DeviceType.COMPUTER, "PC-A", 50, 100);
        Device r1 = registry.networkService().addDevice(DeviceType.ROUTER, "R1", 200, 40);
        Device r2 = registry.networkService().addDevice(DeviceType.ROUTER, "R2", 200, 180);
        Device dst = registry.networkService().addDevice(DeviceType.SERVER, "SRV-B", 360, 100);

        Connection primary1 = registry.networkService().addConnection(
                new Connection("p1", src.id(), r1.id(), "Primary-1", 10000, 2.0, 0.0, 2.0, ConnectionStatus.ACTIVE));
        registry.networkService().addConnection(
                new Connection("p2", r1.id(), dst.id(), "Primary-2", 10000, 2.0, 0.0, 2.0, ConnectionStatus.ACTIVE));
        registry.networkService().addConnection(
                new Connection("b1", src.id(), r2.id(), "Backup-1", 1000, 5.0, 0.0, 10.0, ConnectionStatus.ACTIVE));
        registry.networkService().addConnection(
                new Connection("b2", r2.id(), dst.id(), "Backup-2", 1000, 5.0, 0.0, 10.0, ConnectionStatus.ACTIVE));

        registry.simulationService().start(registry.networkService().getTopology(),
                new SimulationConfig(src.id(), dst.id(), RoutingAlgorithm.DIJKSTRA, PacketProtocol.TCP, 512, 2, 16, 1.0, false));
        SimulationSnapshot firstStep = registry.simulationService().step();
        assertEquals(SimulationState.PAUSED, firstStep.state());
        assertEquals(PacketStatus.IN_TRANSIT, firstStep.packets().get(0).status());

        // Break primary link mid-flight; packets must synchronize with NetworkService and reroute via R2
        registry.simulationService().failConnection(primary1.id());
        assertEquals(ConnectionStatus.DOWN,
                registry.networkService().findConnection(primary1.id()).orElseThrow().status());

        SimulationSnapshot reroutedSnap = stepUntilDone(40);
        assertEquals(SimulationState.COMPLETED, reroutedSnap.state());
        assertEquals(2, reroutedSnap.deliveredCount());
        assertEquals(0, reroutedSnap.droppedCount());
        assertEquals(List.of(src.id(), r2.id(), dst.id()), reroutedSnap.packets().get(0).routePath());

        // Now mark destination OFFLINE and confirm routing + simulation drop gracefully
        Device offlineDst = dst.withStatus(DeviceStatus.OFFLINE);
        registry.networkService().updateDevice(offlineDst);
        RouteResult unreachable = registry.routingService().calculateRoute(
                registry.networkService().getTopology(), src.id(), dst.id(), RoutingAlgorithm.DIJKSTRA);
        assertFalse(unreachable.reachable());

        registry.simulationService().start(registry.networkService().getTopology(),
                new SimulationConfig(src.id(), dst.id(), RoutingAlgorithm.DIJKSTRA, PacketProtocol.ICMP, 256, 2, 16, 1.0, false));
        registry.simulationService().pause();
        SimulationSnapshot offlineSnap = stepUntilDone(20);
        assertEquals(SimulationState.COMPLETED, offlineSnap.state());
        assertEquals(0, offlineSnap.deliveredCount());
        assertEquals(2, offlineSnap.droppedCount());

        AnalyticsReport lossReport = registry.analyticsService().generateReport(
                registry.networkService().getTopology(), offlineSnap);
        assertEquals(100.0, lossReport.packetLossPercent(), 0.01);
        assertEquals(1, lossReport.downConnections());
    }

    @Test
    void simulationPauseResumeStepAndResetLifecycle() {
        NetworkTopology office = registry.templateService().findTemplateById("tpl-office")
                .orElseThrow().topology();
        registry.networkService().loadTopology(office);

        assertThrows(SimulationException.class, () -> registry.simulationService().step());

        registry.simulationService().start(registry.networkService().getTopology(),
                new SimulationConfig("pc-1", "srv-1", RoutingAlgorithm.DIJKSTRA, PacketProtocol.HTTP, 512, 2, 16, 1.0, false));
        assertEquals(SimulationState.RUNNING, registry.simulationService().getSnapshot().state());

        registry.simulationService().pause();
        assertEquals(SimulationState.PAUSED, registry.simulationService().getSnapshot().state());

        long tickBeforeStep = registry.simulationService().getSnapshot().currentTick();
        SimulationSnapshot stepped = registry.simulationService().step();
        assertEquals(tickBeforeStep + 1, stepped.currentTick());

        registry.simulationService().resume();
        assertEquals(SimulationState.RUNNING, registry.simulationService().getSnapshot().state());

        registry.simulationService().reset();
        SimulationSnapshot reset = registry.simulationService().getSnapshot();
        assertEquals(SimulationState.IDLE, reset.state());
        assertEquals(0L, reset.currentTick());
        assertTrue(reset.packets().isEmpty());
        assertThrows(SimulationException.class, () -> registry.simulationService().step());
    }

    @Test
    void snapshotsPersistAcrossRestartsJsonImportExportAndTemplatesWork() {
        TopologyTemplate ringTemplate = registry.templateService().findTemplateById("tpl-ring")
                .orElseThrow();
        registry.networkService().loadTopology(ringTemplate.topology());
        Device customNode = registry.networkService().addDevice(DeviceType.SERVER, "Edge-Node", 520, 260);
        registry.networkService().addConnection(customNode.id(), ringTemplate.topology().devices().get(0).id());

        NetworkTopology customized = registry.networkService().getTopology();
        SaveSlotInfo saved = registry.storageService().saveTopology(customized, "Integration Ring Backup");

        // Simulate full application restart with a fresh FileStorageService pointing at the same directory
        FileStorageService restartedStorage = new FileStorageService(tempStorageDir);
        List<SaveSlotInfo> slots = restartedStorage.listSavedTopologies();
        assertEquals(1, slots.size());
        assertEquals(saved.id(), slots.get(0).id());

        NetworkSnapshot loadedSnapshot = restartedStorage.loadTopology(saved.id());
        assertEquals("Integration Ring Backup", loadedSnapshot.topology().name());
        assertEquals(customized.devices().size(), loadedSnapshot.topology().devices().size());
        assertEquals(customized.connections().size(), loadedSnapshot.topology().connections().size());

        // JSON export/import round-trip and malformed JSON error handling
        String json = restartedStorage.exportTopologyJson(loadedSnapshot.topology());
        NetworkTopology imported = restartedStorage.importTopologyJson(json);
        assertEquals(customized.devices().size(), imported.devices().size());
        assertEquals(customized.connections().size(), imported.connections().size());
        assertThrows(ValidationException.class, () -> restartedStorage.importTopologyJson("{malformed"));

        restartedStorage.deleteSavedTopology(saved.id());
        assertTrue(restartedStorage.listSavedTopologies().isEmpty());
    }

    private SimulationSnapshot stepUntilDone(int maxSteps) {
        SimulationSnapshot snap = registry.simulationService().getSnapshot();
        for (int i = 0; i < maxSteps && snap.state() != SimulationState.COMPLETED; i++) {
            snap = registry.simulationService().step();
        }
        return snap;
    }
}
