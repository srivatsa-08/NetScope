package com.netscope.ui;

import com.netscope.api.model.RoutingAlgorithm;
import com.netscope.api.model.UserPreferences;
import com.netscope.ui.theme.NetScopeTheme;
import com.netscope.ui.theme.PreferencesStore;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class PreferencesStoreTest {

    @Test
    void updatesNotifyListenersAndResetRestoresDefaults() {
        PreferencesStore store = new PreferencesStore();
        AtomicInteger notifications = new AtomicInteger();
        store.addListener(p -> notifications.incrementAndGet());

        UserPreferences custom = new UserPreferences(
                2.0, false, false, 36, "Emerald Matrix",
                RoutingAlgorithm.BFS, 1024, false, false, false
        );
        store.update(custom);

        assertEquals(1, notifications.get());
        assertEquals("Emerald Matrix", store.get().accentTheme());
        assertEquals("#10B981", NetScopeTheme.accentHex(store.get().accentTheme()));
        assertFalse(store.get().gridVisible());

        store.resetToDefaults();
        assertEquals(2, notifications.get());
        assertTrue(store.get().gridVisible());
        assertEquals("Cyan Pulse", store.get().accentTheme());
        assertEquals(RoutingAlgorithm.DIJKSTRA, store.get().defaultAlgorithm());
    }
}
