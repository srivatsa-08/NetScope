package com.netscope.engine;

import com.netscope.api.model.Connection;
import com.netscope.api.model.ConnectionStatus;
import com.netscope.api.model.Device;
import com.netscope.api.model.DeviceStatus;
import com.netscope.api.model.DeviceType;
import com.netscope.api.model.NetworkTopology;
import com.netscope.api.model.PacketProtocol;
import com.netscope.api.model.PacketStatus;
import com.netscope.api.model.RoutingAlgorithm;
import com.netscope.api.model.SimulationConfig;
import com.netscope.api.model.SimulationSnapshot;
import com.netscope.api.model.SimulationState;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class EngineSimulationServiceTest {

    private final EngineSimulationService engine = new EngineSimulationService();

    @AfterEach
    void tearDown() {
        engine.close();
    }

    private NetworkTopology createTwoPcRouterTopology() {
        Device pc1 = new Device("pc-1", "PC-1", DeviceType.COMPUTER, DeviceStatus.ONLINE,
                "192.168.1.10", "255.255.255.0", "02:00:00:00:00:01", 0, 0, 64, 1.0, "");
        Device r1 = new Device("rtr-1", "Router-1", DeviceType.ROUTER, DeviceStatus.ONLINE,
                "192.168.1.1", "255.255.255.0", "02:00:00:00:00:02", 100, 0, 64, 1.0, "");
        Device pc2 = new Device("pc-2", "PC-2", DeviceType.COMPUTER, DeviceStatus.ONLINE,
                "192.168.2.10", "255.255.255.0", "02:00:00:00:00:03", 200, 0, 64, 1.0, "");

        Connection c1 = new Connection("link-1", "pc-1", "rtr-1", "PC1-R1", 1000, 5.0, 0.0, 1.0, ConnectionStatus.ACTIVE);
        Connection c2 = new Connection("link-2", "rtr-1", "pc-2", "R1-PC2", 1000, 5.0, 0.0, 1.0, ConnectionStatus.ACTIVE);

        return new NetworkTopology("topo-1", "Test", "", List.of(pc1, r1, pc2), List.of(c1, c2), Instant.now());
    }

    @Test
    void testPacketDeliveryViaStepLoop() {
        NetworkTopology topology = createTwoPcRouterTopology();
        SimulationConfig config = new SimulationConfig(
                "pc-1", "pc-2", RoutingAlgorithm.DIJKSTRA, PacketProtocol.ICMP,
                512, 3, 16, 1.0, false
        );

        engine.start(topology, config);
        engine.pause();
        assertEquals(SimulationState.PAUSED, engine.getSnapshot().state());

        SimulationSnapshot snap = engine.getSnapshot();
        int safety = 0;
        while (snap.state() != SimulationState.COMPLETED && safety < 50) {
            snap = engine.step();
            safety++;
        }

        assertEquals(SimulationState.COMPLETED, snap.state());
        assertEquals(3, snap.deliveredCount());
        assertEquals(0, snap.droppedCount());
        assertTrue(snap.averageLatencyMs() > 0.0);
        assertFalse(snap.mockData());
    }

    @Test
    void testLinkFailureDropsPacketsWhenNoAlternatePath() {
        NetworkTopology topology = createTwoPcRouterTopology();
        SimulationConfig config = new SimulationConfig(
                "pc-1", "pc-2", RoutingAlgorithm.DIJKSTRA, PacketProtocol.TCP,
                1024, 2, 16, 1.0, false
        );

        engine.start(topology, config);
        engine.pause();
        engine.failConnection("link-1");

        SimulationSnapshot snap = engine.getSnapshot();
        int safety = 0;
        while (snap.state() != SimulationState.COMPLETED && safety < 20) {
            snap = engine.step();
            safety++;
        }

        assertEquals(SimulationState.COMPLETED, snap.state());
        assertEquals(0, snap.deliveredCount());
        assertEquals(2, snap.droppedCount());
        assertTrue(snap.packets().stream().allMatch(p -> p.status() == PacketStatus.DROPPED));
    }

    @Test
    void testPauseResumeAndResetControls() {
        NetworkTopology topology = createTwoPcRouterTopology();
        SimulationConfig config = new SimulationConfig(
                "pc-1", "pc-2", RoutingAlgorithm.DIJKSTRA, PacketProtocol.UDP,
                256, 2, 16, 1.0, false
        );

        engine.start(topology, config);
        assertEquals(SimulationState.RUNNING, engine.getSnapshot().state());

        engine.pause();
        assertEquals(SimulationState.PAUSED, engine.getSnapshot().state());

        engine.resume();
        assertEquals(SimulationState.RUNNING, engine.getSnapshot().state());

        engine.reset();
        SimulationSnapshot resetSnap = engine.getSnapshot();
        assertEquals(SimulationState.IDLE, resetSnap.state());
        assertEquals(0L, resetSnap.currentTick());
        assertTrue(resetSnap.packets().isEmpty());
    }
}
