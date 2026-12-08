package com.netscope.api.model;

import java.time.Instant;
import java.util.Objects;

/**
 * Persistable network snapshot envelope used by netscope-storage.
 */
public record NetworkSnapshot(
        String snapshotId,
        NetworkTopology topology,
        Instant createdAt,
        String author,
        String schemaVersion,
        String notes
) {
    public NetworkSnapshot {
        Objects.requireNonNull(snapshotId, "Snapshot id must not be null");
        Objects.requireNonNull(topology, "Topology must not be null");
        createdAt = createdAt == null ? Instant.now() : createdAt;
        author = author == null ? "NetScope User" : author;
        schemaVersion = schemaVersion == null ? "1.0" : schemaVersion;
        notes = notes == null ? "" : notes;
    }
}
