package com.netscope.api.model;

/**
 * Lifecycle state of a simulated packet.
 */
public enum PacketStatus {
    QUEUED("Queued"),
    IN_TRANSIT("In Transit"),
    DELIVERED("Delivered"),
    DROPPED("Dropped");

    private final String label;

    PacketStatus(String label) {
        this.label = label;
    }

    public String getLabel() {
        return label;
    }
}
