package com.netscope.api.model;

import java.util.Objects;

/**
 * Immutable representation of a network node placed on the simulation topology.
 */
public record Device(
        String id,
        String name,
        DeviceType type,
        DeviceStatus status,
        String ipAddress,
        String subnetMask,
        String macAddress,
        double x,
        double y,
        int queueCapacity,
        double processingDelayMs,
        String notes
) {
    public Device {
        Objects.requireNonNull(id, "Device id must not be null");
        Objects.requireNonNull(name, "Device name must not be null");
        Objects.requireNonNull(type, "Device type must not be null");
        Objects.requireNonNull(status, "Device status must not be null");
        if (id.isBlank()) {
            throw new IllegalArgumentException("Device id must not be blank");
        }
        name = name.trim();
        if (name.isBlank()) {
            throw new IllegalArgumentException("Device name must not be blank");
        }
        if (queueCapacity <= 0) {
            throw new IllegalArgumentException("Queue capacity must be positive");
        }
        if (!Double.isFinite(processingDelayMs) || processingDelayMs < 0) {
            throw new IllegalArgumentException("Processing delay must be finite and non-negative");
        }
        if (!Double.isFinite(x) || !Double.isFinite(y)) {
            throw new IllegalArgumentException("Device coordinates must be finite");
        }
        ipAddress = ipAddress == null ? "192.168.1.1" : ipAddress.trim();
        subnetMask = subnetMask == null ? "255.255.255.0" : subnetMask.trim();
        macAddress = macAddress == null ? "02:00:00:00:00:01" : macAddress.trim();
        notes = notes == null ? "" : notes;
    }

    public Device withPosition(double newX, double newY) {
        return new Device(id, name, type, status, ipAddress, subnetMask, macAddress, newX, newY, queueCapacity, processingDelayMs, notes);
    }

    public Device withStatus(DeviceStatus newStatus) {
        return new Device(id, name, type, newStatus, ipAddress, subnetMask, macAddress, x, y, queueCapacity, processingDelayMs, notes);
    }

    public Device withDetails(String newName, DeviceStatus newStatus, String newIp, String newSubnet, int newQueueCap, double newDelay, String newNotes) {
        return new Device(id, newName, type, newStatus, newIp, newSubnet, macAddress, x, y, newQueueCap, newDelay, newNotes);
    }

    public boolean canForwardTraffic() {
        return status == DeviceStatus.ONLINE || status == DeviceStatus.CONGESTED;
    }
}
