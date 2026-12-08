package com.netscope.api.service;

import com.netscope.api.model.Connection;
import com.netscope.api.model.ConnectionStatus;
import com.netscope.api.model.Device;
import com.netscope.api.model.DeviceType;
import com.netscope.api.model.NetworkTopology;

import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Contract for managing the active network topology, undo/redo history, and change notifications.
 * <p>
 * Assigned implementation module: {@code netscope-engine} (Acer Nitro teammate).
 * Implementations must be thread-safe and notify registered listeners after each committed mutation.
 */
public interface NetworkService {

    NetworkTopology getTopology();

    void loadTopology(NetworkTopology topology);

    void clearTopology();

    List<Device> getDevices();

    Optional<Device> findDevice(String deviceId);

    Device addDevice(DeviceType type, String name, double x, double y);

    Device addDevice(Device device);

    Device updateDevice(Device updatedDevice);

    void moveDevice(String deviceId, double x, double y);

    void removeDevice(String deviceId);

    List<Connection> getConnections();

    Optional<Connection> findConnection(String connectionId);

    Connection addConnection(String sourceDeviceId, String targetDeviceId);

    Connection addConnection(Connection connection);

    Connection updateConnection(Connection updatedConnection);

    void setConnectionStatus(String connectionId, ConnectionStatus status);

    void removeConnection(String connectionId);

    boolean canUndo();

    boolean canRedo();

    boolean undo();

    boolean redo();

    void addTopologyListener(Consumer<NetworkTopology> listener);

    void removeTopologyListener(Consumer<NetworkTopology> listener);

    default boolean isMockImplementation() {
        return false;
    }
}
