package com.netscope.ui.theme;

import com.netscope.api.model.RoutingAlgorithm;
import com.netscope.api.model.UserPreferences;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.prefs.Preferences;

/**
 * Observable store for NetScope UI and simulation preferences.
 * Supports optional local persistence via {@link java.util.prefs.Preferences}.
 */
public final class PreferencesStore {

    private static final String KEY_SPEED = "animationSpeed";
    private static final String KEY_GRID_VISIBLE = "gridVisible";
    private static final String KEY_SNAP_TO_GRID = "snapToGrid";
    private static final String KEY_GRID_SIZE = "gridSize";
    private static final String KEY_THEME = "accentTheme";
    private static final String KEY_ALGORITHM = "defaultAlgorithm";
    private static final String KEY_PACKET_SIZE = "defaultPacketSizeBytes";
    private static final String KEY_LINK_LABELS = "showLinkLabels";
    private static final String KEY_PACKET_GLOW = "showPacketGlow";
    private static final String KEY_AUTO_FIT = "autoFitOnTemplateLoad";

    private final boolean persistent;
    private final Preferences backingPrefs;
    private volatile UserPreferences current;
    private final List<Consumer<UserPreferences>> listeners = new CopyOnWriteArrayList<>();

    public PreferencesStore() {
        this(false);
    }

    private PreferencesStore(boolean persistent) {
        this.persistent = persistent;
        Preferences node = null;
        if (persistent) {
            try {
                node = Preferences.userNodeForPackage(PreferencesStore.class).node("netscope-studio");
            } catch (SecurityException ignored) {
                node = null;
            }
        }
        this.backingPrefs = node;
        this.current = loadInitial();
    }

    public static PreferencesStore createPersistent() {
        return new PreferencesStore(true);
    }

    public UserPreferences get() {
        return current;
    }

    public void update(UserPreferences updated) {
        Objects.requireNonNull(updated, "Preferences must not be null");
        this.current = updated;
        saveToBackingStore(updated);
        for (Consumer<UserPreferences> listener : listeners) {
            listener.accept(updated);
        }
    }

    public void resetToDefaults() {
        update(UserPreferences.defaults());
    }

    public void addListener(Consumer<UserPreferences> listener) {
        listeners.add(Objects.requireNonNull(listener, "Preference listener must not be null"));
    }

    public void removeListener(Consumer<UserPreferences> listener) {
        listeners.remove(listener);
    }

    private UserPreferences loadInitial() {
        UserPreferences defaults = UserPreferences.defaults();
        if (!persistent || backingPrefs == null) {
            return defaults;
        }
        try {
            double speed = backingPrefs.getDouble(KEY_SPEED, defaults.animationSpeed());
            boolean gridVisible = backingPrefs.getBoolean(KEY_GRID_VISIBLE, defaults.gridVisible());
            boolean snap = backingPrefs.getBoolean(KEY_SNAP_TO_GRID, defaults.snapToGrid());
            int gridSize = backingPrefs.getInt(KEY_GRID_SIZE, defaults.gridSize());
            String theme = backingPrefs.get(KEY_THEME, defaults.accentTheme());
            RoutingAlgorithm alg = RoutingAlgorithm.valueOf(
                    backingPrefs.get(KEY_ALGORITHM, defaults.defaultAlgorithm().name()));
            int packetSize = backingPrefs.getInt(KEY_PACKET_SIZE, defaults.defaultPacketSizeBytes());
            boolean linkLabels = backingPrefs.getBoolean(KEY_LINK_LABELS, defaults.showLinkLabels());
            boolean packetGlow = backingPrefs.getBoolean(KEY_PACKET_GLOW, defaults.showPacketGlow());
            boolean autoFit = backingPrefs.getBoolean(KEY_AUTO_FIT, defaults.autoFitOnTemplateLoad());
            return new UserPreferences(speed, gridVisible, snap, gridSize, theme, alg, packetSize, linkLabels, packetGlow, autoFit);
        } catch (RuntimeException ex) {
            return defaults;
        }
    }

    private void saveToBackingStore(UserPreferences prefs) {
        if (!persistent || backingPrefs == null) {
            return;
        }
        try {
            backingPrefs.putDouble(KEY_SPEED, prefs.animationSpeed());
            backingPrefs.putBoolean(KEY_GRID_VISIBLE, prefs.gridVisible());
            backingPrefs.putBoolean(KEY_SNAP_TO_GRID, prefs.snapToGrid());
            backingPrefs.putInt(KEY_GRID_SIZE, prefs.gridSize());
            backingPrefs.put(KEY_THEME, prefs.accentTheme());
            backingPrefs.put(KEY_ALGORITHM, prefs.defaultAlgorithm().name());
            backingPrefs.putInt(KEY_PACKET_SIZE, prefs.defaultPacketSizeBytes());
            backingPrefs.putBoolean(KEY_LINK_LABELS, prefs.showLinkLabels());
            backingPrefs.putBoolean(KEY_PACKET_GLOW, prefs.showPacketGlow());
            backingPrefs.putBoolean(KEY_AUTO_FIT, prefs.autoFitOnTemplateLoad());
            backingPrefs.flush();
        } catch (Exception ignored) {
        }
    }
}
