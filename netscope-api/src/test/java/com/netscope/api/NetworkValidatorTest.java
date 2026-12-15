package com.netscope.api;

import com.netscope.api.exception.TopologyException;
import com.netscope.api.exception.ValidationException;
import com.netscope.api.model.Connection;
import com.netscope.api.model.ConnectionStatus;
import com.netscope.api.model.Device;
import com.netscope.api.model.DeviceStatus;
import com.netscope.api.model.DeviceType;
import com.netscope.api.model.NetworkTopology;
import com.netscope.api.model.PacketProtocol;
import com.netscope.api.model.RoutingAlgorithm;
import com.netscope.api.model.SimulationConfig;
import com.netscope.api.model.UserPreferences;
import com.netscope.api.sample.SampleTopologies;
import com.netscope.api.service.AnalyticsService;
import com.netscope.api.service.NetworkService;
import com.netscope.api.service.RoutingService;
import com.netscope.api.service.SimulationService;
import com.netscope.api.service.StorageService;
import com.netscope.api.service.TopologyTemplateService;
import com.netscope.api.validation.NetworkValidator;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class NetworkValidatorTest {

    @Test
    void validatesIpAddresses() {
        assertTrue(NetworkValidator.isValidIpv4("192.168.1.1"));
        assertTrue(NetworkValidator.isValidIpv4("10.0.0.254"));
        assertFalse(NetworkValidator.isValidIpv4("999.1.1.1"));
        assertFalse(NetworkValidator.isValidIpv4("not-an-ip"));
    }

    @Test
    void rejectsSelfAndDuplicateConnections() {
        NetworkTopology office = SampleTopologies.officeNetwork();
        assertThrows(ValidationException.class,
                () -> NetworkValidator.validateNewConnection(office, "pc-1", "pc-1"));
        assertThrows(TopologyException.class,
                () -> NetworkValidator.validateNewConnection(office, "pc-1", "sw-1"));
        assertThrows(TopologyException.class,
                () -> NetworkValidator.validateNewConnection(office, "sw-1", "pc-1"));
    }

    @Test
    void rejectsInvalidDeviceIpAndEmptySimulationTopology() {
        Device badIp = new Device("d1", "PC-1", DeviceType.COMPUTER, DeviceStatus.ONLINE,
                "300.1.1.1", "255.255.255.0", "02:00:00:00:00:01", 10, 10, 64, 1.0, "");
        assertThrows(ValidationException.class, () -> NetworkValidator.validateDevice(badIp));

        NetworkTopology empty = NetworkTopology.empty("e1", "Empty");
        SimulationConfig cfg = new SimulationConfig("a", "b", RoutingAlgorithm.BFS, PacketProtocol.ICMP, 128, 2, 16, 1.0, false);
        assertThrows(ValidationException.class, () -> NetworkValidator.validateSimulationConfig(empty, cfg));
    }

    @Test
    void allSampleTopologiesPassIntegrityValidation() {
        SampleTopologies.allTemplates().forEach(tpl -> {
            assertDoesNotThrow(() -> NetworkValidator.validateTopologyIntegrity(tpl.topology()));
            assertEquals(tpl.deviceCount(), tpl.topology().devices().size());
            assertEquals(tpl.connectionCount(), tpl.topology().connections().size());
        });
    }

    @Test
    void rejectsDuplicateDeviceIdsInTopology() {
        Device d1 = new Device("dup", "Node-A", DeviceType.ROUTER, DeviceStatus.ONLINE,
                "10.0.0.1", "255.255.255.0", "02:00:00:00:00:01", 0, 0, 64, 1.0, "");
        Device d2 = new Device("dup", "Node-B", DeviceType.ROUTER, DeviceStatus.ONLINE,
                "10.0.0.2", "255.255.255.0", "02:00:00:00:00:02", 50, 50, 64, 1.0, "");
        NetworkTopology invalid = new NetworkTopology("t1", "Bad", "", List.of(d1, d2), List.of(), Instant.now());
        assertThrows(TopologyException.class, () -> NetworkValidator.validateTopologyIntegrity(invalid));
    }

    @Test
    void rejectsNonFiniteNumbersInModels() {
        assertThrows(IllegalArgumentException.class, () -> new Device(
                "d1", "Node", DeviceType.ROUTER, DeviceStatus.ONLINE,
                "10.0.0.1", "255.255.255.0", "02:00:00:00:00:01",
                Double.NaN, 10.0, 64, 1.0, ""));
        assertThrows(IllegalArgumentException.class, () -> new Connection(
                "c1", "d1", "d2", "Link", 1000, Double.NaN, 0.0, 1.0, ConnectionStatus.ACTIVE));
        assertThrows(IllegalArgumentException.class, () -> new SimulationConfig(
                "d1", "d2", RoutingAlgorithm.BFS, PacketProtocol.ICMP,
                128, 2, 16, Double.NaN, false));
        assertThrows(IllegalArgumentException.class, () -> new UserPreferences(
                Double.POSITIVE_INFINITY, true, true, 28, "Cyan Pulse",
                RoutingAlgorithm.DIJKSTRA, 512, true, true, true));
    }

    @Test
    void rejectsMissingEndpointAndDuplicateUndirectedLinkInTopology() {
        Device d1 = new Device("d1", "A", DeviceType.COMPUTER, DeviceStatus.ONLINE,
                "10.0.0.1", "255.255.255.0", "02:00:00:00:00:01", 0, 0, 64, 1.0, "");
        Device d2 = new Device("d2", "B", DeviceType.SERVER, DeviceStatus.ONLINE,
                "10.0.0.2", "255.255.255.0", "02:00:00:00:00:02", 50, 50, 64, 1.0, "");

        Connection dangling = new Connection("c1", "d1", "missing", "", 1000, 1.0, 0.0, 1.0, ConnectionStatus.ACTIVE);
        NetworkTopology missingEndpoint = new NetworkTopology("t2", "Missing", "", List.of(d1, d2), List.of(dangling), Instant.now());
        assertThrows(TopologyException.class, () -> NetworkValidator.validateTopologyIntegrity(missingEndpoint));

        Connection c1 = new Connection("c1", "d1", "d2", "", 1000, 1.0, 0.0, 1.0, ConnectionStatus.ACTIVE);
        Connection c2 = new Connection("c2", "d2", "d1", "", 1000, 1.0, 0.0, 1.0, ConnectionStatus.ACTIVE);
        NetworkTopology dupLinks = new NetworkTopology("t3", "DupLink", "", List.of(d1, d2), List.of(c1, c2), Instant.now());
        assertThrows(TopologyException.class, () -> NetworkValidator.validateTopologyIntegrity(dupLinks));
    }

    @Test
    void allContractInterfacesDefaultIsMockImplementationToFalse() {
        NetworkService net = (NetworkService) java.lang.reflect.Proxy.newProxyInstance(
                NetworkService.class.getClassLoader(),
                new Class<?>[]{NetworkService.class},
                (p, m, a) -> m.isDefault() ? java.lang.reflect.InvocationHandler.invokeDefault(p, m, a) : null
        );
        RoutingService route = (RoutingService) java.lang.reflect.Proxy.newProxyInstance(
                RoutingService.class.getClassLoader(),
                new Class<?>[]{RoutingService.class},
                (p, m, a) -> m.isDefault() ? java.lang.reflect.InvocationHandler.invokeDefault(p, m, a) : null
        );
        SimulationService sim = (SimulationService) java.lang.reflect.Proxy.newProxyInstance(
                SimulationService.class.getClassLoader(),
                new Class<?>[]{SimulationService.class},
                (p, m, a) -> m.isDefault() ? java.lang.reflect.InvocationHandler.invokeDefault(p, m, a) : null
        );
        AnalyticsService analytics = (AnalyticsService) java.lang.reflect.Proxy.newProxyInstance(
                AnalyticsService.class.getClassLoader(),
                new Class<?>[]{AnalyticsService.class},
                (p, m, a) -> m.isDefault() ? java.lang.reflect.InvocationHandler.invokeDefault(p, m, a) : null
        );
        StorageService storage = (StorageService) java.lang.reflect.Proxy.newProxyInstance(
                StorageService.class.getClassLoader(),
                new Class<?>[]{StorageService.class},
                (p, m, a) -> m.isDefault() ? java.lang.reflect.InvocationHandler.invokeDefault(p, m, a) : null
        );
        TopologyTemplateService templates = (TopologyTemplateService) java.lang.reflect.Proxy.newProxyInstance(
                TopologyTemplateService.class.getClassLoader(),
                new Class<?>[]{TopologyTemplateService.class},
                (p, m, a) -> m.isDefault() ? java.lang.reflect.InvocationHandler.invokeDefault(p, m, a) : null
        );

        assertFalse(net.isMockImplementation());
        assertFalse(route.isMockImplementation());
        assertFalse(sim.isMockImplementation());
        assertFalse(analytics.isMockImplementation());
        assertFalse(storage.isMockImplementation());
        assertFalse(templates.isMockImplementation());
    }
}
