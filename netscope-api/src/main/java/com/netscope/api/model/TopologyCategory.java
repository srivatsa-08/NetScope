package com.netscope.api.model;

/**
 * Classification for built-in and saved topology templates.
 */
public enum TopologyCategory {
    CLASSIC("Classic Topologies"),
    ENTERPRISE("Enterprise Architectures"),
    BENCHMARK("Routing Benchmarks"),
    CUSTOM("Custom Templates");

    private final String label;

    TopologyCategory(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
