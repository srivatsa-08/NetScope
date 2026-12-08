package com.netscope.api.model;

/**
 * Simulated transport or application protocol carried by a packet.
 */
public enum PacketProtocol {
    ICMP("ICMP Ping"),
    TCP("TCP Stream"),
    UDP("UDP Datagram"),
    HTTP("HTTP Request"),
    DNS("DNS Query");

    private final String displayName;

    PacketProtocol(String displayName) {
        this.displayName = displayName;
    }

    public String getDisplayName() {
        return displayName;
    }
}
