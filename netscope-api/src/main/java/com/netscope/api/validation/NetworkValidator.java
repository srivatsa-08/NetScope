package com.netscope.api.validation;

import com.netscope.api.exception.TopologyException;
import com.netscope.api.exception.ValidationException;
import com.netscope.api.model.Connection;
import com.netscope.api.model.Device;
import com.netscope.api.model.NetworkTopology;
import com.netscope.api.model.SimulationConfig;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Shared validation rules enforced across UI, mock services, and teammate implementations.
 */
public final class NetworkValidator {

    private static final Pattern IPV4_PATTERN = Pattern.compile(
            "^((25[0-5]|2[0-4]\\d|[01]?\\d\\d?)\\.){3}(25[0-5]|2[0-4]\\d|[01]?\\d\\d?)$"
    );

    private NetworkValidator() {
    }

    public static void validateDevice(Device device) {
        if (device == null) {
            throw new ValidationException("Device must not be null.");
        }
        if (device.name().isBlank() || device.name().length() > 36) {
            throw new ValidationException("Device name must be between 1 and 36 characters.");
        }
        if (!isValidIpv4(device.ipAddress())) {
            throw new ValidationException("Invalid IPv4 address: " + device.ipAddress());
        }
        if (!isValidIpv4(device.subnetMask())) {
            throw new ValidationException("Invalid IPv4 subnet mask: " + device.subnetMask());
        }
        if (Double.isNaN(device.x()) || Double.isNaN(device.y()) || Double.isInfinite(device.x()) || Double.isInfinite(device.y())) {
            throw new ValidationException("Device coordinates must be finite numbers.");
        }
        if (device.queueCapacity() <= 0 || !Double.isFinite(device.processingDelayMs()) || device.processingDelayMs() < 0) {
            throw new ValidationException("Device queue capacity and processing delay must be valid.");
        }
    }

    public static boolean isValidIpv4(String value) {
        return value != null && IPV4_PATTERN.matcher(value.trim()).matches();
    }

    public static void validateNewConnection(NetworkTopology topology, String sourceId, String targetId) {
        if (topology == null) {
            throw new TopologyException("Active topology is unavailable.");
        }
        if (sourceId == null || targetId == null || sourceId.isBlank() || targetId.isBlank()) {
            throw new ValidationException("Both source and target devices must be selected.");
        }
        if (sourceId.equals(targetId)) {
            throw new ValidationException("Cannot connect a device to itself.");
        }
        boolean sourceExists = topology.devices().stream().anyMatch(d -> d.id().equals(sourceId));
        boolean targetExists = topology.devices().stream().anyMatch(d -> d.id().equals(targetId));
        if (!sourceExists || !targetExists) {
            throw new TopologyException("Both connection endpoints must exist in the topology.");
        }
        boolean duplicate = topology.connections().stream().anyMatch(c -> c.connects(sourceId, targetId));
        if (duplicate) {
            throw new TopologyException("A connection between these two devices already exists.");
        }
    }

    public static void validateSimulationConfig(NetworkTopology topology, SimulationConfig config) {
        if (topology == null || topology.devices().isEmpty()) {
            throw new ValidationException("Cannot start simulation on an empty network.");
        }
        if (config == null) {
            throw new ValidationException("Simulation configuration must not be null.");
        }
        if (config.sourceDeviceId().equals(config.destinationDeviceId())) {
            throw new ValidationException("Source and destination devices must be different.");
        }
        boolean srcFound = topology.devices().stream().anyMatch(d -> d.id().equals(config.sourceDeviceId()));
        boolean dstFound = topology.devices().stream().anyMatch(d -> d.id().equals(config.destinationDeviceId()));
        if (!srcFound || !dstFound) {
            throw new TopologyException("Selected source or destination device no longer exists in the topology.");
        }
    }

    public static void validateTopologyIntegrity(NetworkTopology topology) {
        if (topology == null) {
            throw new ValidationException("Topology must not be null.");
        }
        Set<String> deviceIds = new HashSet<>();
        for (Device device : topology.devices()) {
            validateDevice(device);
            if (!deviceIds.add(device.id())) {
                throw new TopologyException("Duplicate device id detected: " + device.id());
            }
        }
        List<Connection> connections = topology.connections();
        Set<String> connectionIds = new HashSet<>();
        for (int i = 0; i < connections.size(); i++) {
            Connection conn = connections.get(i);
            if (!connectionIds.add(conn.id())) {
                throw new TopologyException("Duplicate connection id detected: " + conn.id());
            }
            if (!deviceIds.contains(conn.sourceDeviceId()) || !deviceIds.contains(conn.targetDeviceId())) {
                throw new TopologyException("Connection " + conn.id() + " references a missing device.");
            }
            for (int j = i + 1; j < connections.size(); j++) {
                Connection other = connections.get(j);
                if (conn.connects(other.sourceDeviceId(), other.targetDeviceId())) {
                    throw new TopologyException("Duplicate link between " + conn.sourceDeviceId() + " and " + conn.targetDeviceId());
                }
            }
        }
    }
}
