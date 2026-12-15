package com.netscope.api.model;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Aggregated network health, traffic, and latency metrics rendered in the Analytics dashboard.
 */
public record AnalyticsReport(
        int totalDevices,
        int onlineDevices,
        int totalConnections,
        int activeConnections,
        int downConnections,
        int totalPackets,
        int deliveredPackets,
        int droppedPackets,
        int queuedPackets,
        double packetDeliveryRatePercent,
        double packetLossPercent,
        double averageLatencyMs,
        double peakLatencyMs,
        double throughputMbps,
        List<TimelineMetric> timeline,
        Map<DeviceType, Integer> deviceTypeCounts,
        DataProvenance provenance,
        String sourceDescription
) {
    public AnalyticsReport {
        timeline = timeline == null ? List.of() : List.copyOf(timeline);
        deviceTypeCounts = deviceTypeCounts == null ? Map.of() : Map.copyOf(deviceTypeCounts);
        Objects.requireNonNull(provenance, "Data provenance must not be null");
        sourceDescription = sourceDescription == null ? "" : sourceDescription;
    }
}
