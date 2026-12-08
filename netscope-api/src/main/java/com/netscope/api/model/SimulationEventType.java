package com.netscope.api.model;

/**
 * Categories of discrete simulation events emitted for logging, animation, and analytics.
 */
public enum SimulationEventType {
    SIMULATION_STARTED,
    SIMULATION_PAUSED,
    SIMULATION_RESUMED,
    SIMULATION_STEPPED,
    SIMULATION_RESET,
    SIMULATION_COMPLETED,
    PACKET_CREATED,
    PACKET_QUEUED,
    PACKET_TRANSMITTED,
    PACKET_HOPPED,
    PACKET_DELIVERED,
    PACKET_DROPPED,
    LINK_FAILED,
    LINK_RESTORED,
    DEVICE_STATUS_CHANGED
}
