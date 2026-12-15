# NetScope Project Context

## Core Architectural Rules

1. **Pure Java + JavaFX 21:** All UI layouts, custom vector icons (`SVGPath` / JavaFX `Shape`), animations, and inline styles live in Java inside `netscope-ui`. No FXML, CSS files, WebView, or web technologies.
2. **Strict Module Boundaries:**
   - `netscope-api` has **zero** dependencies on JavaFX or any other NetScope module.
   - `netscope-ui` depends **only** on `netscope-api` and JavaFX 21. It never imports mock classes or concrete teammate implementations.
   - `netscope-engine`, `netscope-routing`, and `netscope-storage` depend only on `netscope-api`.
   - `netscope-app` performs constructor-based dependency injection via `com.netscope.app.ServiceRegistry`.
3. **Mock Separation:** Temporary mock services live strictly inside `com.netscope.app.mock` and expose `isMockImplementation() == true` so the UI clearly distinguishes mock behavior and mock telemetry from production engine/routing/storage modules.
4. **Offline Local Simulation:** All packet flows, link failures, latency calculations, and storage operations run locally with no network sockets or external cloud calls.

## Current Integration State

- **Ready & Functional:** `netscope-api` contracts/models/samples, `netscope-ui` complete 7-section desktop studio, `netscope-app` wiring + deterministic mocks (`MockNetworkService`, `MockRoutingService`, `MockSimulationService`, `MockAnalyticsService`, `MockStorageService`, `MockTopologyTemplateService`).
- **Awaiting Teammate Implementation:** `netscope-engine`, `netscope-routing`, `netscope-storage` (skeleton packages and `pom.xml` ready).
