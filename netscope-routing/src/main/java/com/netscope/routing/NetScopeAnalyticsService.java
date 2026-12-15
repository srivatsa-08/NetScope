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
import com.netscope.api.model.PacketStatus;
import com.netscope.api.model.SimulationSnapshot;
import com.netscope.api.model.TimelineMetric;
import com.netscope.api.service.AnalyticsService;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Production {@link AnalyticsService} implementation aggregating live topology inventory
 * and simulation snapshot telemetry into {@link AnalyticsReport} objects without depending
 * on {@code netscope-engine}.
 */
public final class NetScopeAnalyticsService implements AnalyticsService {

    private static final int TIMELINE_BUCKETS = 8;

    @Override
    public AnalyticsReport generateReport(NetworkTopology topology, SimulationSnapshot simulationSnapshot) {
        List<Device> devices = topology != null ? topology.devices() : List.of();
        List<Connection> connections = topology != null ? topology.connections() : List.of();

        int totalDevices = devices.size();
        int onlineDevices = (int) devices.stream().filter(d -> d.status() == DeviceStatus.ONLINE).count();
        int totalConnections = connections.size();
        int activeConnections = (int) connections.stream().filter(c -> c.status() != ConnectionStatus.DOWN).count();
        int downConnections = totalConnections - activeConnections;

        Map<DeviceType, Integer> deviceTypeCounts = countDeviceTypes(devices);

        if (simulationSnapshot == null || simulationSnapshot.packets().isEmpty()) {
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
                    0.0,
                    0.0,
                    0.0,
                    buildIdleTimeline(activeConnections),
                    deviceTypeCounts,
                    DataProvenance.MOCK_DATA,
                    "Topology counts are live; no packet simulation has run yet (zero simulated traffic)."
            );
        }

        List<Packet> packets = simulationSnapshot.packets();
        int totalPackets = packets.size();
        int delivered = Math.max(0, simulationSnapshot.deliveredCount());
        int dropped = Math.max(0, simulationSnapshot.droppedCount());
        int queued = Math.max(0, simulationSnapshot.queuedCount() + simulationSnapshot.inTransitCount());
        if (delivered == 0 && dropped == 0 && queued == 0 && !packets.isEmpty()) {
            for (Packet packet : packets) {
                switch (packet.status()) {
                    case DELIVERED -> delivered++;
                    case DROPPED -> dropped++;
                    case QUEUED, IN_TRANSIT -> queued++;
                }
            }
        }

        int resolved = delivered + dropped;
        double deliveryRatePercent = resolved > 0 ? (delivered * 100.0) / resolved : 0.0;
        double lossPercent = resolved > 0 ? (dropped * 100.0) / resolved : 0.0;

        double peakLatencyMs = packets.stream()
                .filter(p -> p.status() == PacketStatus.DELIVERED)
                .mapToDouble(Packet::accumulatedLatencyMs)
                .filter(Double::isFinite)
                .max()
                .orElse(0.0);

        double snapshotAvgLatency = sanitizeNonNegative(simulationSnapshot.averageLatencyMs());
        double averageLatencyMs = snapshotAvgLatency > 0.0
                ? snapshotAvgLatency
                : packets.stream()
                        .filter(p -> p.status() == PacketStatus.DELIVERED)
                        .mapToDouble(Packet::accumulatedLatencyMs)
                        .filter(Double::isFinite)
                        .average()
                        .orElse(0.0);
        double throughputMbps = sanitizeNonNegative(simulationSnapshot.throughputMbps());
        List<TimelineMetric> timeline = buildSimulationTimeline(simulationSnapshot, activeConnections);

        DataProvenance provenance = simulationSnapshot.mockData()
                ? DataProvenance.HYBRID
                : DataProvenance.LIVE_SIMULATION;
        String sourceDescription = simulationSnapshot.mockData()
                ? "Aggregated from active topology and mock simulation run (" + totalPackets + " packets)."
                : "Aggregated from live simulation telemetry (" + totalPackets + " packets, tick "
                + simulationSnapshot.currentTick() + ").";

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
                deliveryRatePercent,
                lossPercent,
                averageLatencyMs,
                peakLatencyMs,
                throughputMbps,
                timeline,
                deviceTypeCounts,
                provenance,
                sourceDescription
        );
    }

    @Override
    public boolean isMockImplementation() {
        return false;
    }

    private Map<DeviceType, Integer> countDeviceTypes(List<Device> devices) {
        Map<DeviceType, Integer> counts = new EnumMap<>(DeviceType.class);
        for (DeviceType type : DeviceType.values()) {
            counts.put(type, 0);
        }
        for (Device device : devices) {
            counts.merge(device.type(), 1, Integer::sum);
        }
        return counts;
    }

    private List<TimelineMetric> buildIdleTimeline(int activeConnections) {
        List<TimelineMetric> timeline = new ArrayList<>(TIMELINE_BUCKETS);
        for (int i = 1; i <= TIMELINE_BUCKETS; i++) {
            long tick = i * 5L;
            timeline.add(new TimelineMetric(tick, "T-" + tick, 0, 0, 0.0, activeConnections, 0.0));
        }
        return timeline;
    }

    private List<TimelineMetric> buildSimulationTimeline(
            SimulationSnapshot snapshot,
            int activeConnections
    ) {
        long maxObservedTick = snapshot.packets().stream()
                .mapToLong(Packet::updatedTick)
                .max()
                .orElse(0L);
        long horizon = Math.max(TIMELINE_BUCKETS, Math.max(snapshot.currentTick(), maxObservedTick));
        long step = Math.max(1L, (long) Math.ceil((double) horizon / TIMELINE_BUCKETS));

        List<TimelineMetric> timeline = new ArrayList<>(TIMELINE_BUCKETS);
        int totalPackets = Math.max(1, snapshot.packets().size());

        for (int b = 1; b <= TIMELINE_BUCKETS; b++) {
            long bucketStartInclusive = (b == 1) ? 0L : (b - 1) * step + 1L;
            long bucketEndInclusive = (b == TIMELINE_BUCKETS) ? Math.max(horizon, b * step) : b * step;

            int delivered = 0;
            int dropped = 0;
            double latencySum = 0.0;
            int latencySamples = 0;

            for (Packet packet : snapshot.packets()) {
                long tick = packet.updatedTick();
                if (tick >= bucketStartInclusive && tick <= bucketEndInclusive) {
                    if (packet.status() == PacketStatus.DELIVERED) {
                        delivered++;
                        latencySum += packet.accumulatedLatencyMs();
                        latencySamples++;
                    } else if (packet.status() == PacketStatus.DROPPED) {
                        dropped++;
                    }
                }
            }

            double bucketAvgLatency = latencySamples > 0 ? latencySum / latencySamples : 0.0;
            double utilization = Math.min(100.0, ((delivered + dropped) * 100.0) / totalPackets);
            timeline.add(new TimelineMetric(
                    bucketEndInclusive,
                    "Tick " + bucketEndInclusive,
                    delivered,
                    dropped,
                    bucketAvgLatency,
                    activeConnections,
                    utilization
            ));
        }
        return timeline;
    }

    private double sanitizeNonNegative(double value) {
        return Double.isFinite(value) && value >= 0.0 ? value : 0.0;
    }
}
