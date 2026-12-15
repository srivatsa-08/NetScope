# Teammate Task Specification — `netscope-engine` (Acer Nitro)

## 1. Ownership & Dependency Rules

- **Assigned Module:** `netscope-engine`
- **Assigned Services:** `com.netscope.api.service.NetworkService` and `com.netscope.api.service.SimulationService`
- **Permitted Files / Packages:**
  - `netscope-engine/src/main/java/com/netscope/engine/...` (`scheduler`, `queue`, etc.)
  - `netscope-engine/src/test/java/com/netscope/engine/...`
  - `netscope-engine/pom.xml` (only standard Java 21 / JUnit 5 test utilities if needed; **never** add JavaFX, `netscope-routing`, `netscope-storage`, or `netscope-ui`)
- **Do Not Modify:** `netscope-api` (frozen), `netscope-ui`, `netscope-routing`, `netscope-storage`, or `netscope-app` mocks (until Lead integrates via `ServiceRegistry`).

## 2. Exact Service Interface Signatures

### `com.netscope.api.service.NetworkService`
```java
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
    default boolean isMockImplementation() { return false; }
}
```

### `com.netscope.api.service.SimulationService`
```java
public interface SimulationService {
    @FunctionalInterface
    interface SimulationListener {
        void onSnapshotUpdated(SimulationSnapshot snapshot);
    }

    SimulationSnapshot getSnapshot();
    void start(NetworkTopology topology, SimulationConfig config);
    void pause();
    void resume();
    SimulationSnapshot step();
    void reset();
    void updateSpeed(double speedMultiplier);
    void failConnection(String connectionId);
    void restoreConnection(String connectionId);
    void addListener(SimulationListener listener);
    void removeListener(SimulationListener listener);
    default boolean isMockImplementation() { return false; }
}
```

## 3. Model & Validation Dependencies (`netscope-api`)

- Models: `NetworkTopology`, `Device`, `DeviceType`, `DeviceStatus`, `Connection`, `ConnectionStatus`, `Packet`, `PacketProtocol`, `PacketStatus`, `RoutingAlgorithm`, `RouteResult`, `SimulationConfig`, `SimulationEvent`, `SimulationEventType`, `SimulationSnapshot`, `SimulationState`.
- Validation & Exceptions: `NetworkValidator` (`validateDevice`, `validateNewConnection`, `validateSimulationConfig`, `validateTopologyIntegrity`), `ValidationException`, `TopologyException`, `SimulationException`.
- Reference Data: `SampleTopologies` (for default initial topology and tests).

## 4. Dependency Injection & Conflict Analysis

- **How `SimulationService` gets `RoutingService` without depending on `netscope-routing`:**
  Inject `NetworkService` and `RoutingService` (interfaces from `netscope-api`) into your engine constructor:
  ```java
  public EngineSimulationService(NetworkService networkService, RoutingService routingService)
  ```
- **Dependency Conflict Check:** None. `netscope-engine/pom.xml` depends solely on `netscope-api`. During unit testing inside `netscope-engine`, supply a local test double (anonymous/fake `RoutingService`) in `src/test/java/com/netscope/engine/`.
- **Shutdown Contract:** Implement `AutoCloseable` on your `SimulationService` and use daemon threads for any `ScheduledExecutorService` so `ServiceRegistry.close()` terminates timers cleanly on exit.

## 5. Implementation Requirements

1. **`NetworkService` Implementation:**
   - Synchronized/thread-safe topology state; reject `null` listeners.
   - Validate all device additions/updates and new connections via `NetworkValidator`.
   - Removing a device must cascade-remove all incident connections.
   - Bounded undo/redo history (e.g., 50 states); new mutations clear the redo stack.
   - Generate unique IDs, sequential names (`PC-01`, `RTR-01`), valid IPv4 addresses, and valid MAC addresses when `addDevice(type, name, x, y)` is called.
   - Return `false` from `isMockImplementation()`.
2. **`SimulationService` Implementation:**
   - Support discrete-tick lifecycle: `IDLE -> RUNNING -> PAUSED -> RUNNING -> COMPLETED` and `reset() -> IDLE`.
   - Enforce per-device `queueCapacity` (drop-tail when congested) and `processingDelayMs` (ms), link `latencyMs` (ms), `bandwidthMbps` (Mbps), `packetLossRate` (`[0.0, 1.0]`), and packet `ttl`.
   - Update `hopProgress` smoothly in `[0.0, 1.0]` so `netscope-ui` animates packet movement directly from `SimulationSnapshot.packets()`.
   - `failConnection(id)` / `restoreConnection(id)` must update connection status via `NetworkService.setConnectionStatus(...)`, emit `LINK_FAILED` / `LINK_RESTORED` events, and trigger dynamic rerouting or `PACKET_DROPPED` if no active path remains.
   - Emit `SimulationEvent` records (`PACKET_QUEUED`, `PACKET_TRANSMITTED`, `PACKET_HOPPED`, `PACKET_DELIVERED`, `PACKET_DROPPED`, `SIMULATION_STEPPED`, `SIMULATION_COMPLETED`) and set `mockData = false` in `SimulationSnapshot`.

## 6. Expected Edge Cases & Required Unit Tests

- Self-connection, duplicate connection, missing endpoint, invalid IPv4 -> throws `ValidationException` / `TopologyException`.
- Undo/redo across `addDevice`, `moveDevice`, `addConnection`, `removeDevice` (cascading links restored on undo).
- `step()` called while `IDLE` -> throws `SimulationException`.
- `start()` on empty topology or identical source/destination -> throws `ValidationException`.
- Unreachable destination at start -> packets drop cleanly at source with `dropReason` and simulation reaches `COMPLETED`.
- Mid-flight link failure (`failConnection`) -> reroutes around failure if alternate path exists, or drops packet cleanly if partitioned.
- `OFFLINE` or `MAINTENANCE` intermediate device -> traffic cannot traverse it.
- Queue overflow (when `packetCount > device.queueCapacity()`) and `ttl == 1` expiry over multi-hop paths.
- Clean `close()` / thread termination after simulation reset or shutdown.

## 7. Independent Build & Acceptance Criteria

```bash
mvn -pl netscope-api,netscope-engine test
mvn clean verify
```

**Accepted when:**
- All `netscope-engine` unit tests pass using only `netscope-api` and local test doubles.
- Zero `javafx.*` or `com.netscope.routing.*` imports exist in `netscope-engine`.
- Registered in `com.netscope.app.ServiceRegistry` with `isMockImplementation() == false`.
