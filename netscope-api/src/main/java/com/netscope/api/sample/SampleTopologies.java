package com.netscope.api.sample;

import com.netscope.api.model.Connection;
import com.netscope.api.model.ConnectionStatus;
import com.netscope.api.model.Device;
import com.netscope.api.model.DeviceStatus;
import com.netscope.api.model.DeviceType;
import com.netscope.api.model.NetworkTopology;
import com.netscope.api.model.RoutingAlgorithm;
import com.netscope.api.model.TopologyCategory;
import com.netscope.api.model.TopologyTemplate;

import java.time.Instant;
import java.util.List;

/**
 * Deterministic reference topologies for unit testing, demos, and the Topology Library.
 */
public final class SampleTopologies {

    private static final Instant BASE_TIME = Instant.parse("2026-01-15T10:00:00Z");

    private SampleTopologies() {
    }

    public static List<TopologyTemplate> allTemplates() {
        return List.of(
                new TopologyTemplate(
                        "tpl-office",
                        "Enterprise Office Network",
                        TopologyCategory.ENTERPRISE,
                        "Multi-tier corporate LAN with core routers, dual-homed distribution switches, workstations, and application servers. Demonstrates distinct BFS vs Dijkstra path choices.",
                        9,
                        11,
                        RoutingAlgorithm.DIJKSTRA,
                        officeNetwork()
                ),
                new TopologyTemplate(
                        "tpl-star",
                        "Star Topology",
                        TopologyCategory.CLASSIC,
                        "Central core switch aggregating four workstations and an application server with predictable single-hub latency.",
                        6,
                        5,
                        RoutingAlgorithm.BFS,
                        starTopology()
                ),
                new TopologyTemplate(
                        "tpl-ring",
                        "Ring Topology",
                        TopologyCategory.CLASSIC,
                        "Closed 6-router resilient ring with asymmetric link costs to test loop avoidance and failover rerouting.",
                        6,
                        6,
                        RoutingAlgorithm.DIJKSTRA,
                        ringTopology()
                ),
                new TopologyTemplate(
                        "tpl-mesh",
                        "Full-Mesh Core",
                        TopologyCategory.BENCHMARK,
                        "High-redundancy 5-node core mesh offering multiple disjoint paths and differentiated latency weights.",
                        5,
                        10,
                        RoutingAlgorithm.DIJKSTRA,
                        meshTopology()
                ),
                new TopologyTemplate(
                        "tpl-bus",
                        "Linear Bus Backbone",
                        TopologyCategory.CLASSIC,
                        "Sequential backbone switches connecting segmented workstations and a central file server.",
                        6,
                        5,
                        RoutingAlgorithm.BFS,
                        busTopology()
                )
        );
    }

    public static NetworkTopology officeNetwork() {
        List<Device> devices = List.of(
                dev("pc-1", "Eng-PC-01", DeviceType.COMPUTER, "10.10.1.11", 110, 140),
                dev("pc-2", "Design-PC-02", DeviceType.COMPUTER, "10.10.1.12", 110, 390),
                dev("sw-1", "Access-SW-West", DeviceType.SWITCH, "10.10.1.2", 290, 265),
                dev("rtr-1", "Edge-RTR-A", DeviceType.ROUTER, "10.10.0.1", 470, 145),
                dev("rtr-2", "Core-RTR-B", DeviceType.ROUTER, "10.10.0.2", 470, 385),
                dev("rtr-3", "Transit-RTR-C", DeviceType.ROUTER, "10.10.0.3", 660, 145),
                dev("sw-2", "Dist-SW-East", DeviceType.SWITCH, "10.10.2.2", 660, 385),
                dev("srv-1", "App-Server-01", DeviceType.SERVER, "10.10.2.10", 860, 165),
                dev("srv-2", "DB-Server-02", DeviceType.SERVER, "10.10.2.20", 860, 365)
        );

        List<Connection> connections = List.of(
                link("c-1", "pc-1", "sw-1", "1G Access", 1000, 1.5, 0.0, 2.0),
                link("c-2", "pc-2", "sw-1", "1G Access", 1000, 1.5, 0.0, 2.0),
                link("c-3", "sw-1", "rtr-1", "10G Uplink", 10000, 2.0, 0.0, 3.0),
                link("c-4", "sw-1", "rtr-2", "1G Backup", 1000, 4.0, 0.01, 4.0),
                // Direct high-cost backup WAN link (fewer hops for BFS, higher cost for Dijkstra)
                link("c-5", "rtr-1", "srv-1", "MPLS Backup", 100, 28.0, 0.03, 35.0),
                // Low-cost fiber core path
                link("c-6", "rtr-1", "rtr-3", "10G Fiber", 10000, 2.5, 0.0, 3.0),
                link("c-7", "rtr-1", "rtr-2", "10G Cross", 10000, 1.8, 0.0, 2.5),
                link("c-8", "rtr-2", "sw-2", "10G Trunk", 10000, 2.0, 0.0, 3.0),
                link("c-9", "rtr-3", "sw-2", "10G Fiber", 10000, 2.2, 0.0, 3.0),
                link("c-10", "rtr-3", "srv-1", "10G DC Link", 10000, 1.5, 0.0, 2.5),
                link("c-11", "sw-2", "srv-2", "10G Storage", 10000, 1.2, 0.0, 2.0)
        );

        return new NetworkTopology(
                "topo-office-default",
                "Enterprise Office Network",
                "Reference multi-tier office topology with core fiber and backup MPLS links.",
                devices,
                connections,
                BASE_TIME
        );
    }

