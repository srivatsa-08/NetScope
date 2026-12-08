package com.netscope.routing;

import com.netscope.api.model.AnalyticsReport;
import com.netscope.api.model.Connection;
import com.netscope.api.model.ConnectionStatus;
import com.netscope.api.model.DataProvenance;
import com.netscope.api.model.Device;
import com.netscope.api.model.DeviceStatus;
import com.netscope.api.model.DeviceType;
import com.netscope.api.model.NetworkTopology;
import com.netscope.api.model.Packet;
import com.netscope.api.model.PacketProtocol;
import com.netscope.api.model.PacketStatus;
import com.netscope.api.model.RoutingAlgorithm;
import com.netscope.api.model.SimulationEvent;
import com.netscope.api.model.SimulationEventType;
import com.netscope.api.model.SimulationSnapshot;
import com.netscope.api.model.SimulationState;
import com.netscope.api.model.TimelineMetric;
import com.netscope.api.sample.SampleTopologies;
import com.netscope.api.service.AnalyticsService;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class NetScopeAnalyticsServiceTest {

    private final AnalyticsService analyticsService = new NetScopeAnalyticsService();

    @Test
    void identifiesAsProductionImplementation() {
        assertFalse(analyticsService.isMockImplementation());
    }

    @Test
    void handlesIdleAndNullSimulationSafelyWithMockProvenance() {
        NetworkTopology office = SampleTopologies.officeNetwork();
        List<Device> devices = office.devices().stream()
                .map(d -> d.id().equals("pc-2") ? d.withStatus(DeviceStatus.OFFLINE) : d)
                .toList();
        List<Connection> connections = office.connections().stream()
                .map(c -> c.id().equals("c-5") ? c.withStatus(ConnectionStatus.DOWN) : c)
                .toList();
        NetworkTopology modified = new NetworkTopology(
                office.id(), office.name(), office.description(), devices, connections, Instant.now());

        AnalyticsReport report = analyticsService.generateReport(
                modified, SimulationSnapshot.idle(RoutingAlgorithm.DIJKSTRA, false));

        assertEquals(DataProvenance.MOCK_DATA, report.provenance());
        assertEquals(9, report.totalDevices());
        assertEquals(8, report.onlineDevices());
        assertEquals(11, report.totalConnections());
        assertEquals(10, report.activeConnections());
        assertEquals(1, report.downConnections());
        assertEquals(0, report.totalPackets());
        assertEquals(0.0, report.packetDeliveryRatePercent(), 0.001);
        assertEquals(0.0, report.packetLossPercent(), 0.001);
        assertFalse(report.timeline().isEmpty());
        assertEquals(2, report.deviceTypeCounts().get(DeviceType.COMPUTER));
        assertEquals(3, report.deviceTypeCounts().get(DeviceType.ROUTER));
        assertEquals(2, report.deviceTypeCounts().get(DeviceType.SWITCH));
        assertEquals(2, report.deviceTypeCounts().get(DeviceType.SERVER));

        AnalyticsReport nullSafe = analyticsService.generateReport(null, null);
        assertEquals(DataProvenance.MOCK_DATA, nullSafe.provenance());
        assertEquals(0, nullSafe.totalDevices());
        assertEquals(DeviceType.values().length, nullSafe.deviceTypeCounts().size());
    }

    @Test
    void aggregatesLiveSimulationMetricsAndBucketsTimelineWithoutDoubleCounting() {
        NetworkTopology star = SampleTopologies.starTopology();
        List<Packet> packets = List.of(
                packet("p1", PacketStatus.DELIVERED, 2L, 6.0),
                packet("p2", PacketStatus.DELIVERED, 4L, 12.0),
                packet("p3", PacketStatus.DROPPED, 4L, 4.0),
                packet("p4", PacketStatus.DELIVERED, 10L, 18.0),
                packet("p5", PacketStatus.QUEUED, 12L, 0.0),
                packet("p6", PacketStatus.IN_TRANSIT, 16L, 2.5)
        );
        SimulationSnapshot snapshot = new SimulationSnapshot(
                SimulationState.RUNNING,
                16L,
                RoutingAlgorithm.DIJKSTRA,
                packets,
                List.of(),
                3,
                1,
                1,
                1,
                12.0,
                125.0,
                false
        );

        AnalyticsReport report = analyticsService.generateReport(star, snapshot);

        assertEquals(DataProvenance.LIVE_SIMULATION, report.provenance());
        assertEquals(6, report.totalPackets());
        assertEquals(3, report.deliveredPackets());
        assertEquals(1, report.droppedPackets());
        assertEquals(2, report.queuedPackets());
        assertEquals(75.0, report.packetDeliveryRatePercent(), 0.001);
        assertEquals(25.0, report.packetLossPercent(), 0.001);
        assertEquals(12.0, report.averageLatencyMs(), 0.001);
        assertEquals(18.0, report.peakLatencyMs(), 0.001);
        assertEquals(125.0, report.throughputMbps(), 0.001);

        int bucketedDelivered = report.timeline().stream().mapToInt(TimelineMetric::deliveredPackets).sum();
        int bucketedDropped = report.timeline().stream().mapToInt(TimelineMetric::droppedPackets).sum();
        assertEquals(3, bucketedDelivered);
        assertEquals(1, bucketedDropped);

        // Empty tick buckets should report 0.0 average latency rather than synthetic flat baseline
        assertTrue(report.timeline().stream()
                .filter(m -> m.deliveredPackets() == 0)
                .allMatch(m -> m.averageLatencyMs() == 0.0));
    }

    @Test
    void handlesLargeRunsBeyondBoundedRecentEventsAndDerivesFallbackCounters() {
        NetworkTopology mesh = SampleTopologies.meshTopology();
        List<Packet> packets = new ArrayList<>(200);
        for (int i = 0; i < 200; i++) {
            PacketStatus status = (i % 5 == 0) ? PacketStatus.DROPPED : PacketStatus.DELIVERED;
            double lat = status == PacketStatus.DELIVERED ? 10.0 : 4.0;
            packets.add(packet("pkt-" + i, status, (i % 40) + 1L, lat));
        }
        // Bounded 120 recentEvents (per ROUTING_TASK.md) + zeroed summary counters to test fallback derivation
        List<SimulationEvent> boundedEvents = new ArrayList<>(120);
        for (int i = 0; i < 120; i++) {
            boundedEvents.add(new SimulationEvent(
                    "evt-" + i, i + 1L, Instant.now(), SimulationEventType.PACKET_DELIVERED,
                    "pkt-" + i, "mesh-3", "mesh-c5", "Delivered"
            ));
        }

        SimulationSnapshot largeRun = new SimulationSnapshot(
                SimulationState.COMPLETED,
                40L,
                RoutingAlgorithm.DIJKSTRA,
                packets,
                boundedEvents,
                0,
                0,
                0,
                0,
                0.0,
                42.5,
                false
        );

        AnalyticsReport report = analyticsService.generateReport(mesh, largeRun);
        assertEquals(DataProvenance.LIVE_SIMULATION, report.provenance());
        assertEquals(200, report.totalPackets());
        assertEquals(160, report.deliveredPackets());
        assertEquals(40, report.droppedPackets());
        assertEquals(80.0, report.packetDeliveryRatePercent(), 0.001);
        assertEquals(20.0, report.packetLossPercent(), 0.001);
        assertEquals(10.0, report.averageLatencyMs(), 0.001);
        assertEquals(10.0, report.peakLatencyMs(), 0.001);
        assertEquals(200, report.timeline().stream().mapToInt(m -> m.deliveredPackets() + m.droppedPackets()).sum());
    }

    @Test
    void marksHybridProvenanceAndGuardsZeroResolvedPackets() {
        NetworkTopology ring = SampleTopologies.ringTopology();
        List<Packet> packets = List.of(
                packet("p1", PacketStatus.QUEUED, 1L, 0.0),
                packet("p2", PacketStatus.IN_TRANSIT, 2L, 1.5)
        );
        SimulationSnapshot hybridPending = new SimulationSnapshot(
                SimulationState.RUNNING,
                2L,
                RoutingAlgorithm.BFS,
                packets,
                List.of(),
                0,
                0,
                1,
                1,
                0.0,
                0.0,
                true
        );

        AnalyticsReport report = analyticsService.generateReport(ring, hybridPending);

        assertEquals(DataProvenance.HYBRID, report.provenance());
        assertEquals(2, report.totalPackets());
        assertEquals(2, report.queuedPackets());
        assertEquals(0.0, report.packetDeliveryRatePercent(), 0.001);
        assertEquals(0.0, report.packetLossPercent(), 0.001);
        assertFalse(Double.isNaN(report.packetDeliveryRatePercent()));
        assertFalse(Double.isNaN(report.packetLossPercent()));
    }

    private static Packet packet(String id, PacketStatus status, long updatedTick, double latencyMs) {
        return new Packet(
                id,
                "star-pc1",
                "star-srv",
                PacketProtocol.TCP,
                512,
                16,
                1,
                status,
                List.of("star-pc1", "star-hub", "star-srv"),
                1,
                0.5,
                0L,
                updatedTick,
                latencyMs,
                status == PacketStatus.DROPPED ? "Link down" : ""
        );
    }
}
