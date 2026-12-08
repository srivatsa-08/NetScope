package com.netscope.ui.theme;

import com.netscope.api.model.UserPreferences;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Observable session store for NetScope UI and simulation preferences.
 */
public final class PreferencesStore {

    private UserPreferences current = UserPreferences.defaults();
    private final List<Consumer<UserPreferences>> listeners = new CopyOnWriteArrayList<>();

    public UserPreferences get() {
        return current;
    }

    public void update(UserPreferences updated) {
        this.current = updated;
        for (Consumer<UserPreferences> listener : listeners) {
            listener.accept(updated);
        }
    }

    public void resetToDefaults() {
        update(UserPreferences.defaults());
    }

    public void addListener(Consumer<UserPreferences> listener) {
        listeners.add(listener);
    }

    public void removeListener(Consumer<UserPreferences> listener) {
        listeners.remove(listener);
    }
}
