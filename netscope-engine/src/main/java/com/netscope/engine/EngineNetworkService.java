package com.netscope.engine;

import com.netscope.api.exception.TopologyException;
import com.netscope.api.exception.ValidationException;
import com.netscope.api.model.Connection;
import com.netscope.api.model.ConnectionStatus;
import com.netscope.api.model.Device;
import com.netscope.api.model.DeviceStatus;
import com.netscope.api.model.DeviceType;
import com.netscope.api.model.NetworkTopology;
import com.netscope.api.service.NetworkService;
import com.netscope.api.validation.NetworkValidator;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Thread-safe implementation of {@link NetworkService} managing the active
 * {@link NetworkTopology}, undo/redo history, validation, and listener notifications.
 */
public class EngineNetworkService implements NetworkService {

    private static final int MAX_HISTORY = 50;

    private final Object lock = new Object();
    private final Deque<NetworkTopology> undoStack = new ArrayDeque<>();
    private final Deque<NetworkTopology> redoStack = new ArrayDeque<>();
    private final List<Consumer<NetworkTopology>> listeners = new CopyOnWriteArrayList<>();
    private final AtomicInteger deviceCounter = new AtomicInteger(1);
    private final AtomicInteger connectionCounter = new AtomicInteger(1);

    private NetworkTopology currentTopology;

    public EngineNetworkService() {
        this.currentTopology = NetworkTopology.empty("topo-default", "Default Topology");
    }

    public EngineNetworkService(NetworkTopology initialTopology) {
        NetworkValidator.validateTopologyIntegrity(initialTopology);
        this.currentTopology = initialTopology;
    }

    @Override
    public NetworkTopology getTopology() {
        synchronized (lock) {
            return currentTopology;
        }
    }

    @Override
    public void loadTopology(NetworkTopology topology) {
        NetworkValidator.validateTopologyIntegrity(topology);
        NetworkTopology snapshot;
        synchronized (lock) {
            pushUndoLocked(currentTopology);
            redoStack.clear();
            currentTopology = new NetworkTopology(
                    topology.id(),
                    topology.name(),
                    topology.description(),
                    topology.devices(),
                    topology.connections(),
                    Instant.now()
            );
            snapshot = currentTopology;
        }
        notifyListeners(snapshot);
    }

    @Override
    public void clearTopology() {
        NetworkTopology snapshot;
        synchronized (lock) {
            pushUndoLocked(currentTopology);
            redoStack.clear();
            currentTopology = NetworkTopology.empty(currentTopology.id(), currentTopology.name());
            snapshot = currentTopology;
        }
        notifyListeners(snapshot);
    }

    @Override
    public List<Device> getDevices() {
        synchronized (lock) {
            return currentTopology.devices();
        }
    }

    @Override
    public Optional<Device> findDevice(String deviceId) {
        if (deviceId == null) {
            return Optional.empty();
        }
        synchronized (lock) {
            return currentTopology.devices().stream()
                    .filter(d -> d.id().equals(deviceId))
                    .findFirst();
        }
    }

    @Override
    public Device addDevice(DeviceType type, String name, double x, double y) {
        if (type == null) {
            throw new ValidationException("Device type must not be null.");
        }
        if (!Double.isFinite(x) || !Double.isFinite(y)) {
            throw new ValidationException("Device coordinates must be finite numbers.");
        }

        Device device;
        NetworkTopology snapshot;
        synchronized (lock) {
            String resolvedName = (name == null || name.isBlank())
                    ? generateUniqueNameLocked(type)
                    : name.trim();
            String id = generateUniqueDeviceIdLocked(type);
            int seq = deviceCounter.getAndIncrement();
            String ip = generateUniqueIpLocked(seq);
            String mac = String.format("02:4E:53:%02X:%02X:%02X",
                    (seq >> 8) & 0xFF, seq & 0xFF, (seq * 7) & 0xFF);
            device = new Device(
                    id,
                    resolvedName,
                    type,
                    DeviceStatus.ONLINE,
                    ip,
                    "255.255.255.0",
                    mac,
                    x,
                    y,
                    64,
                    type.getDefaultProcessingDelayMs(),
                    ""
            );
            NetworkValidator.validateDevice(device);
            pushUndoLocked(currentTopology);
            redoStack.clear();
            List<Device> updated = new ArrayList<>(currentTopology.devices());
            updated.add(device);
            currentTopology = withDevicesAndConnections(updated, currentTopology.connections());
            snapshot = currentTopology;
        }
        notifyListeners(snapshot);
        return device;
    }

