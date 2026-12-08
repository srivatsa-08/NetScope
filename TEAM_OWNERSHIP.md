# Team Ownership & Integration Guide

## Module & Service Assignments

- **Project Lead**
  - `netscope-api`: Frozen shared domain models, exceptions, `NetworkValidator`, `SampleTopologies`, and the 6 service interfaces.
  - `netscope-ui`: Complete programmatic JavaFX 21 desktop UI (`com.netscope.ui.*`).
  - `netscope-app`: Application launcher, `ServiceRegistry` DI wiring, and isolated mocks (`com.netscope.app.mock.*`).
- **Acer Nitro Teammate (`netscope-engine`)**
  - Implements `NetworkService` and `SimulationService` under `com.netscope.engine`.
  - Receives `RoutingService` via constructor injection from `netscope-api` (zero dependency on `netscope-routing`).
- **Lenovo LOQ Teammate (`netscope-routing`)**
  - Implements `RoutingService` and `AnalyticsService` under `com.netscope.routing`.
  - `AnalyticsService` consumes `NetworkTopology` and `SimulationSnapshot` / `SimulationEvent` from `netscope-api` (zero dependency on `netscope-engine`).
- **Old Lenovo Teammate (`netscope-storage`)**
  - Implements `StorageService` and `TopologyTemplateService` under `com.netscope.storage`.

## Detailed Task Specifications

See the `TEAM_HANDOFF/` folder:
- [TEAM_HANDOFF/ENGINE_TASK.md](TEAM_HANDOFF/ENGINE_TASK.md)
- [TEAM_HANDOFF/ROUTING_TASK.md](TEAM_HANDOFF/ROUTING_TASK.md)
- [TEAM_HANDOFF/STORAGE_TASK.md](TEAM_HANDOFF/STORAGE_TASK.md)
- [TEAM_HANDOFF/INTEGRATION_CHECKLIST.md](TEAM_HANDOFF/INTEGRATION_CHECKLIST.md)
