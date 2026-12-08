package com.netscope.api.model;

import java.time.Instant;
import java.util.Objects;

/**
 * Metadata summary for a persisted topology snapshot.
 */
public record SaveSlotInfo(
        String id,
        String name,
        Instant savedAt,
        int deviceCount,
        int connectionCount,
        String format,
        String storageLocation
) {
    public SaveSlotInfo {
        Objects.requireNonNull(id, "Save slot id must not be null");
        Objects.requireNonNull(name, "Save slot name must not be null");
        savedAt = savedAt == null ? Instant.now() : savedAt;
        format = format == null ? "JSON" : format;
        storageLocation = storageLocation == null ? "" : storageLocation;
    }
}
