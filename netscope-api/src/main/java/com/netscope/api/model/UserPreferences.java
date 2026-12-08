package com.netscope.api.model;

import java.util.Objects;

/**
 * Persisted or session-level UI and simulation preferences.
 */
public record UserPreferences(
        double animationSpeed,
        boolean gridVisible,
        boolean snapToGrid,
        int gridSize,
        String accentTheme,
        RoutingAlgorithm defaultAlgorithm,
        int defaultPacketSizeBytes,
        boolean showLinkLabels,
        boolean showPacketGlow,
        boolean autoFitOnTemplateLoad
) {
    public UserPreferences {
        if (!Double.isFinite(animationSpeed) || animationSpeed <= 0.0 || animationSpeed > 5.0) {
            throw new IllegalArgumentException("Animation speed must be finite and between 0.0 (exclusive) and 5.0");
        }
        if (gridSize < 12 || gridSize > 100) {
            throw new IllegalArgumentException("Grid size must be between 12 and 100");
        }
        if (defaultPacketSizeBytes < 64 || defaultPacketSizeBytes > 65535) {
            throw new IllegalArgumentException("Default packet size must be between 64 and 65535 bytes");
        }
        accentTheme = (accentTheme == null || accentTheme.isBlank()) ? "Cyan Pulse" : accentTheme;
        Objects.requireNonNull(defaultAlgorithm, "Default routing algorithm must not be null");
    }

    public static UserPreferences defaults() {
        return new UserPreferences(
                1.0,
                true,
                true,
                28,
                "Cyan Pulse",
                RoutingAlgorithm.DIJKSTRA,
                512,
                true,
                true,
                true
        );
    }
}
