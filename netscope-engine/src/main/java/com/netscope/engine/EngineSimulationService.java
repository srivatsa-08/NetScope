package com.netscope.engine;

import com.netscope.api.exception.SimulationException;
import com.netscope.api.exception.TopologyException;
import com.netscope.api.exception.ValidationException;
import com.netscope.api.model.Connection;
import com.netscope.api.model.ConnectionStatus;
import com.netscope.api.model.Device;
import com.netscope.api.model.NetworkTopology;
import com.netscope.api.model.Packet;
import com.netscope.api.model.PacketStatus;
import com.netscope.api.model.RouteComparison;
import com.netscope.api.model.RouteResult;
import com.netscope.api.model.RoutingAlgorithm;
import com.netscope.api.model.SimulationConfig;
import com.netscope.api.model.SimulationEvent;
import com.netscope.api.model.SimulationEventType;
import com.netscope.api.model.SimulationSnapshot;
import com.netscope.api.model.SimulationState;
import com.netscope.api.service.NetworkService;
import com.netscope.api.service.RoutingService;
import com.netscope.api.service.SimulationService;
import com.netscope.api.validation.NetworkValidator;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.PriorityQueue;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Discrete-event packet simulation engine implementing {@link SimulationService}.
 * <p>
 * Supports dependency-injected {@link NetworkService} and {@link RoutingService} so
 * simulations honor the configured {@link RoutingAlgorithm} (BFS or Dijkstra),
 * synchronize live link faults with topology state, and reroute packets around failures.
 */
public class EngineSimulationService implements SimulationService, AutoCloseable {

    private static final int MAX_RECENT_EVENTS = 200;
    private static final long BASE_TICK_INTERVAL_MS = 100L;

