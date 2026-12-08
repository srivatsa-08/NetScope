# Contributing to NetScope

## Development Workflow

1. Work exclusively inside your assigned module (`netscope-engine`, `netscope-routing`, or `netscope-storage`) unless coordinating an API change with the Project Lead.
2. Never add JavaFX dependencies to `netscope-api`, `netscope-engine`, `netscope-routing`, or `netscope-storage`.
3. Never use FXML, external CSS files, WebView, or non-Java languages.
4. Validate inputs using `com.netscope.api.validation.NetworkValidator` and throw `ValidationException`, `TopologyException`, or `SimulationException` on invalid states.
5. Keep UI-affecting callbacks thread-safe (do not mutate shared collections without synchronization or immutable snapshots).

## Verification Before Opening a Pull Request

```bash
mvn clean verify
mvn javafx:run -pl netscope-app
```

Ensure all unit tests pass and no machine-specific paths, secrets, or IDE-local artifacts are committed.
