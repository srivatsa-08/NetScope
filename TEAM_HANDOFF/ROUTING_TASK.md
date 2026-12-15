# Teammate Task Specification — `netscope-routing` (Lenovo LOQ)

## 1. Ownership & Dependency Rules

- **Assigned Module:** `netscope-routing`
- **Assigned Services:** `com.netscope.api.service.RoutingService` and `com.netscope.api.service.AnalyticsService`
- **Permitted Files / Packages:**
  - `netscope-routing/src/main/java/com/netscope/routing/...` (`bfs`, `dijkstra`, `graph`, etc.)
  - `netscope-routing/src/test/java/com/netscope/routing/...`
  - `netscope-routing/pom.xml` (only standard Java 21 / JUnit 5 test dependencies; **never** add JavaFX, `netscope-engine`, `netscope-storage`, or `netscope-ui`)
- **Do Not Modify:** `netscope-api` (frozen), `netscope-ui`, `netscope-engine`, `netscope-storage`, or `netscope-app` mocks.

## 2. Exact Service Interface Signatures

### `com.netscope.api.service.RoutingService`
```java
public interface RoutingService {
    RouteResult calculateRoute(
            NetworkTopology topology,
            String sourceDeviceId,
            String destinationDeviceId,
            RoutingAlgorithm algorithm
    );

    RouteComparison compareRoutes(
            NetworkTopology topology,
            String sourceDeviceId,
            String destinationDeviceId
    );

    default boolean isMockImplementation() {
        return false;
    }
}
```

### `com.netscope.api.service.AnalyticsService`
```java
public interface AnalyticsService {
    AnalyticsReport generateReport(
            NetworkTopology topology,
            SimulationSnapshot simulationSnapshot
    );

    default boolean isMockImplementation() {
        return false;
    }
}
```

## 3. Model & Validation Dependencies (`netscope-api`)

- Routing Models: `NetworkTopology`, `Device`, `DeviceStatus`, `Connection`, `ConnectionStatus`, `RoutingAlgorithm` (`BFS`, `DIJKSTRA`), `RouteResult`, `RouteComparison`.
- Analytics Models: `SimulationSnapshot`, `SimulationEvent`, `Packet`, `PacketStatus`, `AnalyticsReport`, `TimelineMetric`, `DataProvenance` (`LIVE_SIMULATION`, `MOCK_DATA`, `HYBRID`), `DeviceType`.
- Sample Topologies: `SampleTopologies` (for tests).

## 4. Dependency Rules & Conflict Analysis

- **Analytics Isolation:** `AnalyticsService` MUST consume only `NetworkTopology` and `SimulationSnapshot` (which already includes `List<Packet>` and `List<SimulationEvent>`) from `netscope-api`. Do **not** depend on `netscope-engine`.
- **Conflict / Edge Note:** `SimulationSnapshot.recentEvents()` is bounded by the engine (e.g., last 120 events), while `SimulationSnapshot.packets()` and aggregate counters (`deliveredCount`, `droppedCount`, `averageLatencyMs`, `throughputMbps`) reflect the active simulation run. Compute delivery/loss/latency totals from `SimulationSnapshot` fields and `packets()`, and bucket `timeline` metrics cleanly across ticks without assuming `recentEvents()` holds the entire history of huge runs.

## 5. Implementation Requirements

1. **`RoutingService` Implementation:**
   - Treat links as undirected (`Connection.connects`, `Connection.otherEndpoint`).
   - Ignore links with `ConnectionStatus.DOWN`.
   - Ignore devices where `!device.canForwardTraffic()` (`OFFLINE` or `MAINTENANCE`), including source and destination.
   - **BFS (`RoutingAlgorithm.BFS`):** Find minimum-hop path (ties broken deterministically, e.g., by device ID order). Accumulate `totalCost` using `Connection.effectiveCost()` and `estimatedLatencyMs` using `Connection.latencyMs() + device.processingDelayMs()`.
   - **Dijkstra (`RoutingAlgorithm.DIJKSTRA`):** Minimize total `Connection.effectiveCost()` (`ACTIVE = cost`, `DEGRADED = cost * 2.5`, `DOWN = +Infinity`).
   - Never return `null`; return `RouteResult.unreachable(...)` with a diagnostic reason when source/dest is missing, offline, or partitioned.
   - `compareRoutes(...)` computes both BFS and Dijkstra and populates `costDifference = bfs.totalCost() - dijkstra.totalCost()`, `hopDifference = dijkstra.hopCount() - bfs.hopCount()`, and a concise `recommendation`.
2. **`AnalyticsService` Implementation:**
   - Compute live counts from `NetworkTopology` (`totalDevices`, `onlineDevices`, `totalConnections`, `activeConnections`, `downConnections`, `deviceTypeCounts`).
   - When `simulationSnapshot == null` or `simulationSnapshot.packets().isEmpty()`, return `DataProvenance.MOCK_DATA` (or zero traffic with explicit `sourceDescription` stating no simulation has run yet—never mislabel mock baseline numbers as `LIVE_SIMULATION`).
   - When `simulationSnapshot.packets()` is non-empty:
     - Set `DataProvenance.LIVE_SIMULATION` if `!simulationSnapshot.mockData()`, or `DataProvenance.HYBRID` if `simulationSnapshot.mockData()`.
     - Compute `packetDeliveryRatePercent`, `packetLossPercent`, `averageLatencyMs`, `peakLatencyMs`, `throughputMbps`, and non-empty `List<TimelineMetric>` buckets for the JavaFX charts.

## 6. Expected Edge Cases & Required Unit Tests

- Empty topology or `null` topology / missing device IDs -> returns `RouteResult.unreachable(...)` cleanly.
- Source equals destination -> reachable with `hopCount == 0`, `totalCost == 0.0`, `devicePath = [sourceId]`.
- `SampleTopologies.officeNetwork()` (`pc-1` to `srv-1`) -> verifies BFS chooses fewer hops (`c-5` MPLS backup) while Dijkstra chooses lower weighted cost via 10G fiber (`c-6`, `c-10`).
- Degraded links (`ConnectionStatus.DEGRADED` applying 2.5x cost penalty) -> Dijkstra switches path when degraded weight exceeds alternate path.
- `OFFLINE` / `MAINTENANCE` intermediate router or `DOWN` bridge link -> reroutes or returns `unreachable`.
- `AnalyticsService` with `SimulationSnapshot.idle(...)` vs completed simulation vs partial/dropped packets (division-by-zero protection when `delivered + dropped == 0`).

## 7. Independent Build & Acceptance Criteria

```bash
mvn -pl netscope-api,netscope-routing test
mvn clean verify
```

**Accepted when:**
- All `netscope-routing` JUnit 5 tests pass independently without `netscope-engine`.
- Zero `javafx.*` or `com.netscope.engine.*` imports exist in `netscope-routing`.
- `isMockImplementation()` returns `false` on both implementations when registered in `ServiceRegistry`.
