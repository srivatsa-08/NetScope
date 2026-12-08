package com.netscope.api.model;

/**
 * Path-finding algorithm options exposed in Routing Analysis and Packet Simulation.
 */
public enum RoutingAlgorithm {
    BFS("Breadth-First Search", "Minimizes hop count across active links"),
    DIJKSTRA("Dijkstra Shortest Path", "Minimizes weighted path cost and simulated latency");

    private final String displayName;
    private final String description;

    RoutingAlgorithm(String displayName, String description) {
        this.displayName = displayName;
        this.description = description;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getDescription() {
        return description;
    }
}
