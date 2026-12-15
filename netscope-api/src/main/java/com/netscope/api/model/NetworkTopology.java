package com.netscope.api.model;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Immutable snapshot of the complete network graph (nodes and links).
 */
public record NetworkTopology(
        String id,
        String name,
        String description,
        List<Device> devices,
        List<Connection> connections,
        Instant lastModified
) {
    public NetworkTopology {
        Objects.requireNonNull(id, "Topology id must not be null");
        Objects.requireNonNull(name, "Topology name must not be null");
        description = description == null ? "" : description;
        devices = devices == null ? List.of() : List.copyOf(devices);
        connections = connections == null ? List.of() : List.copyOf(connections);
        lastModified = lastModified == null ? Instant.now() : lastModified;
    }

    public static NetworkTopology empty(String id, String name) {
        return new NetworkTopology(id, name, "", List.of(), List.of(), Instant.now());
    }
}
