package com.netscope.engine;

import com.netscope.api.model.Connection;
import com.netscope.api.model.ConnectionStatus;
import com.netscope.api.model.Device;
import com.netscope.api.model.DeviceType;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class EngineNetworkServiceTest {

    @Test
    void testAddRemoveUndoRedoAndListeners() {
        EngineNetworkService networkService = new EngineNetworkService();
        AtomicInteger notifications = new AtomicInteger(0);
        networkService.addTopologyListener(t -> notifications.incrementAndGet());

        Device pc1 = networkService.addDevice(DeviceType.COMPUTER, "PC-1", 10, 20);
        Device r1 = networkService.addDevice(DeviceType.ROUTER, "R1", 50, 20);
        Connection link = networkService.addConnection(pc1.id(), r1.id());

        assertEquals(2, networkService.getDevices().size());
        assertEquals(1, networkService.getConnections().size());
        assertEquals(3, notifications.get());

        networkService.setConnectionStatus(link.id(), ConnectionStatus.DOWN);
        assertEquals(ConnectionStatus.DOWN, networkService.findConnection(link.id()).orElseThrow().status());

        assertTrue(networkService.canUndo());
        assertTrue(networkService.undo());
        assertEquals(ConnectionStatus.ACTIVE, networkService.findConnection(link.id()).orElseThrow().status());

        assertTrue(networkService.canRedo());
        assertTrue(networkService.redo());
        assertEquals(ConnectionStatus.DOWN, networkService.findConnection(link.id()).orElseThrow().status());

        networkService.removeDevice(pc1.id());
        assertEquals(1, networkService.getDevices().size());
        assertEquals(0, networkService.getConnections().size());
    }
}
