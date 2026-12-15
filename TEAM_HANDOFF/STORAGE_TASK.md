# Teammate Task Specification — `netscope-storage` (Old Lenovo)

## 1. Ownership & Dependency Rules

- **Assigned Module:** `netscope-storage`
- **Assigned Services:** `com.netscope.api.service.StorageService` and `com.netscope.api.service.TopologyTemplateService`
- **Permitted Files / Packages:**
  - `netscope-storage/src/main/java/com/netscope/storage/...` (`json`, `snapshot`, `template`, etc.)
  - `netscope-storage/src/test/java/com/netscope/storage/...`
  - `netscope-storage/pom.xml` (only standard Java 21 / JUnit 5; **never** add JavaFX, `netscope-engine`, `netscope-routing`, or `netscope-ui`)
- **Do Not Modify:** `netscope-api` (frozen), `netscope-ui`, `netscope-engine`, `netscope-routing`, or `netscope-app` mocks.

## 2. Exact Service Interface Signatures

### `com.netscope.api.service.StorageService`
```java
public interface StorageService {
    SaveSlotInfo saveTopology(NetworkTopology topology, String slotName);
    NetworkSnapshot loadTopology(String slotId);
    List<SaveSlotInfo> listSavedTopologies();
    void deleteSavedTopology(String slotId);
    String exportTopologyJson(NetworkTopology topology);
    NetworkTopology importTopologyJson(String jsonPayload);
    default boolean isMockImplementation() { return false; }
}
```

### `com.netscope.api.service.TopologyTemplateService`
```java
public interface TopologyTemplateService {
    List<TopologyTemplate> getTemplates();
    Optional<TopologyTemplate> findTemplateById(String templateId);
    default boolean isMockImplementation() { return false; }
}
```

## 3. Model & Validation Dependencies (`netscope-api`)

- Models: `NetworkTopology`, `NetworkSnapshot`, `SaveSlotInfo`, `Device`, `DeviceType`, `DeviceStatus`, `Connection`, `ConnectionStatus`, `TopologyTemplate`, `TopologyCategory`, `RoutingAlgorithm`.
- Validation & Exceptions: `NetworkValidator.validateTopologyIntegrity(...)`, `ValidationException`, `TopologyException`.
- Reference Templates: `SampleTopologies.allTemplates()` in `com.netscope.api.sample`.

## 4. Dependency Rules & Conflict Analysis

- **Dependency Check:** Zero conflicts. Both `StorageService` and `TopologyTemplateService` depend exclusively on `netscope-api`.
- **Offline & Path Hygiene:** Keep local save directory configurable via constructor injection (`Path storageDirectory`), defaulting to a relative or user-home subdirectory (e.g., `Path.of(System.getProperty("user.home"), ".netscope", "snapshots")`), and never commit runtime `.netscope.json` files or machine-specific paths to Git. Unit tests must use JUnit `@TempDir`.

## 5. Implementation Requirements

1. **`StorageService` Implementation:**
   - Persist `NetworkSnapshot` envelopes to disk (UTF-8 JSON files inside the configured snapshot directory).
   - `saveTopology(topology, slotName)`: validate non-blank `slotName` (`ValidationException`), validate `topology` via `NetworkValidator.validateTopologyIntegrity(topology)`, generate collision-free `slotId`, write JSON atomically, and return `SaveSlotInfo`.
   - `loadTopology(slotId)` and `deleteSavedTopology(slotId)`: throw `TopologyException` if `slotId` is missing/unknown; reject path-traversal characters in `slotId`.
   - `listSavedTopologies()`: return slots sorted newest-first (`savedAt` descending), ignoring non-snapshot/corrupt metadata gracefully or reporting clearly.
   - `exportTopologyJson` / `importTopologyJson`: preserve all `Device` fields (including `notes`, coordinates, IP, subnet, MAC, queue capacity, processing delay) and all `Connection` fields; validate imported JSON structure and call `NetworkValidator.validateTopologyIntegrity(topology)`. Throw `ValidationException` on empty, truncated, or malformed JSON or invalid enum values.
2. **`TopologyTemplateService` Implementation:**
   - Serve the built-in `SampleTopologies.allTemplates()` (`Enterprise Office Network`, `Star Topology`, `Ring Topology`, `Full-Mesh Core`, `Linear Bus Backbone`) and optionally load custom user-saved templates from local storage.
   - Return `false` from `isMockImplementation()`.

## 6. Expected Edge Cases & Required Unit Tests

- Blank/null `slotName` -> throws `ValidationException`.
- Rapid successive `saveTopology` calls in the same millisecond -> distinct `slotId`s, no overwrite.
- `loadTopology` / `deleteSavedTopology` with unknown ID or `../` path traversal -> throws `TopologyException` / `ValidationException`.
- `exportTopologyJson` -> `importTopologyJson` roundtrip preserves devices (including `notes` and escaped quotes), connections, and coordinates.
- Malformed JSON (`"{bad"`, missing `"devices"` or `"connections"`, unknown `DeviceType`, invalid IPv4, duplicate link) -> throws `ValidationException` or `TopologyException`.
- `TopologyTemplateService.getTemplates()` returns all 5 templates and `findTemplateById("tpl-office")` / unknown ID behaves cleanly.

## 7. Independent Build & Acceptance Criteria

```bash
mvn -pl netscope-api,netscope-storage test
mvn clean verify
```

**Accepted when:**
- All `netscope-storage` tests pass using `@TempDir` without polluting the workspace.
- Zero `javafx.*` imports exist in `netscope-storage`.
- `isMockImplementation()` returns `false` and `ServiceRegistry` wires both services cleanly.