    public static NetworkTopology starTopology() {
        List<Device> devices = List.of(
                dev("star-hub", "Central-SW-01", DeviceType.SWITCH, "192.168.10.1", 460, 260),
                dev("star-srv", "Files-SRV-01", DeviceType.SERVER, "192.168.10.10", 460, 80),
                dev("star-pc1", "Workstation-01", DeviceType.COMPUTER, "192.168.10.21", 210, 170),
                dev("star-pc2", "Workstation-02", DeviceType.COMPUTER, "192.168.10.22", 710, 170),
                dev("star-pc3", "Workstation-03", DeviceType.COMPUTER, "192.168.10.23", 240, 410),
                dev("star-pc4", "Workstation-04", DeviceType.COMPUTER, "192.168.10.24", 680, 410)
        );
        List<Connection> connections = List.of(
                link("star-c1", "star-hub", "star-srv", "10G Core", 10000, 1.2, 0.0, 2.0),
                link("star-c2", "star-hub", "star-pc1", "1G LAN", 1000, 2.0, 0.0, 3.0),
                link("star-c3", "star-hub", "star-pc2", "1G LAN", 1000, 2.0, 0.0, 3.0),
                link("star-c4", "star-hub", "star-pc3", "1G LAN", 1000, 2.5, 0.0, 3.0),
                link("star-c5", "star-hub", "star-pc4", "1G LAN", 1000, 2.5, 0.0, 3.0)
        );
        return new NetworkTopology(
                "topo-star",
                "Star Topology",
                "Central switch hub connecting four workstations and a file server.",
                devices,
                connections,
                BASE_TIME
        );
    }

    public static NetworkTopology ringTopology() {
        List<Device> devices = List.of(
                dev("ring-r1", "Ring-RTR-01", DeviceType.ROUTER, "172.16.0.1", 460, 85),
                dev("ring-r2", "Ring-RTR-02", DeviceType.ROUTER, "172.16.0.2", 690, 175),
                dev("ring-r3", "Ring-RTR-03", DeviceType.ROUTER, "172.16.0.3", 690, 360),
                dev("ring-r4", "Ring-RTR-04", DeviceType.ROUTER, "172.16.0.4", 460, 450),
                dev("ring-r5", "Ring-RTR-05", DeviceType.ROUTER, "172.16.0.5", 230, 360),
                dev("ring-r6", "Ring-RTR-06", DeviceType.ROUTER, "172.16.0.6", 230, 175)
        );
        List<Connection> connections = List.of(
                link("ring-c1", "ring-r1", "ring-r2", "Fiber N-E", 10000, 2.0, 0.0, 3.0),
                link("ring-c2", "ring-r2", "ring-r3", "Fiber E", 10000, 2.0, 0.0, 3.0),
                link("ring-c3", "ring-r3", "ring-r4", "Fiber S-E", 10000, 2.0, 0.0, 3.0),
                link("ring-c4", "ring-r4", "ring-r5", "Copper S-W", 1000, 12.0, 0.02, 15.0),
                link("ring-c5", "ring-r5", "ring-r6", "Copper W", 1000, 11.0, 0.02, 14.0),
                link("ring-c6", "ring-r6", "ring-r1", "Fiber N-W", 10000, 2.5, 0.0, 4.0)
        );
        return new NetworkTopology(
                "topo-ring",
                "Ring Topology",
                "Six-node optical/copper ring with asymmetric weights.",
                devices,
                connections,
                BASE_TIME
        );
    }

