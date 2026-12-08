package com.netscope.ui;

import com.netscope.api.service.AnalyticsService;
import com.netscope.api.service.NetworkService;
import com.netscope.api.service.RoutingService;
import com.netscope.api.service.SimulationService;
import com.netscope.api.service.StorageService;
import com.netscope.api.service.TopologyTemplateService;
import com.netscope.ui.theme.PreferencesStore;

import java.util.Objects;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * UI dependency container holding only netscope-api interfaces and UI shell callbacks.
 */
public final class NetScopeContext {

    public enum ToastType {
        INFO, SUCCESS, WARNING, ERROR
    }

    private final NetworkService networkService;
    private final RoutingService routingService;
    private final SimulationService simulationService;
    private final AnalyticsService analyticsService;
    private final StorageService storageService;
    private final TopologyTemplateService templateService;
    private final PreferencesStore preferencesStore;
    private final Consumer<NavigationSection> navigator;
    private final BiConsumer<String, ToastType> toastHandler;
    private final Consumer<String> statusHandler;

    public NetScopeContext(
            NetworkService networkService,
            RoutingService routingService,
            SimulationService simulationService,
            AnalyticsService analyticsService,
            StorageService storageService,
            TopologyTemplateService templateService,
            PreferencesStore preferencesStore,
            Consumer<NavigationSection> navigator,
            BiConsumer<String, ToastType> toastHandler,
            Consumer<String> statusHandler
    ) {
        this.networkService = Objects.requireNonNull(networkService);
        this.routingService = Objects.requireNonNull(routingService);
        this.simulationService = Objects.requireNonNull(simulationService);
        this.analyticsService = Objects.requireNonNull(analyticsService);
        this.storageService = Objects.requireNonNull(storageService);
        this.templateService = Objects.requireNonNull(templateService);
        this.preferencesStore = Objects.requireNonNull(preferencesStore);
        this.navigator = Objects.requireNonNull(navigator);
        this.toastHandler = Objects.requireNonNull(toastHandler);
        this.statusHandler = Objects.requireNonNull(statusHandler);
    }

    public NetworkService network() {
        return networkService;
    }

    public RoutingService routing() {
        return routingService;
    }

    public SimulationService simulation() {
        return simulationService;
    }

    public AnalyticsService analytics() {
        return analyticsService;
    }

    public StorageService storage() {
        return storageService;
    }

    public TopologyTemplateService templates() {
        return templateService;
    }

    public PreferencesStore preferences() {
        return preferencesStore;
    }

    public void navigateTo(NavigationSection section) {
        navigator.accept(section);
    }

    public void showToast(String message, ToastType type) {
        toastHandler.accept(message, type);
    }

    public void setStatus(String message) {
        statusHandler.accept(message);
    }
}
