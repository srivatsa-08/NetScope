package com.netscope.app.mock;

import com.netscope.api.exception.SimulationException;
import com.netscope.api.model.Connection;
import com.netscope.api.model.ConnectionStatus;
import com.netscope.api.model.Device;
import com.netscope.api.model.NetworkTopology;
import com.netscope.api.model.Packet;
import com.netscope.api.model.PacketStatus;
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
import java.util.Deque;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Random;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Temporary mock SimulationService used until netscope-engine (Acer Nitro teammate) is integrated.
 * Provides smooth discrete-tick packet transit, link failure handling, and event streaming.
 */
public class MockSimulationService implements SimulationService, AutoCloseable {

    private static final int MAX_RECENT_EVENTS = 120;
    private static final double BASE_HOP_STEP = 0.25;

    private final NetworkService networkService;
    private final RoutingService routingService;
    private final List<SimulationListener> listeners = new CopyOnWriteArrayList<>();
    private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "netscope-mock-sim");
        t.setDaemon(true);
        return t;
    });
    private final AtomicLong eventSeq = new AtomicLong(1);
    private final Random random = new Random(42L);

    private ScheduledFuture<?> loopTask;
    private SimulationState state = SimulationState.IDLE;
    private long currentTick = 0L;
    private SimulationConfig activeConfig;
    private NetworkTopology simulationTopology;
    private final List<Packet> packets = new ArrayList<>();
    private final Deque<SimulationEvent> events = new ArrayDeque<>();
    private int spawnedCount = 0;

    public MockSimulationService(NetworkService networkService, RoutingService routingService) {
        this.networkService = networkService;
        this.routingService = routingService;
    }

    @Override
    public synchronized SimulationSnapshot getSnapshot() {
        return buildSnapshot();
    }

    @Override
    public synchronized void start(NetworkTopology topology, SimulationConfig config) {
        NetworkTopology targetTopology = topology != null ? topology : networkService.getTopology();
        NetworkValidator.validateSimulationConfig(targetTopology, config);
        stopLoop();

        this.simulationTopology = targetTopology;
        this.activeConfig = config;
        this.currentTick = 0L;
        this.packets.clear();
        this.events.clear();
        this.spawnedCount = 0;
        this.state = SimulationState.RUNNING;

        recordEvent(SimulationEventType.SIMULATION_STARTED, null, config.sourceDeviceId(), null,
                String.format("[Mock Engine] Simulation started (%s, %d packet%s, %d B, %s).",
                        config.protocol().name(), config.packetCount(), config.packetCount() == 1 ? "" : "s",
                        config.packetSizeBytes(), config.algorithm().name()));

        spawnNextPacket();
        startLoop();
        notifyListeners();
    }

    @Override
    public synchronized void pause() {
        if (state != SimulationState.RUNNING) {
            return;
        }
        stopLoop();
        state = SimulationState.PAUSED;
        recordEvent(SimulationEventType.SIMULATION_PAUSED, null, null, null,
                "[Mock Engine] Simulation paused at tick " + currentTick + ".");
        notifyListeners();
    }

    @Override
    public synchronized void resume() {
        if (state != SimulationState.PAUSED) {
            return;
        }
        state = SimulationState.RUNNING;
        recordEvent(SimulationEventType.SIMULATION_RESUMED, null, null, null,
                "[Mock Engine] Simulation resumed at tick " + currentTick + ".");
        startLoop();
        notifyListeners();
    }

    @Override
    public synchronized SimulationSnapshot step() {
        if (state == SimulationState.IDLE || activeConfig == null) {
            throw new SimulationException("Start or configure a simulation before stepping.");
        }
        if (state == SimulationState.COMPLETED) {
            return buildSnapshot();
        }
        if (state == SimulationState.RUNNING) {
            stopLoop();
            state = SimulationState.PAUSED;
        }
        recordEvent(SimulationEventType.SIMULATION_STEPPED, null, null, null,
                "[Mock Engine] Stepped simulation to tick " + (currentTick + 1) + ".");
        advanceTick();
        SimulationSnapshot snap = buildSnapshot();
        notifyListeners();
        return snap;
    }

    @Override
    public synchronized void reset() {
        stopLoop();
        state = SimulationState.IDLE;
        currentTick = 0L;
        packets.clear();
        events.clear();
        spawnedCount = 0;
        activeConfig = null;
        recordEvent(SimulationEventType.SIMULATION_RESET, null, null, null,
                "[Mock Engine] Simulation workspace reset.");
        notifyListeners();
    }

    @Override
    public synchronized void updateSpeed(double speedMultiplier) {
        if (speedMultiplier <= 0.0 || speedMultiplier > 10.0) {
            return;
        }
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
            if (state == SimulationState.RUNNING) {
                stopLoop();
                startLoop();
            }
        }
    }

    @Override
    public synchronized void failConnection(String connectionId) {
        networkService.setConnectionStatus(connectionId, ConnectionStatus.DOWN);
        simulationTopology = networkService.getTopology();
        recordEvent(SimulationEventType.LINK_FAILED, null, null, connectionId,
                "[Mock Engine] Link " + connectionId + " marked DOWN.");
        notifyListeners();
    }

    @Override
    public synchronized void restoreConnection(String connectionId) {
        networkService.setConnectionStatus(connectionId, ConnectionStatus.ACTIVE);
        simulationTopology = networkService.getTopology();
        recordEvent(SimulationEventType.LINK_RESTORED, null, null, connectionId,
                "[Mock Engine] Link " + connectionId + " restored ACTIVE.");
        notifyListeners();
    }

    @Override
    public void addListener(SimulationListener listener) {
        listeners.add(Objects.requireNonNull(listener, "Simulation listener must not be null"));
    }

    @Override
    public void removeListener(SimulationListener listener) {
        listeners.remove(listener);
    }

    @Override
    public boolean isMockImplementation() {
        return true;
    }

    @Override
    public void close() {
        stopLoop();
        executor.shutdownNow();
    }

    private void startLoop() {
        double speed = activeConfig != null ? activeConfig.speedMultiplier() : 1.0;
        long periodMs = Math.max(35L, Math.round(90.0 / speed));
        loopTask = executor.scheduleAtFixedRate(() -> {
            SimulationSnapshot snap;
            synchronized (this) {
                if (state != SimulationState.RUNNING) {
                    return;
                }
                advanceTick();
                snap = buildSnapshot();
            }
            notifyListeners(snap);
        }, periodMs, periodMs, TimeUnit.MILLISECONDS);
    }

    private void stopLoop() {
        if (loopTask != null) {
            loopTask.cancel(false);
            loopTask = null;
        }
    }

    private void advanceTick() {
        currentTick++;
        // Always refresh topology so live link edits/failures take effect immediately
        simulationTopology = networkService.getTopology();

        if (activeConfig != null && spawnedCount < activeConfig.packetCount() && currentTick % 4 == 0) {
            spawnNextPacket();
        }

        boolean anyActive = false;
        for (int i = 0; i < packets.size(); i++) {
            Packet p = packets.get(i);
            if (p.status() == PacketStatus.DELIVERED || p.status() == PacketStatus.DROPPED) {
                continue;
            }
            Packet updated = advancePacket(p);
            packets.set(i, updated);
            if (updated.status() == PacketStatus.QUEUED || updated.status() == PacketStatus.IN_TRANSIT) {
                anyActive = true;
            }
        }

        if (!anyActive && activeConfig != null && spawnedCount >= activeConfig.packetCount()) {
            state = SimulationState.COMPLETED;
            stopLoop();
            recordEvent(SimulationEventType.SIMULATION_COMPLETED, null, null, null,
                    "[Mock Engine] Simulation completed at tick " + currentTick + ".");
        }
    }

    private void spawnNextPacket() {
        spawnedCount++;
        String packetId = "PKT-" + String.format("%03d", spawnedCount);
        RouteResult route = routingService.calculateRoute(
                simulationTopology,
                activeConfig.sourceDeviceId(),
                activeConfig.destinationDeviceId(),
                activeConfig.algorithm()
        );

        if (!route.reachable() || route.devicePath().size() < 2) {
            Packet dropped = new Packet(
                    packetId,
                    activeConfig.sourceDeviceId(),
                    activeConfig.destinationDeviceId(),
                    activeConfig.protocol(),
                    activeConfig.packetSizeBytes(),
                    activeConfig.ttl(),
                    1,
                    PacketStatus.DROPPED,
                    List.of(activeConfig.sourceDeviceId()),
                    0,
                    0.0,
                    currentTick,
                    currentTick,
                    0.0,
                    route.summary()
            );
            packets.add(dropped);
            recordEvent(SimulationEventType.PACKET_DROPPED, packetId, activeConfig.sourceDeviceId(), null,
                    packetId + " dropped at source: " + route.summary());
            return;
        }

        Packet queued = new Packet(
                packetId,
                activeConfig.sourceDeviceId(),
                activeConfig.destinationDeviceId(),
                activeConfig.protocol(),
                activeConfig.packetSizeBytes(),
                activeConfig.ttl(),
                1,
                PacketStatus.QUEUED,
                route.devicePath(),
                0,
                0.0,
                currentTick,
                currentTick,
                0.0,
                ""
        );
        packets.add(queued);
        recordEvent(SimulationEventType.PACKET_QUEUED, packetId, activeConfig.sourceDeviceId(), null,
                packetId + " queued at " + deviceName(activeConfig.sourceDeviceId()) + " (" + route.hopCount() + " hops).");
    }

    private Packet advancePacket(Packet p) {
        String fromId = p.currentDeviceId();
        String toId = p.nextDeviceId();
        Optional<Connection> linkOpt = findActiveLink(fromId, toId);

        if (linkOpt.isEmpty()) {
            // Attempt dynamic reroute from current node
            RouteResult reroute = routingService.calculateRoute(
                    simulationTopology, fromId, p.destinationDeviceId(), activeConfig.algorithm());
            if (!reroute.reachable() || reroute.devicePath().size() < 2) {
                recordEvent(SimulationEventType.PACKET_DROPPED, p.id(), fromId, null,
                        p.id() + " dropped at " + deviceName(fromId) + " (link/node unavailable, no alternate path).");
                return new Packet(
                        p.id(), p.sourceDeviceId(), p.destinationDeviceId(), p.protocol(),
                        p.sizeBytes(), p.ttl(), p.priority(), PacketStatus.DROPPED,
                        p.routePath(), p.currentHopIndex(), p.hopProgress(),
                        p.createdTick(), currentTick, p.accumulatedLatencyMs(),
                        "Path unavailable between " + deviceName(fromId) + " and " + deviceName(toId)
                );
            }
            recordEvent(SimulationEventType.PACKET_HOPPED, p.id(), fromId, null,
                    p.id() + " rerouted from " + deviceName(fromId) + " via " + activeConfig.algorithm().name() + ".");
            return new Packet(
                    p.id(), p.sourceDeviceId(), p.destinationDeviceId(), p.protocol(),
                    p.sizeBytes(), p.ttl(), p.priority(), PacketStatus.IN_TRANSIT,
                    reroute.devicePath(), 0, BASE_HOP_STEP,
                    p.createdTick(), currentTick, p.accumulatedLatencyMs(), ""
            );
        }

        Connection link = linkOpt.get();
        if (p.status() == PacketStatus.QUEUED) {
            recordEvent(SimulationEventType.PACKET_TRANSMITTED, p.id(), fromId, link.id(),
                    p.id() + " transmitted from " + deviceName(fromId) + " onto " + link.id() + ".");
            return new Packet(
                    p.id(), p.sourceDeviceId(), p.destinationDeviceId(), p.protocol(),
                    p.sizeBytes(), p.ttl(), p.priority(), PacketStatus.IN_TRANSIT,
                    p.routePath(), p.currentHopIndex(), BASE_HOP_STEP,
                    p.createdTick(), currentTick, p.accumulatedLatencyMs(), ""
            );
        }
        double nextProgress = p.hopProgress() + BASE_HOP_STEP;
        if (nextProgress < 1.0) {
            return new Packet(
                    p.id(), p.sourceDeviceId(), p.destinationDeviceId(), p.protocol(),
                    p.sizeBytes(), p.ttl(), p.priority(), PacketStatus.IN_TRANSIT,
                    p.routePath(), p.currentHopIndex(), nextProgress,
                    p.createdTick(), currentTick, p.accumulatedLatencyMs(), ""
            );
        }

        // Arrived at next hop
        if (link.packetLossRate() > 0.0 && random.nextDouble() < link.packetLossRate()) {
            recordEvent(SimulationEventType.PACKET_DROPPED, p.id(), toId, link.id(),
                    p.id() + " dropped on degraded link " + link.id() + " (" + Math.round(link.packetLossRate() * 100) + "% loss).");
            return new Packet(
                    p.id(), p.sourceDeviceId(), p.destinationDeviceId(), p.protocol(),
                    p.sizeBytes(), p.ttl(), p.priority(), PacketStatus.DROPPED,
                    p.routePath(), p.currentHopIndex(), 0.5,
                    p.createdTick(), currentTick, p.accumulatedLatencyMs(),
                    "Packet loss on link " + link.label()
            );
        }

        int newTtl = p.ttl() - 1;
        if (newTtl <= 0) {
            recordEvent(SimulationEventType.PACKET_DROPPED, p.id(), toId, link.id(),
                    p.id() + " dropped at " + deviceName(toId) + " (TTL expired).");
            return new Packet(
                    p.id(), p.sourceDeviceId(), p.destinationDeviceId(), p.protocol(),
                    p.sizeBytes(), 1, p.priority(), PacketStatus.DROPPED,
                    p.routePath(), p.currentHopIndex() + 1, 0.0,
                    p.createdTick(), currentTick, p.accumulatedLatencyMs(),
                    "TTL expired"
            );
        }

        double jitter = (activeConfig != null && activeConfig.simulateLinkJitter()) ? random.nextDouble() * 1.4 : 0.0;
        double hopLatency = link.latencyMs() + deviceProcessingDelay(toId) + jitter;
        double totalLatency = p.accumulatedLatencyMs() + hopLatency;
        int nextHopIndex = p.currentHopIndex() + 1;

        if (nextHopIndex >= p.routePath().size() - 1) {
            recordEvent(SimulationEventType.PACKET_DELIVERED, p.id(), toId, link.id(),
                    String.format("%s delivered to %s in %.1f ms.", p.id(), deviceName(toId), totalLatency));
            return new Packet(
                    p.id(), p.sourceDeviceId(), p.destinationDeviceId(), p.protocol(),
                    p.sizeBytes(), newTtl, p.priority(), PacketStatus.DELIVERED,
                    p.routePath(), nextHopIndex, 1.0,
                    p.createdTick(), currentTick, totalLatency, ""
            );
        }

        recordEvent(SimulationEventType.PACKET_HOPPED, p.id(), toId, link.id(),
                p.id() + " forwarded through " + deviceName(toId) + " (TTL=" + newTtl + ").");
        return new Packet(
                p.id(), p.sourceDeviceId(), p.destinationDeviceId(), p.protocol(),
                p.sizeBytes(), newTtl, p.priority(), PacketStatus.IN_TRANSIT,
                p.routePath(), nextHopIndex, 0.0,
                p.createdTick(), currentTick, totalLatency, ""
        );
    }

    private Optional<Connection> findActiveLink(String a, String b) {
        if (!deviceCanForward(a) || !deviceCanForward(b)) {
            return Optional.empty();
        }
        return simulationTopology.connections().stream()
                .filter(c -> c.status() != ConnectionStatus.DOWN && c.connects(a, b))
                .findFirst();
    }

    private boolean deviceCanForward(String deviceId) {
        return simulationTopology.devices().stream()
                .filter(d -> d.id().equals(deviceId))
                .findFirst()
                .map(Device::canForwardTraffic)
                .orElse(false);
    }

    private String deviceName(String deviceId) {
        return simulationTopology.devices().stream()
                .filter(d -> d.id().equals(deviceId))
                .map(Device::name)
                .findFirst()
                .orElse(deviceId);
    }

    private double deviceProcessingDelay(String deviceId) {
        return simulationTopology.devices().stream()
                .filter(d -> d.id().equals(deviceId))
                .mapToDouble(Device::processingDelayMs)
                .findFirst()
                .orElse(1.0);
    }

    private void recordEvent(SimulationEventType type, String packetId, String deviceId, String connectionId, String message) {
        if (events.size() >= MAX_RECENT_EVENTS) {
            events.removeFirst();
        }
        events.addLast(new SimulationEvent(
                "evt-" + eventSeq.getAndIncrement(),
                currentTick,
                Instant.now(),
                type,
                packetId,
                deviceId,
                connectionId,
                message
        ));
    }

    private SimulationSnapshot buildSnapshot() {
        int delivered = 0;
        int dropped = 0;
        int queued = 0;
        int inTransit = 0;
        double latencySum = 0.0;
        long totalDeliveredBytes = 0L;

        for (Packet p : packets) {
            switch (p.status()) {
                case DELIVERED -> {
                    delivered++;
                    latencySum += p.accumulatedLatencyMs();
                    totalDeliveredBytes += p.sizeBytes();
                }
                case DROPPED -> dropped++;
                case QUEUED -> queued++;
                case IN_TRANSIT -> inTransit++;
            }
        }

        double avgLatency = delivered > 0 ? latencySum / delivered : 0.0;
        double elapsedSec = Math.max(0.25, currentTick * 0.09);
        double throughputMbps = (totalDeliveredBytes * 8.0) / (elapsedSec * 1_000_000.0);

        return new SimulationSnapshot(
                state,
                currentTick,
                activeConfig != null ? activeConfig.algorithm() : RoutingAlgorithm.DIJKSTRA,
                List.copyOf(packets),
                List.copyOf(events),
                delivered,
                dropped,
                queued,
                inTransit,
                avgLatency,
                throughputMbps,
                true
        );
    }

    private void notifyListeners() {
        notifyListeners(buildSnapshot());
    }

    private void notifyListeners(SimulationSnapshot snapshot) {
        for (SimulationListener listener : listeners) {
            listener.onSnapshotUpdated(snapshot);
        }
    }
}
