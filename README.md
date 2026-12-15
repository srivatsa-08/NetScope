# NetScope — Interactive Network Simulation Studio

NetScope is a multi-module Java 21 / JavaFX 21 desktop application for designing network topologies, analyzing routing paths (BFS and Dijkstra), simulating local packet flows with fault injection, and inspecting network telemetry.

## Technology Stack

- **Language & Bytecode Target:** Java 21 (`maven.compiler.release = 21`)
- **UI Framework:** JavaFX 21 (`21.0.5`), 100% programmatic Java layouts and inline Java styling (no FXML, no external CSS, no WebView/HTML/JS)
- **Build System:** Apache Maven multi-module reactor
- **Testing:** JUnit 5

## Module Architecture

| Module | Owner | Responsibility |
| --- | --- | --- |
| `netscope-api` | Project Lead | JavaFX-free domain models, validation rules, sample topologies, and service contracts |
| `netscope-ui` | Project Lead | Programmatic JavaFX 21 desktop shell, interactive canvas, simulation, routing, analytics, library, settings |
| `netscope-app` | Project Lead | Application launcher, `ServiceRegistry` dependency wiring, and clearly isolated mock implementations |
| `netscope-engine` | Acer Nitro teammate | Discrete-event packet simulation engine (`SimulationService`, `AnalyticsService`) |
| `netscope-routing` | Lenovo LOQ teammate | Graph routing algorithms (`RoutingService` — BFS and Dijkstra) |
| `netscope-storage` | Old Lenovo teammate | Topology snapshot persistence and JSON import/export (`StorageService`) |

## Build & Run

```bash
# Build all modules, run unit tests, and install reactor artifacts locally
mvn clean verify
mvn install -DskipTests

# Launch the desktop application (also works offline with -o after initial install)
mvn javafx:run -pl netscope-app
```

## Documentation Index

- [PROJECT_CONTEXT.md](PROJECT_CONTEXT.md) — Architecture constraints, dependency rules, and current integration status
- [API_CONTRACTS.md](API_CONTRACTS.md) — Shared models, service interfaces, validation rules, and event semantics
- [TEAM_OWNERSHIP.md](TEAM_OWNERSHIP.md) — Module ownership and integration checklist
- [CONTRIBUTING.md](CONTRIBUTING.md) — Branching, coding rules, and verification workflow
