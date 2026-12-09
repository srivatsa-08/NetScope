package com.netscope.engine;

import com.netscope.api.model.Connection;
import com.netscope.api.model.ConnectionStatus;
import com.netscope.api.model.Device;
import com.netscope.api.model.DeviceStatus;
import com.netscope.api.model.DeviceType;
import com.netscope.api.model.NetworkTopology;
import com.netscope.api.service.NetworkService;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Thread-safe implementation of {@link NetworkService} managing the active
 * {@link NetworkTopology}, undo/redo history, and listener notifications.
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
        this.currentTopology = Objects.requireNonNull(initialTopology, "Initial topology must not be null");
    }

    @Override
    public NetworkTopology getTopology() {
        synchronized (lock) {
            return currentTopology;
        }
    }

    @Override
    public void loadTopology(NetworkTopology topology) {
        Objects.requireNonNull(topology, "Topology must not be null");
        NetworkTopology snapshot;
        synchronized (lock) {
            pushUndoLocked(currentTopology);
            redoStack.clear();
            currentTopology = topology;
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
        Objects.requireNonNull(type, "Device type must not be null");
        Objects.requireNonNull(name, "Device name must not be null");
        int seq = deviceCounter.getAndIncrement();
        String id = type.getShortPrefix().toLowerCase() + "-" + UUID.randomUUID().toString().substring(0, 8);
        String ip = "192.168.1." + ((seq % 250) + 1);
        String mac = String.format("02:00:00:00:%02x:%02x", (seq >> 8) & 0xFF, seq & 0xFF);
        Device device = new Device(
                id,
                name,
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
        return addDevice(device);
    }

    @Override
    public Device addDevice(Device device) {
        Objects.requireNonNull(device, "Device must not be null");
        NetworkTopology snapshot;
        synchronized (lock) {
            boolean exists = currentTopology.devices().stream().anyMatch(d -> d.id().equals(device.id()));
            if (exists) {
                throw new IllegalArgumentException("Device already exists: " + device.id());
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
        Objects.requireNonNull(updatedDevice, "Updated device must not be null");
        NetworkTopology snapshot;
        synchronized (lock) {
            List<Device> devices = new ArrayList<>(currentTopology.devices());
            int idx = -1;
            for (int i = 0; i < devices.size(); i++) {
                if (devices.get(i).id().equals(updatedDevice.id())) {
                    idx = i;
                    break;
                }
            }
            if (idx < 0) {
                throw new IllegalArgumentException("Device not found: " + updatedDevice.id());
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
        Objects.requireNonNull(deviceId, "Device id must not be null");
        Device existing = findDevice(deviceId)
                .orElseThrow(() -> new IllegalArgumentException("Device not found: " + deviceId));
        updateDevice(existing.withPosition(x, y));
    }

    @Override
    public void removeDevice(String deviceId) {
        Objects.requireNonNull(deviceId, "Device id must not be null");
        NetworkTopology snapshot;
        synchronized (lock) {
            List<Device> devices = currentTopology.devices().stream()
                    .filter(d -> !d.id().equals(deviceId))
                    .toList();
            if (devices.size() == currentTopology.devices().size()) {
                return;
            }
            pushUndoLocked(currentTopology);
            redoStack.clear();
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
        Objects.requireNonNull(sourceDeviceId, "Source device id must not be null");
        Objects.requireNonNull(targetDeviceId, "Target device id must not be null");
        String id = "link-" + connectionCounter.getAndIncrement() + "-" + UUID.randomUUID().toString().substring(0, 6);
        Connection connection = new Connection(
                id,
                sourceDeviceId,
                targetDeviceId,
                sourceDeviceId + " <-> " + targetDeviceId,
                1000,
                5.0,
                0.0,
                1.0,
                ConnectionStatus.ACTIVE
        );
        return addConnection(connection);
    }

    @Override
    public Connection addConnection(Connection connection) {
        Objects.requireNonNull(connection, "Connection must not be null");
        NetworkTopology snapshot;
        synchronized (lock) {
            boolean hasSource = currentTopology.devices().stream().anyMatch(d -> d.id().equals(connection.sourceDeviceId()));
            boolean hasTarget = currentTopology.devices().stream().anyMatch(d -> d.id().equals(connection.targetDeviceId()));
            if (!hasSource || !hasTarget) {
                throw new IllegalArgumentException("Both endpoints must exist in topology");
            }
            boolean exists = currentTopology.connections().stream().anyMatch(c -> c.id().equals(connection.id()));
            if (exists) {
                throw new IllegalArgumentException("Connection already exists: " + connection.id());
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
        Objects.requireNonNull(updatedConnection, "Updated connection must not be null");
        NetworkTopology snapshot;
        synchronized (lock) {
            List<Connection> connections = new ArrayList<>(currentTopology.connections());
            int idx = -1;
            for (int i = 0; i < connections.size(); i++) {
                if (connections.get(i).id().equals(updatedConnection.id())) {
                    idx = i;
                    break;
                }
            }
            if (idx < 0) {
                throw new IllegalArgumentException("Connection not found: " + updatedConnection.id());
            }
            pushUndoLocked(currentTopology);
            redoStack.clear();
            connections.set(idx, updatedConnection);
            currentTopology = withDevicesAndConnections(currentTopology.devices(), connections);
            snapshot = currentTopology;
        }
        notifyListeners(snapshot);
        return updatedConnection;
    }

    @Override
    public void setConnectionStatus(String connectionId, ConnectionStatus status) {
        Objects.requireNonNull(connectionId, "Connection id must not be null");
        Objects.requireNonNull(status, "Connection status must not be null");
        Connection existing = findConnection(connectionId)
                .orElseThrow(() -> new IllegalArgumentException("Connection not found: " + connectionId));
        updateConnection(existing.withStatus(status));
    }

    @Override
    public void removeConnection(String connectionId) {
        Objects.requireNonNull(connectionId, "Connection id must not be null");
        NetworkTopology snapshot;
        synchronized (lock) {
            List<Connection> connections = currentTopology.connections().stream()
                    .filter(c -> !c.id().equals(connectionId))
                    .toList();
            if (connections.size() == currentTopology.connections().size()) {
                return;
            }
            pushUndoLocked(currentTopology);
            redoStack.clear();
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
