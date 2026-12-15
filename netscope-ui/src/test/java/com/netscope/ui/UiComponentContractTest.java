package com.netscope.ui;

import com.netscope.api.model.DeviceStatus;
import com.netscope.api.model.DeviceType;
import com.netscope.api.service.AnalyticsService;
import com.netscope.api.service.NetworkService;
import com.netscope.api.service.RoutingService;
import com.netscope.api.service.SimulationService;
import com.netscope.api.service.StorageService;
import com.netscope.api.service.TopologyTemplateService;
import com.netscope.ui.components.DeviceIconFactory;
import com.netscope.ui.theme.PreferencesStore;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.paint.Color;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class UiComponentContractTest {

    @Test
    void deviceIconFactoryBuildsDistinctShapesForAllDeviceTypesAndStatuses() {
        Node brand = DeviceIconFactory.createBrandLogo(32, "#22D3EE");
        assertInstanceOf(Group.class, brand);
        assertFalse(((Group) brand).getChildren().isEmpty());

        for (DeviceType type : DeviceType.values()) {
            Node icon = DeviceIconFactory.createDeviceIcon(type, 30, "#22D3EE");
            assertInstanceOf(Group.class, icon);
            assertFalse(((Group) icon).getChildren().isEmpty(), "Icon should have vector shapes for " + type);
        }

        Set<Color> resolved = java.util.Arrays.stream(DeviceStatus.values())
                .map(DeviceIconFactory::statusColor)
                .collect(java.util.stream.Collectors.toSet());
        assertEquals(DeviceStatus.values().length, resolved.size());
    }

    @Test
    void allSevenNavigationSectionsHaveMetadata() {
        assertEquals(7, NavigationSection.values().length);
        for (NavigationSection section : NavigationSection.values()) {
            assertNotNull(section.getTitle());
            assertFalse(section.getTitle().isBlank());
            assertNotNull(section.getSubtitle());
            assertFalse(section.getSubtitle().isBlank());
        }
    }

    @Test
    void netScopeContextWiresAllSixContractsAndCallbacks() {
        NetworkService net = proxy(NetworkService.class);
        RoutingService routing = proxy(RoutingService.class);
        SimulationService sim = proxy(SimulationService.class);
        AnalyticsService analytics = proxy(AnalyticsService.class);
        StorageService storage = proxy(StorageService.class);
        TopologyTemplateService templates = proxy(TopologyTemplateService.class);
        PreferencesStore prefs = new PreferencesStore();

        AtomicReference<NavigationSection> navigated = new AtomicReference<>();
        AtomicReference<String> toasted = new AtomicReference<>();
        AtomicReference<String> status = new AtomicReference<>();

        NetScopeContext ctx = new NetScopeContext(
                net, routing, sim, analytics, storage, templates, prefs,
                navigated::set,
                (msg, type) -> toasted.set(type.name() + ":" + msg),
                status::set
        );

        assertSame(net, ctx.network());
        assertSame(routing, ctx.routing());
        assertSame(sim, ctx.simulation());
        assertSame(analytics, ctx.analytics());
        assertSame(storage, ctx.storage());
        assertSame(templates, ctx.templates());
        assertSame(prefs, ctx.preferences());

        ctx.navigateTo(NavigationSection.ROUTING);
        ctx.showToast("Saved", NetScopeContext.ToastType.SUCCESS);
        ctx.setStatus("Ready");

        assertEquals(NavigationSection.ROUTING, navigated.get());
        assertEquals("SUCCESS:Saved", toasted.get());
        assertEquals("Ready", status.get());
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> iface) {
        return (T) Proxy.newProxyInstance(
                iface.getClassLoader(),
                new Class<?>[]{iface},
                (p, m, a) -> null
        );
    }
}
