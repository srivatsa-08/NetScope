package com.netscope.app.mock;

import com.netscope.api.model.AnalyticsReport;
import com.netscope.api.model.Connection;
import com.netscope.api.model.ConnectionStatus;
import com.netscope.api.model.DataProvenance;
import com.netscope.api.model.Device;
import com.netscope.api.model.DeviceStatus;
import com.netscope.api.model.DeviceType;
import com.netscope.api.model.NetworkTopology;
import com.netscope.api.model.Packet;
import com.netscope.api.model.PacketStatus;
import com.netscope.api.model.SimulationSnapshot;
import com.netscope.api.model.TimelineMetric;
import com.netscope.api.service.AnalyticsService;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * AnalyticsService combining live topology counts with actual simulation packet results when present,
 * or clearly flagged mock baseline telemetry when no simulation has been executed yet.
 */
public class MockAnalyticsService implements AnalyticsService {

    @Override
    public AnalyticsReport generateReport(NetworkTopology topology, SimulationSnapshot snapshot) {
        List<Device> devices = topology != null ? topology.devices() : List.of();
        List<Connection> connections = topology != null ? topology.connections() : List.of();

        int totalDevices = devices.size();
        int onlineDevices = (int) devices.stream().filter(d -> d.status() == DeviceStatus.ONLINE).count();
        int totalConnections = connections.size();
        int activeConnections = (int) connections.stream().filter(c -> c.status() != ConnectionStatus.DOWN).count();
        int downConnections = totalConnections - activeConnections;

        Map<DeviceType, Integer> typeCounts = new EnumMap<>(DeviceType.class);
        for (DeviceType t : DeviceType.values()) {
            typeCounts.put(t, 0);
        }
        for (Device d : devices) {
            typeCounts.merge(d.type(), 1, Integer::sum);
        }

        boolean hasSimulationTraffic = snapshot != null && !snapshot.packets().isEmpty();
        if (!hasSimulationTraffic) {
            List<TimelineMetric> mockTimeline = buildBaselineMockTimeline(activeConnections);
            return new AnalyticsReport(
                    totalDevices,
                    onlineDevices,
                    totalConnections,
                    activeConnections,
                    downConnections,
                    0,
                    0,
                    0,
                    0,
                    0.0,
                    0.0,
                    estimateBaselineLatency(connections),
                    estimateBaselineLatency(connections) * 1.45,
                    0.0,
                    mockTimeline,
                    typeCounts,
                    DataProvenance.MOCK_DATA,
                    "Topology counts are live; traffic chart shows mock baseline until a packet simulation is run."
            );
        }

        List<Packet> packets = snapshot.packets();
        int totalPackets = packets.size();
        int delivered = snapshot.deliveredCount();
        int dropped = snapshot.droppedCount();
        int queued = snapshot.queuedCount() + snapshot.inTransitCount();
        int resolved = delivered + dropped;
        double deliveryRate = resolved > 0 ? (delivered * 100.0) / resolved : 0.0;
        double lossRate = resolved > 0 ? (dropped * 100.0) / resolved : 0.0;
        double peakLatency = packets.stream()
                .filter(p -> p.status() == PacketStatus.DELIVERED)
                .mapToDouble(Packet::accumulatedLatencyMs)
                .max()
                .orElse(0.0);

        List<TimelineMetric> simTimeline = buildSimulationTimeline(snapshot, activeConnections);
        DataProvenance provenance = snapshot.mockData() ? DataProvenance.HYBRID : DataProvenance.LIVE_SIMULATION;
        String desc = snapshot.mockData()
                ? "Derived from active topology and MockSimulationService run (" + totalPackets + " packets)."
                : "Derived from live netscope-engine simulation telemetry (" + totalPackets + " packets).";

        return new AnalyticsReport(
                totalDevices,
                onlineDevices,
                totalConnections,
                activeConnections,
                downConnections,
                totalPackets,
                delivered,
                dropped,
                queued,
                deliveryRate,
                lossRate,
                snapshot.averageLatencyMs(),
                peakLatency,
                snapshot.throughputMbps(),
                simTimeline,
                typeCounts,
                provenance,
                desc
        );
    }

    @Override
    public boolean isMockImplementation() {
        return true;
    }

    private double estimateBaselineLatency(List<Connection> connections) {
        return connections.stream()
                .filter(c -> c.status() != ConnectionStatus.DOWN)
                .mapToDouble(Connection::latencyMs)
                .average()
                .orElse(0.0);
    }

    private List<TimelineMetric> buildBaselineMockTimeline(int activeConnections) {
        List<TimelineMetric> list = new ArrayList<>();
        double[] latencies = {4.2, 5.1, 4.8, 6.4, 5.9, 4.5, 5.2, 4.9};
        int[] delivered = {12, 16, 14, 19, 17, 15, 18, 16};
        int[] dropped = {0, 1, 0, 2, 1, 0, 1, 0};
        for (int i = 0; i < latencies.length; i++) {
            list.add(new TimelineMetric(
                    (i + 1) * 5L,
                    "T-" + ((i + 1) * 5),
                    delivered[i],
                    dropped[i],
                    latencies[i],
                    activeConnections,
                    22.0 + (i % 4) * 8.0
            ));
        }
        return list;
    }

    private List<TimelineMetric> buildSimulationTimeline(SimulationSnapshot snapshot, int activeConnections) {
        long maxTick = Math.max(8L, snapshot.currentTick());
        int buckets = 8;
        long step = Math.max(1L, maxTick / buckets);
        List<TimelineMetric> timeline = new ArrayList<>();

        for (int b = 1; b <= buckets; b++) {
            long endTick = b * step;
            long startTick = (b - 1) * step;
            int del = 0;
            int drp = 0;
            double latSum = 0.0;
            for (Packet p : snapshot.packets()) {
                if (p.updatedTick() >= startTick && p.updatedTick() <= endTick) {
                    if (p.status() == PacketStatus.DELIVERED) {
                        del++;
                        latSum += p.accumulatedLatencyMs();
                    } else if (p.status() == PacketStatus.DROPPED) {
                        drp++;
                    }
                }
            }
            double avgLat = del > 0 ? latSum / del : snapshot.averageLatencyMs();
            double util = Math.min(100.0, (del + drp) * 14.0);
            timeline.add(new TimelineMetric(
                    endTick,
                    "Tick " + endTick,
                    del,
                    drp,
                    avgLat,
                    activeConnections,
                    util
            ));
        }
        return timeline;
    }
}
