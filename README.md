# NetScope — Interactive Network Simulation Studio

NetScope is a multi-module Java 21 / JavaFX 21 desktop application for designing network topologies, analyzing routing paths (BFS and Dijkstra), simulating local packet flows with fault injection and rerouting, inspecting live telemetry, and saving/loading JSON snapshots locally.

## Technology Stack

- **Language & Bytecode Target:** Java 21 (`maven.compiler.release = 21`)
- **UI Framework:** JavaFX 21 (`21.0.5`), 100% programmatic Java layouts and inline Java styling (no FXML, no external CSS, no WebView/HTML/JS)
- **Build System:** Apache Maven multi-module reactor
- **Testing:** JUnit 5

## Module Architecture & Production Wiring

All six production service contracts are wired in [`ServiceRegistry.createProduction()`](netscope-app/src/main/java/com/netscope/app/ServiceRegistry.java) and launched by [`NetScopeApplication`](netscope-app/src/main/java/com/netscope/app/NetScopeApplication.java). Temporary mocks in `com.netscope.app.mock` remain isolated in `netscope-app` strictly for isolated unit testing (`ServiceRegistry.createWithMocks()`).

| Module | Owner | Production Services & Responsibility |
| --- | --- | --- |
| `netscope-api` | Project Lead | JavaFX-free domain models, validation rules (`NetworkValidator`), sample topologies, and frozen service contracts |
| `netscope-ui` | Project Lead | Programmatic JavaFX 21 desktop shell, interactive canvas workspace, packet simulation view, routing comparison, analytics charts, topology library, settings |
| `netscope-app` | Project Lead | Application launcher, `ServiceRegistry` production dependency wiring, end-to-end integration tests, and isolated mock test doubles |
| `netscope-engine` | Acer Nitro teammate | Topology state & undo/redo (`EngineNetworkService` -> `NetworkService`) and discrete-event packet simulation with DI routing & rerouting (`EngineSimulationService` -> `SimulationService`) |
| `netscope-routing` | Lenovo LOQ teammate | BFS minimum-hop & Dijkstra minimum-cost routing (`NetScopeRoutingService` -> `RoutingService`) and simulation analytics (`NetScopeAnalyticsService` -> `AnalyticsService`) |
| `netscope-storage` | Old Lenovo teammate | Atomic UTF-8 JSON snapshot persistence under `~/.netscope/snapshots` & JSON import/export (`FileStorageService` -> `StorageService`) and template catalog (`DefaultTopologyTemplateService` -> `TopologyTemplateService`) |

## Build & Launch Commands

```bash
# Clean compile, run all unit and integration tests across all modules
mvn clean verify

# Offline verification and local reactor install (after dependencies are cached)
mvn -o clean verify
mvn -o install -DskipTests

# Launch the desktop JavaFX application with production services
mvn javafx:run -pl netscope-app

# Offline launch after initial Maven install
mvn -o javafx:run -pl netscope-app
```

## Implemented Features

- **Interactive Network Workspace:** Grid canvas, drag-and-drop or toolbar placement for Computers, Routers, Switches, and Servers, auto-generated unique device names/IPs/MACs when omitted, draggable nodes, live link updates, duplicate undirected connection rejection, device inspector edits, zoom/pan/fit/reset-view, and 50-level undo/redo.
- **Packet Simulation Engine:** Configurable source/destination, protocol (`ICMP`, `TCP`, `UDP`, `HTTP`), packet size, TTL, packet count, simulation speed (`0.25x`–`10x`), start/pause/resume/step/reset controls, live connection failure/restoration synced with `NetworkService`, automatic rerouting around intermediate link/device failures, and animated packet movement with `QUEUED`, `IN_TRANSIT`, `DELIVERED`, and `DROPPED` states.
- **Routing Analysis:** Side-by-side BFS (minimum hops) vs Dijkstra (minimum weighted cost) calculation, visual path highlighting, hop/cost comparison, and explicit unreachable-destination handling.
- **Network Analytics Dashboard:** Live device/connection counts, delivery rate, packet loss percentage, average/peak latency, throughput charts, and `DataProvenance` indicators distinguishing idle topology metrics from `LIVE_SIMULATION` telemetry.
- **Topology Library & Persistence:** Built-in Star, Ring, Mesh, Bus, and Enterprise Office templates (`SampleTopologies`), persistent snapshot save/list/load/delete (`~/.netscope/snapshots/*.netscope.json`), and strict JSON import/export with validation errors.
- **Settings:** Theme palette selection, grid toggle, default simulation speed/TTL/packet defaults persisted via Java `Preferences`.

## Reproducible Demonstration Workflow

1. **Launch:** Run `mvn -o javafx:run -pl netscope-app` (opens on the Enterprise Office default topology).
2. **Routing Comparison (BFS vs Dijkstra):** Open **Routing Analysis**, select `PC-1` as source and `App Server` as destination, and run comparison to observe BFS (fewer hops) vs Dijkstra (lower weighted fiber cost).
3. **Custom Topology Editing:** Open **Network Workspace**, drag a new **Router** and **Computer** onto the canvas, link them interactively, verify duplicate links between the same pair are rejected, and test **Undo** (`Ctrl+Z`) / **Redo** (`Ctrl+Y`).
4. **Live Packet Simulation & Mid-Flight Rerouting:** Open **Packet Simulation**, configure a multi-path route (`PC-1` -> `App Server`), click **Start**, then fail an active primary link (`c-5` or a primary router link) while packets are in transit. Observe link status syncing to the workspace canvas and packets rerouting via the backup path.
5. **Unreachable Destination & Analytics:** Toggle the destination device `OFFLINE` in the inspector, re-run simulation to confirm packets drop cleanly (`0%` delivery), and open **Network Analytics** to confirm `LIVE_SIMULATION` metrics and `100%` loss reporting.
6. **Persistence Across Restarts & Templates:** Save the customized topology snapshot in **Network Workspace** / **Topology Library**, load a built-in template (e.g., **Ring**), export/import JSON, restart NetScope, and reload the saved snapshot from disk.

## Known Limitations

- **GUI Automation Scope:** Automated Maven JUnit suites verify domain validation, engine/routing/storage unit behavior, full 6-service production integration, JavaFX widget instantiation (`PreferencesStoreTest`, `UiComponentContractTest`), and clean application startup; full interactive mouse drag/drop and visual layout checks at `1366x768` and `1920x1080` require manual walkthrough in the running desktop window.
- **Local Single-Host Simulation:** All packet flows, IPs, and snapshots are simulated locally with no real OS sockets or multi-user concurrent file locking across separate running processes.
- **Transient Simulation Config Across Topology Reloads:** Loading a completely different topology snapshot resets/invalidates stale packet animation coordinates from an earlier topology, requiring a fresh simulation **Start**.

## Documentation Index

- [PROJECT_CONTEXT.md](PROJECT_CONTEXT.md) — Architecture constraints, dependency rules, and integration context
- [API_CONTRACTS.md](API_CONTRACTS.md) — Shared models, service interfaces, validation rules, and event semantics
- [TEAM_OWNERSHIP.md](TEAM_OWNERSHIP.md) — Module ownership and integration boundaries
- [CONTRIBUTING.md](CONTRIBUTING.md) — Branching, coding rules, and verification workflow
