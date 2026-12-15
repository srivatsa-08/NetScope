# NetScope API Contracts (`netscope-api`)

All shared types reside under `com.netscope.api` and are independent of JavaFX.

## 1. Core Domain Models (`com.netscope.api.model`)

- `Device(id, name, type, status, ipAddress, subnetMask, macAddress, x, y, queueCapacity, processingDelayMs, notes)`
  - `DeviceType`: `COMPUTER`, `ROUTER`, `SWITCH`, `SERVER`
  - `DeviceStatus`: `ONLINE`, `OFFLINE`, `CONGESTED`, `MAINTENANCE` (only `ONLINE` and `CONGESTED` forward traffic)
- `Connection(id, sourceDeviceId, targetDeviceId, label, bandwidthMbps, latencyMs, packetLossRate, cost, status)`
  - Undirected link; `sourceDeviceId != targetDeviceId`; `packetLossRate` in `[0.0, 1.0]`; `cost > 0`.
  - `ConnectionStatus`: `ACTIVE`, `DOWN` (`effectiveCost() == +Infinity`), `DEGRADED` (`effectiveCost() == cost * 2.5`).
- `Packet(id, sourceDeviceId, destinationDeviceId, protocol, sizeBytes, ttl, priority, status, routePath, currentHopIndex, hopProgress, createdTick, updatedTick, accumulatedLatencyMs, dropReason)`
  - `PacketStatus`: `QUEUED`, `IN_TRANSIT`, `DELIVERED`, `DROPPED`
- `RouteResult` & `RouteComparison`: Outputs of `BFS` (min hops) and `DIJKSTRA` (min weighted cost), with `reachable == false` when no active path exists.
- `SimulationConfig`, `SimulationSnapshot`, `SimulationEvent`: Discrete-tick simulation state (`IDLE`, `RUNNING`, `PAUSED`, `COMPLETED`) and event stream.
- `AnalyticsReport` & `TimelineMetric`: Aggregated counts, rates, latency, and explicit `DataProvenance` (`LIVE_SIMULATION`, `MOCK_DATA`, `HYBRID`).
- `NetworkTopology`, `NetworkSnapshot`, `SaveSlotInfo`, `TopologyTemplate`, `UserPreferences`.

## 2. Service Interfaces (`com.netscope.api.service`)

| Interface | Assigned Module | Key Methods & Semantics |
| --- | --- | --- |
| `NetworkService` | Acer Nitro (`netscope-engine`) | Active topology CRUD, `moveDevice`, `setConnectionStatus`, `undo`/`redo`, `addTopologyListener`, `isMockImplementation()`. |
| `RoutingService` | Lenovo LOQ (`netscope-routing`) | `calculateRoute(topology, src, dst, algorithm)`, `compareRoutes(topology, src, dst)`. Must ignore `DOWN` links and `OFFLINE`/`MAINTENANCE` intermediate nodes; return `RouteResult.unreachable(...)` rather than `null`. |
| `SimulationService` | Acer Nitro (`netscope-engine`) | `start`, `pause`, `resume`, `step`, `reset`, `updateSpeed`, `failConnection`, `restoreConnection`, `addListener`. Receives `RoutingService` via DI. Listeners may fire on worker threads; UI wraps updates in `Platform.runLater`. |
| `AnalyticsService` | Lenovo LOQ (`netscope-routing`) | `generateReport(topology, snapshot)`. Consumes shared `NetworkTopology` and `SimulationSnapshot`/`SimulationEvent` without depending on `netscope-engine`. Must set `DataProvenance` accurately. |
| `StorageService` | Old Lenovo (`netscope-storage`) | `saveTopology`, `loadTopology`, `listSavedTopologies`, `deleteSavedTopology`, `exportTopologyJson`, `importTopologyJson`. Must validate imported topologies via `NetworkValidator`. |
| `TopologyTemplateService` | Old Lenovo (`netscope-storage`) | `getTemplates()`, `findTemplateById(id)`, `isMockImplementation()`. Serves classic/enterprise starter templates and optional custom templates. |

## 3. Validation Rules (`com.netscope.api.validation.NetworkValidator`)

- Device names: 1–36 non-blank characters; finite coordinates; valid IPv4 address and subnet mask.
- Connections: non-self, both endpoints present in topology, no duplicate undirected link between the same pair.
- Simulation config: non-empty topology, distinct source and destination devices present in topology, packet size `64..65535`, packet count `1..500`, TTL `1..255`.
