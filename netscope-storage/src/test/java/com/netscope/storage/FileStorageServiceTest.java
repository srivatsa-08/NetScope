package com.netscope.storage;

import com.netscope.api.exception.TopologyException;
import com.netscope.api.exception.ValidationException;
import com.netscope.api.model.Connection;
import com.netscope.api.model.ConnectionStatus;
import com.netscope.api.model.Device;
import com.netscope.api.model.DeviceStatus;
import com.netscope.api.model.DeviceType;
import com.netscope.api.model.NetworkSnapshot;
import com.netscope.api.model.NetworkTopology;
import com.netscope.api.model.SaveSlotInfo;
import com.netscope.api.sample.SampleTopologies;
import com.netscope.storage.snapshot.FileStorageService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class FileStorageServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void saveLoadListAndDeleteRoundTrip() {
        FileStorageService storage = new FileStorageService(tempDir);
        assertFalse(storage.isMockImplementation());
        assertTrue(storage.listSavedTopologies().isEmpty());

        Device devA = new Device("r1", "Core \"Edge\"", DeviceType.ROUTER, DeviceStatus.ONLINE,
                "10.10.0.1", "255.255.255.0", "02:AA:BB:CC:DD:01",
                125.5, 240.25, 128, 1.5, "Line 1\nLine \"2\" [rack-A]");
        Device devB = new Device("s1", "App-Server", DeviceType.SERVER, DeviceStatus.CONGESTED,
                "10.10.0.10", "255.255.255.0", "02:AA:BB:CC:DD:02",
                450.0, 240.25, 256, 2.0, "Primary");
        Connection link = new Connection("c1", "r1", "s1", "10G Trunk", 10000, 2.25, 0.01, 3.5, ConnectionStatus.DEGRADED);
        NetworkTopology topology = new NetworkTopology("topo-1", "Lab Net", "Test desc", List.of(devA, devB), List.of(link), Instant.now());

        SaveSlotInfo slot1 = storage.saveTopology(topology, "Snapshot A");
        SaveSlotInfo slot2 = storage.saveTopology(SampleTopologies.starTopology(), "Snapshot B");

        assertNotEquals(slot1.id(), slot2.id());
        assertTrue(Files.exists(tempDir.resolve(slot1.id() + FileStorageService.SNAPSHOT_EXTENSION)));

        List<SaveSlotInfo> listed = storage.listSavedTopologies();
        assertEquals(2, listed.size());

        NetworkSnapshot loaded = storage.loadTopology(slot1.id());
        assertEquals("Snapshot A", loaded.topology().name());
        assertEquals(2, loaded.topology().devices().size());
        assertEquals(1, loaded.topology().connections().size());
        Device loadedA = loaded.topology().devices().get(0);
        assertEquals("Core \"Edge\"", loadedA.name());
        assertEquals("Line 1\nLine \"2\" [rack-A]", loadedA.notes());
        assertEquals(125.5, loadedA.x(), 0.001);
        assertEquals(ConnectionStatus.DEGRADED, loaded.topology().connections().get(0).status());

        storage.deleteSavedTopology(slot1.id());
        assertEquals(1, storage.listSavedTopologies().size());
        assertThrows(TopologyException.class, () -> storage.loadTopology(slot1.id()));
    }

    @Test
    void exportAndImportJsonPreservesFieldsAndAcceptsMockAliases() {
        FileStorageService storage = new FileStorageService(tempDir);
        NetworkTopology office = SampleTopologies.officeNetwork();

        String json = storage.exportTopologyJson(office);
        NetworkTopology imported = storage.importTopologyJson(json);
        assertEquals(office.devices().size(), imported.devices().size());
        assertEquals(office.connections().size(), imported.connections().size());
        assertEquals(office.name(), imported.name());

        String legacyMockJson = """
                {
                  "id": "topo-legacy",
                  "name": "Legacy Mock Export",
                  "description": "Alias check",
                  "devices": [
                    {"id":"d1","name":"PC-1","type":"COMPUTER","status":"ONLINE","ip":"192.168.2.10","subnet":"255.255.255.0","mac":"02:00:00:00:00:10","x":50,"y":60,"queue":32,"delay":1.5},
                    {"id":"d2","name":"RTR-1","type":"ROUTER","status":"ONLINE","ip":"192.168.2.1","subnet":"255.255.255.0","mac":"02:00:00:00:00:01","x":200,"y":60,"queue":64,"delay":1.0}
                  ],
                  "connections": [
                    {"id":"l1","source":"d1","target":"d2","label":"1G","bandwidth":1000,"latency":2.0,"loss":0.0,"cost":3.0,"status":"ACTIVE"}
                  ]
                }
                """;
        NetworkTopology fromLegacy = storage.importTopologyJson(legacyMockJson);
        assertEquals(2, fromLegacy.devices().size());
        assertEquals("192.168.2.10", fromLegacy.devices().get(0).ipAddress());
        assertEquals(1, fromLegacy.connections().size());
    }

    @Test
    void rejectsBlankNamesMissingSlotsAndPathTraversal() {
        FileStorageService storage = new FileStorageService(tempDir);
        NetworkTopology star = SampleTopologies.starTopology();

        assertThrows(ValidationException.class, () -> storage.saveTopology(null, "Valid"));
        assertThrows(ValidationException.class, () -> storage.saveTopology(star, "   "));
        assertThrows(TopologyException.class, () -> storage.loadTopology("missing-slot-id"));
        assertThrows(TopologyException.class, () -> storage.deleteSavedTopology("missing-slot-id"));
        assertThrows(ValidationException.class, () -> storage.loadTopology("../outside"));
        assertThrows(ValidationException.class, () -> storage.deleteSavedTopology("..\\outside"));
    }

    @Test
    void rejectsMalformedJsonAndSkipsCorruptSnapshotFilesWhenListing() throws IOException {
        FileStorageService storage = new FileStorageService(tempDir);
        SaveSlotInfo valid = storage.saveTopology(SampleTopologies.ringTopology(), "Valid Ring");

        Files.writeString(tempDir.resolve("corrupt" + FileStorageService.SNAPSHOT_EXTENSION), "{bad json", StandardCharsets.UTF_8);
        List<SaveSlotInfo> listed = storage.listSavedTopologies();
        assertEquals(1, listed.size());
        assertEquals(valid.id(), listed.get(0).id());

        assertThrows(ValidationException.class, () -> storage.importTopologyJson(""));
        assertThrows(ValidationException.class, () -> storage.importTopologyJson("{malformed"));
        assertThrows(ValidationException.class, () -> storage.importTopologyJson("{\"id\":\"x\",\"devices\":[]} trailing"));
        assertThrows(ValidationException.class, () -> storage.importTopologyJson("{\"id\":\"x\",\"name\":\"MissingConns\",\"devices\":[]}"));
        assertThrows(ValidationException.class, () -> storage.importTopologyJson(
                "{\"id\":\"x\",\"name\":\"BadEnum\",\"devices\":[{\"id\":\"d1\",\"name\":\"N\",\"type\":\"FIREWALL\"}],\"connections\":[]}"));
        assertThrows(ValidationException.class, () -> storage.importTopologyJson(
                "{\"id\":\"x\",\"name\":\"BadIp\",\"devices\":[{\"id\":\"d1\",\"name\":\"N\",\"type\":\"ROUTER\",\"ipAddress\":\"999.0.0.1\"}],\"connections\":[]}"));
        assertThrows(TopologyException.class, () -> storage.importTopologyJson(
                "{\"id\":\"x\",\"name\":\"DupLink\",\"devices\":["
                        + "{\"id\":\"d1\",\"name\":\"A\",\"type\":\"ROUTER\"},"
                        + "{\"id\":\"d2\",\"name\":\"B\",\"type\":\"ROUTER\"}"
                        + "],\"connections\":["
                        + "{\"id\":\"c1\",\"sourceDeviceId\":\"d1\",\"targetDeviceId\":\"d2\"},"
                        + "{\"id\":\"c2\",\"sourceDeviceId\":\"d2\",\"targetDeviceId\":\"d1\"}"
                        + "]}"));
    }
}