    @Override
    public Device addDevice(Device device) {
        NetworkValidator.validateDevice(device);
        NetworkTopology snapshot;
        synchronized (lock) {
            boolean exists = currentTopology.devices().stream().anyMatch(d -> d.id().equals(device.id()));
            if (exists) {
                throw new TopologyException("A device with id '" + device.id() + "' already exists.");
            }
            pushUndoLocked(currentTopology);
            redoStack.clear();
            List<Device> updated = new ArrayList<>(currentTopology.devices());
            updated.add(device);
            currentTopology = withDevicesAndConnections(updated, currentTopology.connections());
            snapshot = currentTopology;
        }
        notifyListeners(snapshot);
        return device;
    }

    @Override
    public Device updateDevice(Device updatedDevice) {
        NetworkValidator.validateDevice(updatedDevice);
        NetworkTopology snapshot;
        synchronized (lock) {
            List<Device> devices = new ArrayList<>(currentTopology.devices());
            int idx = indexOfDeviceLocked(updatedDevice.id());
            if (idx < 0) {
                throw new TopologyException("Device not found: " + updatedDevice.id());
            }
            pushUndoLocked(currentTopology);
            redoStack.clear();
            devices.set(idx, updatedDevice);
            currentTopology = withDevicesAndConnections(devices, currentTopology.connections());
            snapshot = currentTopology;
        }
        notifyListeners(snapshot);
        return updatedDevice;
    }

    @Override
    public void moveDevice(String deviceId, double x, double y) {
        if (deviceId == null || deviceId.isBlank()) {
            throw new ValidationException("Device id must not be null or blank.");
        }
        if (!Double.isFinite(x) || !Double.isFinite(y)) {
            throw new ValidationException("Device coordinates must be finite numbers.");
        }
        NetworkTopology snapshot;
        synchronized (lock) {
            int idx = indexOfDeviceLocked(deviceId);
            if (idx < 0) {
                throw new TopologyException("Device not found: " + deviceId);
            }
            Device existing = currentTopology.devices().get(idx);
            if (Math.abs(existing.x() - x) < 0.01 && Math.abs(existing.y() - y) < 0.01) {
                return;
            }
            pushUndoLocked(currentTopology);
            redoStack.clear();
            List<Device> devices = new ArrayList<>(currentTopology.devices());
            devices.set(idx, existing.withPosition(x, y));
            currentTopology = withDevicesAndConnections(devices, currentTopology.connections());
            snapshot = currentTopology;
        }
        notifyListeners(snapshot);
    }

    @Override
    public void removeDevice(String deviceId) {
        if (deviceId == null || deviceId.isBlank()) {
            throw new ValidationException("Device id must not be null or blank.");
        }
        NetworkTopology snapshot;
        synchronized (lock) {
            if (indexOfDeviceLocked(deviceId) < 0) {
                throw new TopologyException("Device not found: " + deviceId);
            }
            pushUndoLocked(currentTopology);
            redoStack.clear();
            List<Device> devices = currentTopology.devices().stream()
                    .filter(d -> !d.id().equals(deviceId))
                    .toList();
            List<Connection> connections = currentTopology.connections().stream()
                    .filter(c -> !c.involves(deviceId))
                    .toList();
            currentTopology = withDevicesAndConnections(devices, connections);
            snapshot = currentTopology;
        }
        notifyListeners(snapshot);
    }

    @Override
    public List<Connection> getConnections() {
        synchronized (lock) {
            return currentTopology.connections();
        }
    }

    @Override
    public Optional<Connection> findConnection(String connectionId) {
        if (connectionId == null) {
            return Optional.empty();
        }
        synchronized (lock) {
            return currentTopology.connections().stream()
                    .filter(c -> c.id().equals(connectionId))
                    .findFirst();
        }
    }

    @Override
    public Connection addConnection(String sourceDeviceId, String targetDeviceId) {
        Connection connection;
        NetworkTopology snapshot;
        synchronized (lock) {
            NetworkValidator.validateNewConnection(currentTopology, sourceDeviceId, targetDeviceId);
            Device src = currentTopology.devices().get(indexOfDeviceLocked(sourceDeviceId));
            Device dst = currentTopology.devices().get(indexOfDeviceLocked(targetDeviceId));
            int bandwidth = Math.min(src.type().getDefaultBandwidthMbps(), dst.type().getDefaultBandwidthMbps());
            double latency = bandwidth >= 10000 ? 2.0 : 4.0;
            double cost = bandwidth >= 10000 ? 3.0 : 6.0;
            String label = bandwidth >= 10000 ? "10G Link" : "1G Link";
            String id = generateUniqueConnectionIdLocked();
            connection = new Connection(
                    id,
                    sourceDeviceId,
                    targetDeviceId,
                    label,
                    bandwidth,
                    latency,
                    0.0,
                    cost,
                    ConnectionStatus.ACTIVE
            );
            pushUndoLocked(currentTopology);
            redoStack.clear();
            List<Connection> updated = new ArrayList<>(currentTopology.connections());
            updated.add(connection);
            currentTopology = withDevicesAndConnections(currentTopology.devices(), updated);
            snapshot = currentTopology;
        }
        notifyListeners(snapshot);
        return connection;
    }

