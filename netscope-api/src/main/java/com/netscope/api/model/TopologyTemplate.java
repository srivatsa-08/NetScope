package com.netscope.api.model;

import java.util.Objects;

/**
 * Reusable starter topology displayed in the Topology Library.
 */
public record TopologyTemplate(
        String id,
        String name,
        TopologyCategory category,
        String summary,
        int deviceCount,
        int connectionCount,
        RoutingAlgorithm recommendedAlgorithm,
        NetworkTopology topology
) {
    public TopologyTemplate {
        Objects.requireNonNull(id, "Template id must not be null");
        Objects.requireNonNull(name, "Template name must not be null");
        Objects.requireNonNull(category, "Template category must not be null");
        Objects.requireNonNull(recommendedAlgorithm, "Recommended algorithm must not be null");
        Objects.requireNonNull(topology, "Topology must not be null");
        summary = summary == null ? "" : summary;
    }
}