    private final NetworkService networkService;
    private final RoutingService routingService;
    private final Object lock = new Object();
    private final List<SimulationListener> listeners = new CopyOnWriteArrayList<>();
    private final Random random = new Random(42L);

    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "netscope-sim-engine");
        t.setDaemon(true);
        return t;
    });

    private ScheduledFuture<?> tickFuture;
    private SimulationState state = SimulationState.IDLE;
    private long currentTick = 0L;
    private NetworkTopology activeTopology;
    private SimulationConfig activeConfig;
    private double speedMultiplier = 1.0;

    private final List<Packet> packets = new ArrayList<>();
    private final List<SimulationEvent> recentEvents = new ArrayList<>();

    /**
     * Standalone constructor for isolated {@code netscope-engine} unit tests and console demo.
     */
    public EngineSimulationService() {
        this.networkService = null;
        this.routingService = new StandaloneRoutingAdapter();
    }

    /**
     * Production constructor injecting shared {@link NetworkService} and {@link RoutingService}.
     */
    public EngineSimulationService(NetworkService networkService, RoutingService routingService) {
        this.networkService = Objects.requireNonNull(networkService, "NetworkService must not be null");
        this.routingService = Objects.requireNonNull(routingService, "RoutingService must not be null");
        this.activeTopology = networkService.getTopology();
    }

    @Override
    public SimulationSnapshot getSnapshot() {
        synchronized (lock) {
            return buildSnapshotLocked();
        }
    }

    @Override
    public void start(NetworkTopology topology, SimulationConfig config) {
        NetworkTopology targetTopology = topology != null
                ? topology
                : (networkService != null ? networkService.getTopology() : null);
        NetworkValidator.validateSimulationConfig(targetTopology, config);
        validateRuntimeParameters(config);

        SimulationSnapshot snapshot;
        synchronized (lock) {
            stopRunnerLocked();
            this.activeTopology = targetTopology;
            this.activeConfig = config;
            this.speedMultiplier = config.speedMultiplier();
            this.currentTick = 0L;
            this.packets.clear();
            this.recentEvents.clear();
            this.state = SimulationState.RUNNING;

            RouteResult initialRouteResult = routingService.calculateRoute(
                    targetTopology,
                    config.sourceDeviceId(),
                    config.destinationDeviceId(),
                    config.algorithm()
            );
            List<String> initialRoute = initialRouteResult.reachable()
                    ? initialRouteResult.devicePath()
                    : List.of();

            for (int i = 0; i < config.packetCount(); i++) {
                String packetId = "pkt-" + (i + 1);
                Packet packet = new Packet(
                        packetId,
                        config.sourceDeviceId(),
                        config.destinationDeviceId(),
                        config.protocol(),
                        config.packetSizeBytes(),
                        config.ttl(),
                        1,
                        PacketStatus.QUEUED,
                        initialRoute,
                        0,
                        0.0,
                        0L,
                        0L,
                        0.0,
                        ""
                );
                packets.add(packet);
                recordEventLocked(SimulationEventType.PACKET_CREATED, packetId, config.sourceDeviceId(), null,
                        "Created packet " + packetId + " (" + config.protocol() + ", " + config.algorithm() + ")");
            }

            recordEventLocked(SimulationEventType.SIMULATION_STARTED, null, config.sourceDeviceId(), null,
                    "Simulation started (" + config.algorithm() + ", " + config.packetCount() + " packets)");
            scheduleRunnerLocked();
            snapshot = buildSnapshotLocked();
        }
        notifyListeners(snapshot);
    }

    @Override
    public void pause() {
        SimulationSnapshot snapshot;
        synchronized (lock) {
            if (state != SimulationState.RUNNING) {
                return;
            }
            stopRunnerLocked();
            state = SimulationState.PAUSED;
            recordEventLocked(SimulationEventType.SIMULATION_PAUSED, null, null, null, "Simulation paused");
            snapshot = buildSnapshotLocked();
        }
        notifyListeners(snapshot);
    }

    @Override
    public void resume() {
        SimulationSnapshot snapshot;
        synchronized (lock) {
            if (state != SimulationState.PAUSED) {
                return;
            }
            state = SimulationState.RUNNING;
            recordEventLocked(SimulationEventType.SIMULATION_RESUMED, null, null, null, "Simulation resumed");
            scheduleRunnerLocked();
            snapshot = buildSnapshotLocked();
        }
        notifyListeners(snapshot);
    }

    @Override
    public SimulationSnapshot step() {
        SimulationSnapshot snapshot;
        synchronized (lock) {
            if (state == SimulationState.IDLE || activeConfig == null || activeTopology == null) {
                throw new SimulationException("Start or configure a simulation before stepping.");
            }
            if (state == SimulationState.COMPLETED) {
                return buildSnapshotLocked();
            }
            if (state == SimulationState.RUNNING) {
                stopRunnerLocked();
                state = SimulationState.PAUSED;
            }
            advanceTickLocked();
            recordEventLocked(SimulationEventType.SIMULATION_STEPPED, null, null, null,
                    "Stepped to tick " + currentTick);
            snapshot = buildSnapshotLocked();
        }
        notifyListeners(snapshot);
        return snapshot;
    }

    @Override
    public void reset() {
        SimulationSnapshot snapshot;
        synchronized (lock) {
            stopRunnerLocked();
            state = SimulationState.IDLE;
            currentTick = 0L;
            packets.clear();
            recentEvents.clear();
            activeConfig = null;
            if (networkService != null) {
                activeTopology = networkService.getTopology();
            }
            recordEventLocked(SimulationEventType.SIMULATION_RESET, null, null, null, "Simulation reset");
            snapshot = buildSnapshotLocked();
        }
        notifyListeners(snapshot);
    }

    @Override
    public void updateSpeed(double speedMultiplier) {
        if (!Double.isFinite(speedMultiplier) || speedMultiplier <= 0.0 || speedMultiplier > 10.0) {
            throw new ValidationException("Speed multiplier must be finite and between 0.0 (exclusive) and 10.0.");
        }
        synchronized (lock) {
            this.speedMultiplier = speedMultiplier;
            if (activeConfig != null) {
                activeConfig = new SimulationConfig(
                        activeConfig.sourceDeviceId(),
                        activeConfig.destinationDeviceId(),
                        activeConfig.algorithm(),
                        activeConfig.protocol(),
                        activeConfig.packetSizeBytes(),
                        activeConfig.packetCount(),
                        activeConfig.ttl(),
                        speedMultiplier,
                        activeConfig.simulateLinkJitter()
                );
            }
            if (state == SimulationState.RUNNING) {
                stopRunnerLocked();
                scheduleRunnerLocked();
            }
        }
    }

    @Override
    public void failConnection(String connectionId) {
        if (connectionId == null || connectionId.isBlank()) {
            throw new ValidationException("Connection id must not be null or blank.");
        }
        SimulationSnapshot snapshot = null;
        if (networkService != null) {
            Connection existing = networkService.findConnection(connectionId)
                    .orElseThrow(() -> new TopologyException("Connection not found: " + connectionId));
            boolean transitioning = existing.status() != ConnectionStatus.DOWN;
            if (transitioning) {
                networkService.setConnectionStatus(connectionId, ConnectionStatus.DOWN);
            }
            synchronized (lock) {
                activeTopology = networkService.getTopology();
                if (transitioning) {
                    recordEventLocked(SimulationEventType.LINK_FAILED, null, null, connectionId,
                            "Link failed: " + connectionId);
                    snapshot = buildSnapshotLocked();
                }
            }
        } else {
            synchronized (lock) {
                if (activeTopology == null) {
                    throw new TopologyException("No active topology loaded for simulation.");
                }
                List<Connection> updated = new ArrayList<>(activeTopology.connections().size());
                boolean found = false;
                boolean changed = false;
                for (Connection c : activeTopology.connections()) {
                    if (c.id().equals(connectionId)) {
                        found = true;
                        if (c.status() != ConnectionStatus.DOWN) {
                            updated.add(c.withStatus(ConnectionStatus.DOWN));
                            changed = true;
                        } else {
                            updated.add(c);
                        }
                    } else {
                        updated.add(c);
                    }
                }
                if (!found) {
                    throw new TopologyException("Connection not found: " + connectionId);
                }
                if (changed) {
                    activeTopology = new NetworkTopology(
                            activeTopology.id(),
                            activeTopology.name(),
                            activeTopology.description(),
                            activeTopology.devices(),
                            updated,
                            Instant.now()
                    );
                    recordEventLocked(SimulationEventType.LINK_FAILED, null, null, connectionId,
                            "Link failed: " + connectionId);
                    snapshot = buildSnapshotLocked();
                }
            }
        }
        notifyListeners(snapshot);
    }

    @Override
    public void restoreConnection(String connectionId) {
        if (connectionId == null || connectionId.isBlank()) {
            throw new ValidationException("Connection id must not be null or blank.");
        }
        SimulationSnapshot snapshot = null;
        if (networkService != null) {
            Connection existing = networkService.findConnection(connectionId)
                    .orElseThrow(() -> new TopologyException("Connection not found: " + connectionId));
            boolean transitioning = existing.status() == ConnectionStatus.DOWN;
            if (transitioning) {
                networkService.setConnectionStatus(connectionId, ConnectionStatus.ACTIVE);
            }
            synchronized (lock) {
                activeTopology = networkService.getTopology();
                if (transitioning) {
                    recordEventLocked(SimulationEventType.LINK_RESTORED, null, null, connectionId,
                            "Link restored: " + connectionId);
                    snapshot = buildSnapshotLocked();
                }
            }
        } else {
            synchronized (lock) {
                if (activeTopology == null) {
                    throw new TopologyException("No active topology loaded for simulation.");
                }
                List<Connection> updated = new ArrayList<>(activeTopology.connections().size());
                boolean found = false;
                boolean changed = false;
                for (Connection c : activeTopology.connections()) {
                    if (c.id().equals(connectionId)) {
                        found = true;
                        if (c.status() == ConnectionStatus.DOWN) {
                            updated.add(c.withStatus(ConnectionStatus.ACTIVE));
                            changed = true;
                        } else {
                            updated.add(c);
                        }
                    } else {
                        updated.add(c);
                    }
                }
                if (!found) {
                    throw new TopologyException("Connection not found: " + connectionId);
                }
                if (changed) {
                    activeTopology = new NetworkTopology(
                            activeTopology.id(),
                            activeTopology.name(),
                            activeTopology.description(),
                            activeTopology.devices(),
                            updated,
                            Instant.now()
                    );
                    recordEventLocked(SimulationEventType.LINK_RESTORED, null, null, connectionId,
                            "Link restored: " + connectionId);
                    snapshot = buildSnapshotLocked();
                }
            }
        }
        notifyListeners(snapshot);
    }

    @Override
    public void addListener(SimulationListener listener) {
        if (listener != null) {
            listeners.add(listener);
        }
    }

    @Override
    public void removeListener(SimulationListener listener) {
        listeners.remove(listener);
    }

    @Override
    public boolean isMockImplementation() {
        return false;
    }

    @Override
    public void close() {
        synchronized (lock) {
            stopRunnerLocked();
        }
        scheduler.shutdownNow();
    }

    private void validateRuntimeParameters(SimulationConfig config) {
        if (config.packetCount() <= 0 || config.packetSizeBytes() <= 0 || config.ttl() <= 0) {
            throw new ValidationException("Packet count, packet size, and TTL must be positive integers.");
        }
        if (!Double.isFinite(config.speedMultiplier()) || config.speedMultiplier() <= 0.0 || config.speedMultiplier() > 10.0) {
            throw new ValidationException("Speed multiplier must be finite and between 0.0 (exclusive) and 10.0.");
        }
        if (config.algorithm() == null || config.protocol() == null) {
            throw new ValidationException("Routing algorithm and packet protocol must be selected.");
        }
    }

    private void notifyListeners(SimulationSnapshot snapshot) {
        if (snapshot == null) {
            return;
        }
        for (SimulationListener listener : listeners) {
            listener.onSnapshotUpdated(snapshot);
        }
    }

    private void scheduleRunnerLocked() {
        long intervalMs = Math.max(10L, Math.round(BASE_TICK_INTERVAL_MS / speedMultiplier));
        tickFuture = scheduler.scheduleAtFixedRate(this::onTick, intervalMs, intervalMs, TimeUnit.MILLISECONDS);
    }

    private void stopRunnerLocked() {
        if (tickFuture != null) {
            tickFuture.cancel(false);
            tickFuture = null;
        }
    }

    private void onTick() {
        SimulationSnapshot snapshot;
        synchronized (lock) {
            if (state != SimulationState.RUNNING) {
                return;
            }
            advanceTickLocked();
            snapshot = buildSnapshotLocked();
        }
        notifyListeners(snapshot);
    }

    private void advanceTickLocked() {
        if (networkService != null) {
            activeTopology = networkService.getTopology();
        }
        currentTick++;
        for (int i = 0; i < packets.size(); i++) {
            Packet pkt = packets.get(i);
            if (pkt.status() == PacketStatus.DELIVERED || pkt.status() == PacketStatus.DROPPED) {
                continue;
            }
            packets.set(i, processPacketLocked(pkt));
        }

        boolean allTerminal = packets.stream()
                .allMatch(p -> p.status() == PacketStatus.DELIVERED || p.status() == PacketStatus.DROPPED);
        if (allTerminal && !packets.isEmpty()) {
            state = SimulationState.COMPLETED;
            stopRunnerLocked();
            recordEventLocked(SimulationEventType.SIMULATION_COMPLETED, null, null, null,
                    "Simulation completed at tick " + currentTick);
        }
    }

    private Packet processPacketLocked(Packet pkt) {
        if (pkt.status() == PacketStatus.QUEUED) {
            return processQueuedPacketLocked(pkt);
        }
        return processInTransitPacketLocked(pkt);
    }

    private Packet processQueuedPacketLocked(Packet pkt) {
        if (pkt.currentDeviceId().equals(pkt.destinationDeviceId())) {
            recordEventLocked(SimulationEventType.PACKET_DELIVERED, pkt.id(), pkt.destinationDeviceId(), null,
                    "Packet " + pkt.id() + " delivered");
            return new Packet(
                    pkt.id(), pkt.sourceDeviceId(), pkt.destinationDeviceId(), pkt.protocol(),
                    pkt.sizeBytes(), pkt.ttl(), pkt.priority(), PacketStatus.DELIVERED,
                    pkt.routePath(), pkt.currentHopIndex(), 1.0, pkt.createdTick(), currentTick,
                    pkt.accumulatedLatencyMs(), ""
            );
        }

        Optional<Device> currentDevOpt = findDevice(activeTopology, pkt.currentDeviceId());
        if (currentDevOpt.isEmpty() || !currentDevOpt.get().canForwardTraffic()) {
            return dropPacketLocked(pkt, "Device offline or unavailable: " + pkt.currentDeviceId(), null);
        }

        if (pkt.ttl() <= 1) {
            return dropPacketLocked(pkt, "TTL expired at " + pkt.currentDeviceId(), null);
        }

        List<String> route = pkt.routePath();
        int hopIdx = pkt.currentHopIndex();
        boolean validCurrentPath = isRemainingPathValidLocked(route, hopIdx);
        Optional<Connection> linkOpt = validCurrentPath
                ? findActiveConnection(activeTopology, route.get(hopIdx), route.get(hopIdx + 1))
                : Optional.empty();

        if (linkOpt.isEmpty()) {
            RoutingAlgorithm algorithm = activeConfig != null ? activeConfig.algorithm() : RoutingAlgorithm.DIJKSTRA;
            RouteResult reroute = routingService.calculateRoute(
                    activeTopology,
                    pkt.currentDeviceId(),
                    pkt.destinationDeviceId(),
                    algorithm
            );
            if (!reroute.reachable() || reroute.devicePath().size() < 2) {
                return dropPacketLocked(pkt,
                        "No active route from " + pkt.currentDeviceId() + " to " + pkt.destinationDeviceId(), null);
            }
            route = reroute.devicePath();
            hopIdx = 0;
            linkOpt = findActiveConnection(activeTopology, route.get(0), route.get(1));
            if (linkOpt.isEmpty()) {
                return dropPacketLocked(pkt, "Link down on rerouted path", null);
            }
            recordEventLocked(SimulationEventType.PACKET_HOPPED, pkt.id(), pkt.currentDeviceId(), linkOpt.get().id(),
                    "Packet " + pkt.id() + " rerouted from " + pkt.currentDeviceId() + " via " + algorithm);
        }

        Connection link = linkOpt.get();
        recordEventLocked(SimulationEventType.PACKET_TRANSMITTED, pkt.id(), pkt.currentDeviceId(), link.id(),
                "Packet " + pkt.id() + " transmitted on " + link.id());

        return new Packet(
                pkt.id(), pkt.sourceDeviceId(), pkt.destinationDeviceId(), pkt.protocol(),
                pkt.sizeBytes(), pkt.ttl() - 1, pkt.priority(), PacketStatus.IN_TRANSIT,
                route, hopIdx, 0.0, pkt.createdTick(), currentTick,
                pkt.accumulatedLatencyMs(), ""
        );
    }

    private Packet processInTransitPacketLocked(Packet pkt) {
        String fromId = pkt.currentDeviceId();
        String toId = pkt.nextDeviceId();

        Optional<Device> fromDevOpt = findDevice(activeTopology, fromId);
        if (fromDevOpt.isEmpty() || !fromDevOpt.get().canForwardTraffic()) {
            return dropPacketLocked(pkt, "Source hop offline during transit: " + fromId, null);
        }

        Optional<Device> toDevOpt = findDevice(activeTopology, toId);
        Optional<Connection> linkOpt = findActiveConnection(activeTopology, fromId, toId);
        boolean nextHopHealthy = linkOpt.isPresent()
                && toDevOpt.isPresent()
                && toDevOpt.get().canForwardTraffic();

        if (!nextHopHealthy) {
            RoutingAlgorithm algorithm = activeConfig != null ? activeConfig.algorithm() : RoutingAlgorithm.DIJKSTRA;
            RouteResult reroute = routingService.calculateRoute(
                    activeTopology,
                    fromId,
                    pkt.destinationDeviceId(),
                    algorithm
            );
            if (!reroute.reachable() || reroute.devicePath().size() < 2) {
                return dropPacketLocked(pkt,
                        "Link failed during transit between " + fromId + " and " + toId + "; no alternative path",
                        null);
            }
            List<String> newRoute = reroute.devicePath();
            String reroutedNextId = newRoute.get(1);
            Optional<Connection> newLinkOpt = findActiveConnection(activeTopology, fromId, reroutedNextId);
            if (newLinkOpt.isEmpty()) {
                return dropPacketLocked(pkt, "Alternative link unavailable from " + fromId, null);
            }
            Connection newLink = newLinkOpt.get();
            recordEventLocked(SimulationEventType.PACKET_HOPPED, pkt.id(), fromId, newLink.id(),
                    "Packet " + pkt.id() + " rerouted from " + fromId + " to " + reroutedNextId + " via " + algorithm);
            Packet reroutedPacket = new Packet(
                    pkt.id(), pkt.sourceDeviceId(), pkt.destinationDeviceId(), pkt.protocol(),
                    pkt.sizeBytes(), pkt.ttl(), pkt.priority(), PacketStatus.IN_TRANSIT,
                    newRoute, 0, 0.0, pkt.createdTick(), currentTick,
                    pkt.accumulatedLatencyMs(), ""
            );
            return advanceAlongLinkLocked(reroutedPacket, fromDevOpt.get(), newLink, reroutedNextId);
        }

        return advanceAlongLinkLocked(pkt, fromDevOpt.get(), linkOpt.get(), toId);
    }

    private Packet advanceAlongLinkLocked(Packet pkt, Device fromDev, Connection link, String toId) {
        if (link.packetLossRate() > 0.0 && random.nextDouble() < link.packetLossRate()) {
            return dropPacketLocked(pkt, "Packet lost on link " + link.id(), link.id());
        }

        double jitterFactor = (activeConfig != null && activeConfig.simulateLinkJitter())
                ? (0.85 + random.nextDouble() * 0.30)
                : 1.0;
        double stepLatency = Math.max(1.0, (link.latencyMs() + fromDev.processingDelayMs()) * jitterFactor);
        double progressIncrement = Math.max(0.25, 10.0 / stepLatency);
        double nextProgress = Math.min(1.0, pkt.hopProgress() + progressIncrement);
        double actualIncrement = Math.max(0.0, nextProgress - pkt.hopProgress());
        double nextLatency = pkt.accumulatedLatencyMs() + (stepLatency * actualIncrement);

        if (nextProgress >= 1.0) {
            int nextHopIdx = pkt.currentHopIndex() + 1;
            if (nextHopIdx >= pkt.routePath().size() - 1) {
                recordEventLocked(SimulationEventType.PACKET_DELIVERED, pkt.id(), pkt.destinationDeviceId(), link.id(),
                        "Packet " + pkt.id() + " delivered to " + pkt.destinationDeviceId());
                return new Packet(
                        pkt.id(), pkt.sourceDeviceId(), pkt.destinationDeviceId(), pkt.protocol(),
                        pkt.sizeBytes(), pkt.ttl(), pkt.priority(), PacketStatus.DELIVERED,
                        pkt.routePath(), nextHopIdx, 1.0, pkt.createdTick(), currentTick,
                        nextLatency, ""
                );
            }
            recordEventLocked(SimulationEventType.PACKET_HOPPED, pkt.id(), toId, link.id(),
                    "Packet " + pkt.id() + " hopped to " + toId);
            return new Packet(
                    pkt.id(), pkt.sourceDeviceId(), pkt.destinationDeviceId(), pkt.protocol(),
                    pkt.sizeBytes(), pkt.ttl(), pkt.priority(), PacketStatus.QUEUED,
                    pkt.routePath(), nextHopIdx, 0.0, pkt.createdTick(), currentTick,
                    nextLatency, ""
            );
        }

        return new Packet(
                pkt.id(), pkt.sourceDeviceId(), pkt.destinationDeviceId(), pkt.protocol(),
                pkt.sizeBytes(), pkt.ttl(), pkt.priority(), PacketStatus.IN_TRANSIT,
                pkt.routePath(), pkt.currentHopIndex(), nextProgress, pkt.createdTick(), currentTick,
                nextLatency, ""
        );
    }

    private boolean isRemainingPathValidLocked(List<String> route, int hopIdx) {
        if (route == null || route.size() <= hopIdx + 1) {
            return false;
        }
        for (int i = hopIdx; i < route.size() - 1; i++) {
            String u = route.get(i);
            String v = route.get(i + 1);
            Optional<Device> vDev = findDevice(activeTopology, v);
            if (vDev.isEmpty() || !vDev.get().canForwardTraffic()) {
                return false;
            }
            if (findActiveConnection(activeTopology, u, v).isEmpty()) {
                return false;
            }
        }
        return true;
    }

    private Packet dropPacketLocked(Packet pkt, String reason, String connectionId) {
        recordEventLocked(SimulationEventType.PACKET_DROPPED, pkt.id(), pkt.currentDeviceId(), connectionId,
                "Packet " + pkt.id() + " dropped: " + reason);
        return new Packet(
                pkt.id(), pkt.sourceDeviceId(), pkt.destinationDeviceId(), pkt.protocol(),
                pkt.sizeBytes(), pkt.ttl(), pkt.priority(), PacketStatus.DROPPED,
                pkt.routePath(), pkt.currentHopIndex(), pkt.hopProgress(), pkt.createdTick(), currentTick,
                pkt.accumulatedLatencyMs(), reason
        );
    }

    private void recordEventLocked(SimulationEventType type, String packetId, String deviceId, String connectionId, String message) {
        if (recentEvents.size() >= MAX_RECENT_EVENTS) {
            recentEvents.remove(0);
        }
        recentEvents.add(new SimulationEvent(
                "evt-" + UUID.randomUUID().toString().substring(0, 8),
                currentTick,
                Instant.now(),
                type,
                packetId,
                deviceId,
                connectionId,
                message
        ));
    }

    private SimulationSnapshot buildSnapshotLocked() {
        int delivered = 0;
        int dropped = 0;
        int queued = 0;
        int inTransit = 0;
        double totalLatency = 0.0;
        long totalDeliveredBytes = 0L;

        for (Packet p : packets) {
            switch (p.status()) {
                case DELIVERED -> {
                    delivered++;
                    totalLatency += p.accumulatedLatencyMs();
                    totalDeliveredBytes += p.sizeBytes();
                }
                case DROPPED -> dropped++;
                case QUEUED -> queued++;
                case IN_TRANSIT -> inTransit++;
            }
        }

        double avgLatency = delivered > 0 ? totalLatency / delivered : 0.0;
        double elapsedSeconds = Math.max(0.1, currentTick * (BASE_TICK_INTERVAL_MS / 1000.0));
        double throughputMbps = (totalDeliveredBytes * 8.0) / (elapsedSeconds * 1_000_000.0);
        RoutingAlgorithm algo = activeConfig != null ? activeConfig.algorithm() : RoutingAlgorithm.DIJKSTRA;

        return new SimulationSnapshot(
                state,
                currentTick,
                algo,
                List.copyOf(packets),
                List.copyOf(recentEvents),
                delivered,
                dropped,
                queued,
                inTransit,
                avgLatency,
                throughputMbps,
                false
        );
    }

    private static Optional<Device> findDevice(NetworkTopology topology, String deviceId) {
        if (topology == null || deviceId == null) {
            return Optional.empty();
        }
        return topology.devices().stream().filter(d -> d.id().equals(deviceId)).findFirst();
    }

    private static Optional<Connection> findActiveConnection(NetworkTopology topology, String a, String b) {
        if (topology == null || a == null || b == null) {
            return Optional.empty();
        }
        return topology.connections().stream()
                .filter(c -> c.status() != ConnectionStatus.DOWN && c.connects(a, b))
                .findFirst();
    }

    /**
     * Fallback standalone routing adapter used only when {@link EngineSimulationService}
     * is instantiated without a {@link RoutingService} dependency in unit tests or CLI demos.
     */
    private static final class StandaloneRoutingAdapter implements RoutingService {

        @Override
        public RouteResult calculateRoute(
                NetworkTopology topology,
                String sourceDeviceId,
                String destinationDeviceId,
                RoutingAlgorithm algorithm
        ) {
            if (topology == null || sourceDeviceId == null || destinationDeviceId == null) {
                return RouteResult.unreachable(
                        algorithm != null ? algorithm : RoutingAlgorithm.DIJKSTRA,
                        sourceDeviceId != null ? sourceDeviceId : "",
                        destinationDeviceId != null ? destinationDeviceId : "",
                        "Topology or endpoints missing.");
            }
            if (sourceDeviceId.equals(destinationDeviceId)) {
                return new RouteResult(
                        algorithm,
                        sourceDeviceId,
                        destinationDeviceId,
                        true,
                        List.of(sourceDeviceId),
                        List.of(),
                        0,
                        0.0,
                        0.0,
                        "Same source and destination.",
                        Instant.now());
            }
            Map<String, Device> deviceMap = new HashMap<>();
            for (Device d : topology.devices()) {
                deviceMap.put(d.id(), d);
            }
            Device src = deviceMap.get(sourceDeviceId);
            Device dst = deviceMap.get(destinationDeviceId);
            if (src == null || dst == null || !src.canForwardTraffic() || !dst.canForwardTraffic()) {
                return RouteResult.unreachable(
                        algorithm,
                        sourceDeviceId,
                        destinationDeviceId,
                        "Source or destination device is offline or missing.");
            }

            return algorithm == RoutingAlgorithm.BFS
                    ? findBfsRoute(topology, deviceMap, sourceDeviceId, destinationDeviceId)
                    : findDijkstraRoute(topology, deviceMap, sourceDeviceId, destinationDeviceId);
        }

        @Override
        public RouteComparison compareRoutes(NetworkTopology topology, String sourceDeviceId, String destinationDeviceId) {
            RouteResult bfs = calculateRoute(topology, sourceDeviceId, destinationDeviceId, RoutingAlgorithm.BFS);
            RouteResult dijkstra = calculateRoute(topology, sourceDeviceId, destinationDeviceId, RoutingAlgorithm.DIJKSTRA);
            return new RouteComparison(
                    sourceDeviceId != null ? sourceDeviceId : "",
                    destinationDeviceId != null ? destinationDeviceId : "",
                    bfs,
                    dijkstra,
                    bfs.totalCost() - dijkstra.totalCost(),
                    dijkstra.hopCount() - bfs.hopCount(),
                    "Standalone comparison"
            );
        }

        private RouteResult findBfsRoute(
                NetworkTopology topology,
                Map<String, Device> deviceMap,
                String sourceId,
                String targetId
        ) {
            Deque<String> queue = new ArrayDeque<>();
            Set<String> visited = new HashSet<>();
            Map<String, String> prev = new HashMap<>();
            Map<String, Connection> prevConn = new HashMap<>();

            queue.add(sourceId);
            visited.add(sourceId);

            while (!queue.isEmpty()) {
                String u = queue.poll();
                if (u.equals(targetId)) {
                    break;
                }
                for (Connection c : topology.connections()) {
                    if (c.status() == ConnectionStatus.DOWN || !c.involves(u)) {
                        continue;
                    }
                    String v = c.otherEndpoint(u);
                    Device vDev = deviceMap.get(v);
                    if (vDev == null || !vDev.canForwardTraffic() || !visited.add(v)) {
                        continue;
                    }
                    prev.put(v, u);
                    prevConn.put(v, c);
                    queue.add(v);
                }
            }
            return buildRouteResult(RoutingAlgorithm.BFS, sourceId, targetId, prev, prevConn);
        }

        private RouteResult findDijkstraRoute(
                NetworkTopology topology,
                Map<String, Device> deviceMap,
                String sourceId,
                String targetId
        ) {
            Map<String, Double> dist = new HashMap<>();
            Map<String, String> prev = new HashMap<>();
            Map<String, Connection> prevConn = new HashMap<>();
            PriorityQueue<String> pq = new PriorityQueue<>(
                    Comparator.comparingDouble(id -> dist.getOrDefault(id, Double.POSITIVE_INFINITY)));

            dist.put(sourceId, 0.0);
            pq.add(sourceId);

            while (!pq.isEmpty()) {
                String u = pq.poll();
                if (u.equals(targetId)) {
                    break;
                }
                double dU = dist.getOrDefault(u, Double.POSITIVE_INFINITY);
                for (Connection c : topology.connections()) {
                    if (c.status() == ConnectionStatus.DOWN || !c.involves(u)) {
                        continue;
                    }
                    String v = c.otherEndpoint(u);
                    Device vDev = deviceMap.get(v);
                    if (vDev == null || !vDev.canForwardTraffic()) {
                        continue;
                    }
                    double alt = dU + c.effectiveCost();
                    if (alt < dist.getOrDefault(v, Double.POSITIVE_INFINITY)) {
                        dist.put(v, alt);
                        prev.put(v, u);
                        prevConn.put(v, c);
                        pq.remove(v);
                        pq.add(v);
                    }
                }
            }
            return buildRouteResult(RoutingAlgorithm.DIJKSTRA, sourceId, targetId, prev, prevConn);
        }

        private RouteResult buildRouteResult(
                RoutingAlgorithm algorithm,
                String sourceId,
                String targetId,
                Map<String, String> prev,
                Map<String, Connection> prevConn
        ) {
            if (!prev.containsKey(targetId)) {
                return RouteResult.unreachable(
                        algorithm,
                        sourceId,
                        targetId,
                        "No active path between " + sourceId + " and " + targetId + ".");
            }
            List<String> path = new ArrayList<>();
            List<String> connectionPath = new ArrayList<>();
            double totalCost = 0.0;
            double totalLatency = 0.0;
            for (String at = targetId; at != null; at = prev.get(at)) {
                path.add(at);
                Connection conn = prevConn.get(at);
                if (conn != null) {
                    connectionPath.add(conn.id());
                    totalCost += conn.effectiveCost();
                    totalLatency += conn.latencyMs();
                }
            }
            Collections.reverse(path);
            Collections.reverse(connectionPath);
            return new RouteResult(
                    algorithm,
                    sourceId,
                    targetId,
                    true,
                    List.copyOf(path),
                    List.copyOf(connectionPath),
                    Math.max(0, path.size() - 1),
                    totalCost,
                    totalLatency,
                    algorithm + " route computed (" + Math.max(0, path.size() - 1) + " hops)",
                    Instant.now()
            );
        }
    }
}
