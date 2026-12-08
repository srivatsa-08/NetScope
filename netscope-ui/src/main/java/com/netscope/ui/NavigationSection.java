package com.netscope.ui;

/**
 * Primary navigation sections of the NetScope desktop shell.
 */
public enum NavigationSection {
    OVERVIEW("Overview", "Studio summary & module readiness"),
    WORKSPACE("Network Workspace", "Interactive topology editor & inspector"),
    SIMULATION("Packet Simulation", "Discrete-tick packet animation & fault injection"),
    ROUTING("Routing Analysis", "BFS vs Dijkstra path calculation & comparison"),
    ANALYTICS("Network Analytics", "Telemetry charts & delivery statistics"),
    LIBRARY("Topology Library", "Starter architectures & saved snapshots"),
    SETTINGS("Settings", "Canvas, animation & theme preferences");

    private final String title;
    private final String subtitle;

    NavigationSection(String title, String subtitle) {
        this.title = title;
        this.subtitle = subtitle;
    }

    public String getTitle() {
        return title;
    }

    public String getSubtitle() {
        return subtitle;
    }
}
