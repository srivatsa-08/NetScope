package com.netscope.app.mock;

import com.netscope.api.exception.TopologyException;
import com.netscope.api.model.Connection;
import com.netscope.api.model.ConnectionStatus;
import com.netscope.api.model.Device;
import com.netscope.api.model.DeviceStatus;
import com.netscope.api.model.DeviceType;
import com.netscope.api.model.NetworkTopology;
import com.netscope.api.sample.SampleTopologies;
import com.netscope.api.service.NetworkService;
import com.netscope.api.validation.NetworkValidator;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Thread-safe in-memory NetworkService with full topology undo/redo history.
 */
public class MockNetworkService implements NetworkService {

    private static final int MAX_UNDO_DEPTH = 50;

    private final Deque<NetworkTopology> undoStack = new ArrayDeque<>();
    private final Deque<NetworkTopology> redoStack = new ArrayDeque<>();
    private final List<Consumer<NetworkTopology>> listeners = new CopyOnWriteArrayList<>();
    private final AtomicInteger idSequence = new AtomicInteger(100);
    private NetworkTopology currentTopology;

    public MockNetworkService() {
        this.currentTopology = SampleTopologies.officeNetwork();
    }

    @Override
    public synchronized NetworkTopology getTopology() {
        return currentTopology;
    }

    @Override
    public synchronized void loadTopology(NetworkTopology topology) {
        NetworkValidator.validateTopologyIntegrity(topology);
        pushUndo();
        currentTopology = new NetworkTopology(
                topology.id(),
                topology.name(),
                topology.description(),
                topology.devices(),
                topology.connections(),
                Instant.now()
        );
        notifyListeners();
    }

    @Override
    public synchronized void clearTopology() {
        pushUndo();
        currentTopology = NetworkTopology.empty("topo-custom", "Untitled Workspace");
        notifyListeners();
    }

    @Override
    public synchronized List<Device> getDevices() {
        return currentTopology.devices();
    }

    @Override
    public synchronized Optional<Device> findDevice(String deviceId) {
        return currentTopology.devices().stream().filter(d -> d.id().equals(deviceId)).findFirst();
    }