    @Override
    public Connection addConnection(Connection connection) {
        if (connection == null) {
            throw new ValidationException("Connection must not be null.");
        }
        NetworkTopology snapshot;
        synchronized (lock) {
            NetworkValidator.validateNewConnection(currentTopology, connection.sourceDeviceId(), connection.targetDeviceId());
            boolean idExists = currentTopology.connections().stream().anyMatch(c -> c.id().equals(connection.id()));
            if (idExists) {
                throw new TopologyException("Connection already exists: " + connection.id());
            }
            pushUndoLocked(currentTopology);
            redoStack.clear();
            List<Connection> updated = new ArrayList<>(currentTopology.connections());
            updated.add(connection);
            currentTopology = withDevicesAndConnections(currentTopology.devices(), updated);
            snapshot = currentTopology;
        }
        notifyListeners(snapshot);
        return connection;
    }

    @Override
    public Connection updateConnection(Connection updatedConnection) {
        if (updatedConnection == null) {
            throw new ValidationException("Updated connection must not be null.");
        }
        NetworkTopology snapshot;
        synchronized (lock) {
            int idx = indexOfConnectionLocked(updatedConnection.id());
            if (idx < 0) {
                throw new TopologyException("Connection not found: " + updatedConnection.id());
            }
            if (updatedConnection.sourceDeviceId().equals(updatedConnection.targetDeviceId())) {
                throw new ValidationException("Cannot connect a device to itself.");
            }
            if (indexOfDeviceLocked(updatedConnection.sourceDeviceId()) < 0
                    || indexOfDeviceLocked(updatedConnection.targetDeviceId()) < 0) {
                throw new TopologyException("Both connection endpoints must exist in the topology.");
            }
            boolean duplicateEndpoints = currentTopology.connections().stream()
                    .filter(c -> !c.id().equals(updatedConnection.id()))
                    .anyMatch(c -> c.connects(updatedConnection.sourceDeviceId(), updatedConnection.targetDeviceId()));
            if (duplicateEndpoints) {
                throw new TopologyException("A connection between these two devices already exists.");
            }
            pushUndoLocked(currentTopology);
            redoStack.clear();
            List<Connection> connections = new ArrayList<>(currentTopology.connections());
            connections.set(idx, updatedConnection);
            currentTopology = withDevicesAndConnections(currentTopology.devices(), connections);
            snapshot = currentTopology;
        }
        notifyListeners(snapshot);
        return updatedConnection;
    }

    @Override
    public void setConnectionStatus(String connectionId, ConnectionStatus status) {
        if (connectionId == null || connectionId.isBlank()) {
            throw new ValidationException("Connection id must not be null or blank.");
        }
        if (status == null) {
            throw new ValidationException("Connection status must not be null.");
        }
        NetworkTopology snapshot;
        synchronized (lock) {
            int idx = indexOfConnectionLocked(connectionId);
            if (idx < 0) {
                throw new TopologyException("Connection not found: " + connectionId);
            }
            Connection existing = currentTopology.connections().get(idx);
            if (existing.status() == status) {
                return;
            }
            pushUndoLocked(currentTopology);
            redoStack.clear();
            List<Connection> connections = new ArrayList<>(currentTopology.connections());
            connections.set(idx, existing.withStatus(status));
            currentTopology = withDevicesAndConnections(currentTopology.devices(), connections);
            snapshot = currentTopology;
        }
        notifyListeners(snapshot);
    }

    @Override
    public void removeConnection(String connectionId) {
        if (connectionId == null || connectionId.isBlank()) {
            throw new ValidationException("Connection id must not be null or blank.");
        }
        NetworkTopology snapshot;
        synchronized (lock) {
            if (indexOfConnectionLocked(connectionId) < 0) {
                throw new TopologyException("Connection not found: " + connectionId);
            }
            pushUndoLocked(currentTopology);
            redoStack.clear();
            List<Connection> connections = currentTopology.connections().stream()
                    .filter(c -> !c.id().equals(connectionId))
                    .toList();
            currentTopology = withDevicesAndConnections(currentTopology.devices(), connections);
            snapshot = currentTopology;
        }
        notifyListeners(snapshot);
    }

