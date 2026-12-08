package com.netscope.api.model;

/**
 * Single time-bucketed telemetry point for analytics charts and activity timelines.
 */
public record TimelineMetric(
        long tick,
        String timestampLabel,
        int deliveredPackets,
        int droppedPackets,
        double averageLatencyMs,
        int activeConnections,
        double utilizationPercent
) {
}
