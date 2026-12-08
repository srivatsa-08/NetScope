package com.netscope.app;

import com.netscope.api.service.AnalyticsService;
import com.netscope.api.service.NetworkService;
import com.netscope.api.service.RoutingService;
import com.netscope.api.service.SimulationService;
import com.netscope.api.service.StorageService;
import com.netscope.api.service.TopologyTemplateService;
import com.netscope.app.mock.MockAnalyticsService;
import com.netscope.app.mock.MockNetworkService;
import com.netscope.app.mock.MockRoutingService;
import com.netscope.app.mock.MockSimulationService;
import com.netscope.app.mock.MockStorageService;
import com.netscope.app.mock.MockTopologyTemplateService;

import java.util.Objects;

/**
 * Central dependency wiring container for NetScope.
 * <p>
 * Teammate production modules (netscope-engine, netscope-routing, netscope-storage) plug in here
 * without changing any UI classes.
 */
public final class ServiceRegistry implements AutoCloseable {

    private final NetworkService networkService;
    private final RoutingService routingService;
    private final SimulationService simulationService;
    private final AnalyticsService analyticsService;
    private final StorageService storageService;
    private final TopologyTemplateService templateService;

    public ServiceRegistry(
            NetworkService networkService,
            RoutingService routingService,
            SimulationService simulationService,
            AnalyticsService analyticsService,
            StorageService storageService,
            TopologyTemplateService templateService
    ) {
        this.networkService = Objects.requireNonNull(networkService);
        this.routingService = Objects.requireNonNull(routingService);
        this.simulationService = Objects.requireNonNull(simulationService);
        this.analyticsService = Objects.requireNonNull(analyticsService);
        this.storageService = Objects.requireNonNull(storageService);
        this.templateService = Objects.requireNonNull(templateService);
    }

    public static ServiceRegistry createWithMocks() {
        // Swap MockNetworkService with netscope-engine implementation when ready:
        NetworkService network = new MockNetworkService();
        // Swap MockRoutingService with netscope-routing implementation when ready:
        RoutingService routing = new MockRoutingService();
        // Swap MockSimulationService with netscope-engine implementation (receives RoutingService via DI):
        SimulationService simulation = new MockSimulationService(network, routing);
        // Swap MockAnalyticsService with netscope-routing implementation when ready:
        AnalyticsService analytics = new MockAnalyticsService();
        // Swap MockStorageService with netscope-storage implementation when ready:
        StorageService storage = new MockStorageService();
        // Swap MockTopologyTemplateService with netscope-storage implementation when ready:
        TopologyTemplateService templates = new MockTopologyTemplateService();

        return new ServiceRegistry(network, routing, simulation, analytics, storage, templates);
    }

    public NetworkService networkService() {
        return networkService;
    }

    public RoutingService routingService() {
        return routingService;
    }

    public SimulationService simulationService() {
        return simulationService;
    }

    public AnalyticsService analyticsService() {
        return analyticsService;
    }

    public StorageService storageService() {
        return storageService;
    }

    public TopologyTemplateService templateService() {
        return templateService;
    }

    @Override
    public void close() {
        if (simulationService instanceof AutoCloseable closeable) {
            try {
                closeable.close();
            } catch (Exception ignored) {
            }
        }
    }
}