    public static NetworkTopology meshTopology() {
        List<Device> devices = List.of(
                dev("mesh-1", "Core-North", DeviceType.ROUTER, "10.20.0.1", 460, 90),
                dev("mesh-2", "Core-East", DeviceType.ROUTER, "10.20.0.2", 720, 220),
                dev("mesh-3", "Core-SE", DeviceType.SERVER, "10.20.0.3", 620, 430),
                dev("mesh-4", "Core-SW", DeviceType.COMPUTER, "10.20.0.4", 300, 430),
                dev("mesh-5", "Core-West", DeviceType.ROUTER, "10.20.0.5", 200, 220)
        );
        List<Connection> connections = List.of(
                link("mesh-c1", "mesh-1", "mesh-2", "10G", 10000, 3.0, 0.0, 4.0),
                link("mesh-c2", "mesh-1", "mesh-3", "1G Slow", 1000, 18.0, 0.01, 22.0),
                link("mesh-c3", "mesh-1", "mesh-4", "1G", 1000, 9.0, 0.0, 12.0),
                link("mesh-c4", "mesh-1", "mesh-5", "10G", 10000, 2.5, 0.0, 3.0),
                link("mesh-c5", "mesh-2", "mesh-3", "10G", 10000, 2.5, 0.0, 3.0),
                link("mesh-c6", "mesh-2", "mesh-4", "1G", 1000, 10.0, 0.0, 14.0),
                link("mesh-c7", "mesh-2", "mesh-5", "10G", 10000, 4.0, 0.0, 6.0),
                link("mesh-c8", "mesh-3", "mesh-4", "10G", 10000, 2.0, 0.0, 3.0),
                link("mesh-c9", "mesh-3", "mesh-5", "1G", 1000, 11.0, 0.01, 15.0),
                link("mesh-c10", "mesh-4", "mesh-5", "10G", 10000, 3.0, 0.0, 4.0)
        );
        return new NetworkTopology(
                "topo-mesh",
                "Full-Mesh Core",
                "Fully connected 5-node mesh network for failover and weighted path testing.",
                devices,
                connections,
                BASE_TIME
        );
    }

    public static NetworkTopology busTopology() {
        List<Device> devices = List.of(
                dev("bus-pc1", "Terminal-01", DeviceType.COMPUTER, "192.168.50.10", 120, 260),
                dev("bus-sw1", "Tap-SW-01", DeviceType.SWITCH, "192.168.50.1", 280, 260),
                dev("bus-sw2", "Tap-SW-02", DeviceType.SWITCH, "192.168.50.2", 450, 260),
                dev("bus-sw3", "Tap-SW-03", DeviceType.SWITCH, "192.168.50.3", 620, 260),
                dev("bus-pc2", "Terminal-02", DeviceType.COMPUTER, "192.168.50.11", 450, 115),
                dev("bus-srv", "Archive-SRV", DeviceType.SERVER, "192.168.50.99", 790, 260)
        );
        List<Connection> connections = List.of(
                link("bus-c1", "bus-pc1", "bus-sw1", "Drop-1", 1000, 2.0, 0.0, 2.5),
                link("bus-c2", "bus-sw1", "bus-sw2", "Trunk-A", 1000, 3.0, 0.0, 3.5),
                link("bus-c3", "bus-sw2", "bus-pc2", "Drop-2", 1000, 1.5, 0.0, 2.0),
                link("bus-c4", "bus-sw2", "bus-sw3", "Trunk-B", 1000, 3.0, 0.0, 3.5),
                link("bus-c5", "bus-sw3", "bus-srv", "Trunk-C", 1000, 2.5, 0.0, 3.0)
        );
        return new NetworkTopology(
                "topo-bus",
                "Linear Bus Backbone",
                "Linear segmented bus topology from endpoint terminals to archive server.",
                devices,
                connections,
                BASE_TIME
        );
    }

    private static Device dev(String id, String name, DeviceType type, String ip, double x, double y) {
        String macSuffix = String.format("%02X", Math.abs(id.hashCode()) % 250 + 1);
        return new Device(
                id,
                name,
                type,
                DeviceStatus.ONLINE,
                ip,
                "255.255.255.0",
                "02:4E:53:00:01:" + macSuffix,
                x,
                y,
                64,
                type.getDefaultProcessingDelayMs(),
                ""
        );
    }

    private static Connection link(String id, String src, String dst, String label, int bw, double latencyMs, double loss, double cost) {
        return new Connection(id, src, dst, label, bw, latencyMs, loss, cost, ConnectionStatus.ACTIVE);
    }
}
