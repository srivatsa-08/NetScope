# NetScope Integration Checklist

Use this checklist when replacing temporary mocks in `netscope-app` with production teammate implementations.

## 1. Pre-Integration Verification (Each Teammate)

- [ ] No modifications were made to `netscope-api` without Project Lead approval.
- [ ] Module `pom.xml` depends only on `netscope-api` (plus `junit-jupiter` in `test` scope).
- [ ] Zero imports from `javafx.*` or sibling teammate modules (`netscope-engine`, `netscope-routing`, `netscope-storage`).
- [ ] Every implemented service overrides `isMockImplementation()` to return `false`.
- [ ] Module passes `mvn -pl netscope-api,<your-module> test` cleanly with Java 21 release compatibility.
- [ ] No hardcoded machine paths, credentials, or generated snapshot files are staged in Git.

## 2. Wiring in `com.netscope.app.ServiceRegistry`

Update `ServiceRegistry.createWithMocks()` (or introduce `ServiceRegistry.createProduction()`) inside `netscope-app/src/main/java/com/netscope/app/ServiceRegistry.java`:

1. **Routing & Analytics (`netscope-routing`):**
   - Replace `new MockRoutingService()` with your `RoutingService` implementation.
   - Replace `new MockAnalyticsService()` with your `AnalyticsService` implementation.
2. **Engine (`netscope-engine`):**
   - Replace `new MockNetworkService()` with your `NetworkService` implementation.
   - Replace `new MockSimulationService(network, routing)` with your `SimulationService` implementation, passing `(network, routing)` via constructor injection.
3. **Storage & Templates (`netscope-storage`):**
   - Replace `new MockStorageService()` with your `StorageService` implementation (passing a local user-home snapshot directory).
   - Replace `new MockTopologyTemplateService()` with your `TopologyTemplateService` implementation.

## 3. Post-Integration Acceptance Checks

- [ ] Run `mvn clean verify` from the repository root — all modules compile under `--release 21` and all unit/integration tests pass.
- [ ] Run `mvn -o clean verify` — offline build passes.
- [ ] Run `mvn install -DskipTests` and `mvn javafx:run -pl netscope-app`.
- [ ] Confirm in the **Overview** view and top header badge that `PRODUCTION MODULES` / `INTEGRATED` status appears once all 6 services return `isMockImplementation() == false`.
- [ ] Verify end-to-end UI flows:
  - Add, drag, connect, undo/redo, and delete devices in **Network Workspace**.
  - Start, pause, resume, step, reset, and fail/restore links in **Packet Simulation**.
  - Compare BFS vs Dijkstra and unreachable states in **Routing Analysis**.
  - Verify live `LIVE_SIMULATION` provenance and charts in **Network Analytics**.
  - Save, load, delete, export JSON, and import JSON in **Topology Library**.