    @Override
    public synchronized Device addDevice(DeviceType type, String name, double x, double y) {
        Objects.requireNonNull(type, "Device type must not be null");
        int seq = idSequence.incrementAndGet();
        String id = type.getShortPrefix().toLowerCase() + "-" + seq;
        String resolvedName = (name == null || name.isBlank())
                ? generateUniqueName(type)
                : name.trim();
        String ip = generateUniqueIp(seq);
        String mac = String.format("02:4E:53:%02X:%02X:%02X", (seq >> 8) & 0xFF, seq & 0xFF, (seq * 7) & 0xFF);
        Device device = new Device(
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
        return addDevice(device);
    }

    @Override
    public synchronized Device addDevice(Device device) {
        NetworkValidator.validateDevice(device);
        if (findDevice(device.id()).isPresent()) {
            throw new TopologyException("A device with id '" + device.id() + "' already exists.");
        }
        pushUndo();
        List<Device> updated = new ArrayList<>(currentTopology.devices());
        updated.add(device);
        currentTopology = new NetworkTopology(
                currentTopology.id(),
                currentTopology.name(),
                currentTopology.description(),
                updated,
                currentTopology.connections(),
                Instant.now()
        );
        notifyListeners();
        return device;
    }

    @Override
    public synchronized Device updateDevice(Device updatedDevice) {
        NetworkValidator.validateDevice(updatedDevice);
        int idx = indexOfDevice(updatedDevice.id());
        if (idx < 0) {
            throw new TopologyException("Device not found: " + updatedDevice.id());
        }
        pushUndo();
        List<Device> updated = new ArrayList<>(currentTopology.devices());
        updated.set(idx, updatedDevice);
        currentTopology = new NetworkTopology(
                currentTopology.id(),
                currentTopology.name(),
                currentTopology.description(),
                updated,
                currentTopology.connections(),
                Instant.now()
        );
        notifyListeners();
        return updatedDevice;
    }

    @Override
    public synchronized void moveDevice(String deviceId, double x, double y) {
        int idx = indexOfDevice(deviceId);
        if (idx < 0) {
            throw new TopologyException("Device not found: " + deviceId);
        }
        Device existing = currentTopology.devices().get(idx);
        if (Math.abs(existing.x() - x) < 0.01 && Math.abs(existing.y() - y) < 0.01) {
            return;
        }
        pushUndo();
        List<Device> updated = new ArrayList<>(currentTopology.devices());
        updated.set(idx, existing.withPosition(x, y));
        currentTopology = new NetworkTopology(
                currentTopology.id(),
                currentTopology.name(),
                currentTopology.description(),
                updated,
                currentTopology.connections(),
                Instant.now()
        );
        notifyListeners();
    }

    @Override
    public synchronized void removeDevice(String deviceId) {
        if (indexOfDevice(deviceId) < 0) {
            throw new TopologyException("Device not found: " + deviceId);
        }
        pushUndo();
        List<Device> updatedDevices = currentTopology.devices().stream()
                .filter(d -> !d.id().equals(deviceId))
                .toList();
        List<Connection> updatedConnections = currentTopology.connections().stream()
                .filter(c -> !c.involves(deviceId))
                .toList();
        currentTopology = new NetworkTopology(
                currentTopology.id(),
                currentTopology.name(),
                currentTopology.description(),
                updatedDevices,
                updatedConnections,
                Instant.now()
        );
        notifyListeners();
    }

    @Override
    public synchronized List<Connection> getConnections() {
        return currentTopology.connections();
    }

    @Override
    public synchronized Optional<Connection> findConnection(String connectionId) {
        return currentTopology.connections().stream().filter(c -> c.id().equals(connectionId)).findFirst();
    }

    @Override
    public synchronized Connection addConnection(String sourceDeviceId, String targetDeviceId) {
        NetworkValidator.validateNewConnection(currentTopology, sourceDeviceId, targetDeviceId);
        Device src = findDevice(sourceDeviceId).orElseThrow();
        Device dst = findDevice(targetDeviceId).orElseThrow();
        int bandwidth = Math.min(src.type().getDefaultBandwidthMbps(), dst.type().getDefaultBandwidthMbps());
        double latency = bandwidth >= 10000 ? 2.0 : 4.0;
        double cost = bandwidth >= 10000 ? 3.0 : 6.0;
        String label = bandwidth >= 10000 ? "10G Link" : "1G Link";
        Connection connection = new Connection(
                "conn-" + idSequence.incrementAndGet(),
                sourceDeviceId,
                targetDeviceId,
                label,
                bandwidth,
                latency,
                0.0,
                cost,
                ConnectionStatus.ACTIVE
        );
        return addConnection(connection);
    }

    @Override
    public synchronized Connection addConnection(Connection connection) {
        NetworkValidator.validateNewConnection(currentTopology, connection.sourceDeviceId(), connection.targetDeviceId());
        pushUndo();
        List<Connection> updated = new ArrayList<>(currentTopology.connections());
        updated.add(connection);
        currentTopology = new NetworkTopology(
                currentTopology.id(),
                currentTopology.name(),
                currentTopology.description(),
                currentTopology.devices(),
                updated,
                Instant.now()
        );
        notifyListeners();
        return connection;
    }

    @Override
    public synchronized Connection updateConnection(Connection updatedConnection) {
        int idx = indexOfConnection(updatedConnection.id());
        if (idx < 0) {
            throw new TopologyException("Connection not found: " + updatedConnection.id());
        }
        pushUndo();
        List<Connection> updated = new ArrayList<>(currentTopology.connections());
        updated.set(idx, updatedConnection);
        currentTopology = new NetworkTopology(
                currentTopology.id(),
                currentTopology.name(),
                currentTopology.description(),
                currentTopology.devices(),
                updated,
                Instant.now()
        );
        notifyListeners();
        return updatedConnection;
    }

    @Override
    public synchronized void setConnectionStatus(String connectionId, ConnectionStatus status) {
        Connection existing = findConnection(connectionId)
                .orElseThrow(() -> new TopologyException("Connection not found: " + connectionId));
        if (existing.status() == status) {
            return;
        }
        updateConnection(existing.withStatus(status));
    }

    @Override
    public synchronized void removeConnection(String connectionId) {
        if (indexOfConnection(connectionId) < 0) {
            throw new TopologyException("Connection not found: " + connectionId);
        }
        pushUndo();
        List<Connection> updated = currentTopology.connections().stream()
                .filter(c -> !c.id().equals(connectionId))
                .toList();
        currentTopology = new NetworkTopology(
                currentTopology.id(),
                currentTopology.name(),
                currentTopology.description(),
                currentTopology.devices(),
                updated,
                Instant.now()
        );
        notifyListeners();
    }

    @Override
    public synchronized boolean canUndo() {
        return !undoStack.isEmpty();
    }

    @Override
    public synchronized boolean canRedo() {
        return !redoStack.isEmpty();
    }

    @Override
    public synchronized boolean undo() {
        if (undoStack.isEmpty()) {
            return false;
        }
        redoStack.push(currentTopology);
        currentTopology = undoStack.pop();
        notifyListeners();
        return true;
    }

    @Override
    public synchronized boolean redo() {
        if (redoStack.isEmpty()) {
            return false;
        }
        undoStack.push(currentTopology);
        currentTopology = redoStack.pop();
        notifyListeners();
        return true;
    }

    @Override
    public void addTopologyListener(Consumer<NetworkTopology> listener) {
        listeners.add(Objects.requireNonNull(listener, "Topology listener must not be null"));
    }

    @Override
    public void removeTopologyListener(Consumer<NetworkTopology> listener) {
        listeners.remove(listener);
    }

    @Override
    public boolean isMockImplementation() {
        return true;
    }

    private void pushUndo() {
        if (undoStack.size() >= MAX_UNDO_DEPTH) {
            undoStack.removeLast();
        }
        undoStack.push(currentTopology);
        redoStack.clear();
    }

    private int indexOfDevice(String id) {
        List<Device> devices = currentTopology.devices();
        for (int i = 0; i < devices.size(); i++) {
            if (devices.get(i).id().equals(id)) {
                return i;
            }
        }
        return -1;
    }

    private int indexOfConnection(String id) {
        List<Connection> conns = currentTopology.connections();
        for (int i = 0; i < conns.size(); i++) {
            if (conns.get(i).id().equals(id)) {
                return i;
            }
        }
        return -1;
    }

    private String generateUniqueName(DeviceType type) {
        int index = 1;
        while (true) {
            String candidate = type.getShortPrefix() + "-" + String.format("%02d", index);
            boolean exists = currentTopology.devices().stream().anyMatch(d -> d.name().equalsIgnoreCase(candidate));
            if (!exists) {
                return candidate;
            }
            index++;
        }
    }

    private String generateUniqueIp(int seed) {
        int lastOctet = 10 + (seed % 230);
        int thirdOctet = 1 + ((seed / 230) % 240);
        String candidate = "10.10." + thirdOctet + "." + lastOctet;
        while (true) {
            String ip = candidate;
            boolean exists = currentTopology.devices().stream().anyMatch(d -> d.ipAddress().equals(ip));
            if (!exists) {
                return ip;
            }
            lastOctet = (lastOctet % 250) + 1;
            candidate = "10.10." + thirdOctet + "." + lastOctet;
        }
    }

    private void notifyListeners() {
        NetworkTopology snapshot = currentTopology;
        for (Consumer<NetworkTopology> listener : listeners) {
            listener.accept(snapshot);
        }
    }
}
