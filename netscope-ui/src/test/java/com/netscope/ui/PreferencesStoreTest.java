package com.netscope.ui;

import com.netscope.api.model.RoutingAlgorithm;
import com.netscope.api.model.UserPreferences;
import com.netscope.ui.theme.NetScopeTheme;
import com.netscope.ui.theme.PreferencesStore;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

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

    @Test
    void removeListenerStopsNotificationsAndRejectsNull() {
        PreferencesStore store = new PreferencesStore();
        AtomicInteger count = new AtomicInteger();
        Consumer<UserPreferences> listener = p -> count.incrementAndGet();

        assertThrows(NullPointerException.class, () -> store.addListener(null));
        assertThrows(NullPointerException.class, () -> store.update(null));

        store.addListener(listener);
        store.update(UserPreferences.defaults());
        assertEquals(1, count.get());

        store.removeListener(listener);
        store.update(UserPreferences.defaults());
        assertEquals(1, count.get());
    }

    @Test
    void accentThemesResolveToDistinctHexColors() {
        String cyan = NetScopeTheme.accentHex("Cyan Pulse");
        String cobalt = NetScopeTheme.accentHex("Cobalt Electric");
        String emerald = NetScopeTheme.accentHex("Emerald Matrix");
        String amber = NetScopeTheme.accentHex("Amber Telemetry");

        assertNotEquals(cyan, cobalt);
        assertNotEquals(cyan, emerald);
        assertNotEquals(cyan, amber);
        assertTrue(cyan.startsWith("#") && cobalt.startsWith("#"));
    }
}