    @Override
    public boolean canUndo() {
        synchronized (lock) {
            return !undoStack.isEmpty();
        }
    }

    @Override
    public boolean canRedo() {
        synchronized (lock) {
            return !redoStack.isEmpty();
        }
    }

    @Override
    public boolean undo() {
        NetworkTopology snapshot;
        synchronized (lock) {
            if (undoStack.isEmpty()) {
                return false;
            }
            redoStack.push(currentTopology);
            currentTopology = undoStack.pop();
            snapshot = currentTopology;
        }
        notifyListeners(snapshot);
        return true;
    }

    @Override
    public boolean redo() {
        NetworkTopology snapshot;
        synchronized (lock) {
            if (redoStack.isEmpty()) {
                return false;
            }
            undoStack.push(currentTopology);
            currentTopology = redoStack.pop();
            snapshot = currentTopology;
        }
        notifyListeners(snapshot);
        return true;
    }

    @Override
    public void addTopologyListener(Consumer<NetworkTopology> listener) {
        if (listener != null) {
            listeners.add(listener);
        }
    }

    @Override
    public void removeTopologyListener(Consumer<NetworkTopology> listener) {
        listeners.remove(listener);
    }

    @Override
    public boolean isMockImplementation() {
        return false;
    }

    private int indexOfDeviceLocked(String deviceId) {
        List<Device> devices = currentTopology.devices();
        for (int i = 0; i < devices.size(); i++) {
            if (devices.get(i).id().equals(deviceId)) {
                return i;
            }
        }
        return -1;
    }

    private int indexOfConnectionLocked(String connectionId) {
        List<Connection> connections = currentTopology.connections();
        for (int i = 0; i < connections.size(); i++) {
            if (connections.get(i).id().equals(connectionId)) {
                return i;
            }
        }
        return -1;
    }

    private String generateUniqueNameLocked(DeviceType type) {
        String base = type.getDisplayName();
        Set<String> existing = new HashSet<>();
        for (Device device : currentTopology.devices()) {
            existing.add(device.name().toLowerCase(Locale.ROOT));
        }
        int index = 1;
        while (true) {
            String candidate = base + " " + index;
            if (!existing.contains(candidate.toLowerCase(Locale.ROOT))) {
                return candidate;
            }
            index++;
        }
    }

    private String generateUniqueDeviceIdLocked(DeviceType type) {
        Set<String> existing = new HashSet<>();
        for (Device device : currentTopology.devices()) {
            existing.add(device.id());
        }
        String candidate;
        do {
            candidate = type.getShortPrefix().toLowerCase(Locale.ROOT)
                    + "-" + UUID.randomUUID().toString().substring(0, 8);
        } while (existing.contains(candidate));
        return candidate;
    }

    private String generateUniqueConnectionIdLocked() {
        Set<String> existing = new HashSet<>();
        for (Connection connection : currentTopology.connections()) {
            existing.add(connection.id());
        }
        String candidate;
        do {
            candidate = "link-" + connectionCounter.getAndIncrement()
                    + "-" + UUID.randomUUID().toString().substring(0, 6);
        } while (existing.contains(candidate));
        return candidate;
    }

    private String generateUniqueIpLocked(int seed) {
        Set<String> usedIps = new HashSet<>();
        for (Device device : currentTopology.devices()) {
            usedIps.add(device.ipAddress());
        }
        int candidateIndex = Math.max(10, seed);
        while (true) {
            int subnet = 1 + ((candidateIndex - 1) / 240);
            int host = 10 + ((candidateIndex - 1) % 240);
            String candidate = "192.168." + (subnet % 250) + "." + host;
            if (!usedIps.contains(candidate)) {
                return candidate;
            }
            candidateIndex++;
        }
    }

    private void pushUndoLocked(NetworkTopology topology) {
        if (undoStack.size() >= MAX_HISTORY) {
            undoStack.removeLast();
        }
        undoStack.push(topology);
    }

    private NetworkTopology withDevicesAndConnections(List<Device> devices, List<Connection> connections) {
        return new NetworkTopology(
                currentTopology.id(),
                currentTopology.name(),
                currentTopology.description(),
                devices,
                connections,
                Instant.now()
        );
    }

    private void notifyListeners(NetworkTopology snapshot) {
        for (Consumer<NetworkTopology> listener : listeners) {
            listener.accept(snapshot);
        }
    }
}
