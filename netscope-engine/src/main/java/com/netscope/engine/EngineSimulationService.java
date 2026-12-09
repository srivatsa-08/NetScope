package com.netscope.engine;

import com.netscope.api.model.Connection;
import com.netscope.api.model.ConnectionStatus;
import com.netscope.api.model.Device;
import com.netscope.api.model.NetworkTopology;
import com.netscope.api.model.Packet;
import com.netscope.api.model.PacketStatus;
import com.netscope.api.model.RoutingAlgorithm;
import com.netscope.api.model.SimulationConfig;
import com.netscope.api.model.SimulationEvent;
import com.netscope.api.model.SimulationEventType;
import com.netscope.api.model.SimulationSnapshot;
import com.netscope.api.model.SimulationState;
import com.netscope.api.service.SimulationService;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.PriorityQueue;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Discrete-event packet simulation engine implementing {@link SimulationService}.
 * <p>
 * Handles packet lifecycle (QUEUED, IN_TRANSIT, DELIVERED, DROPPED), simplified
 * device forwarding, link/device failure simulation, and start/pause/resume/step/reset controls.
 */
public class EngineSimulationService implements SimulationService, AutoCloseable {

    private static final int MAX_RECENT_EVENTS = 200;
    private static final long BASE_TICK_INTERVAL_MS = 100L;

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

    @Override
    public SimulationSnapshot getSnapshot() {
        synchronized (lock) {
            return buildSnapshotLocked();
        }
    }

    @Override
    public void start(NetworkTopology topology, SimulationConfig config) {
        Objects.requireNonNull(topology, "Topology must not be null");
        Objects.requireNonNull(config, "Simulation config must not be null");

        SimulationSnapshot snapshot;
        synchronized (lock) {
            stopRunnerLocked();
            this.activeTopology = topology;
            this.activeConfig = config;
            this.speedMultiplier = config.speedMultiplier();
            this.currentTick = 0L;
            this.packets.clear();
            this.recentEvents.clear();
            this.state = SimulationState.RUNNING;

            List<String> initialRoute = findShortestPath(
                    topology,
                    config.sourceDeviceId(),
                    config.destinationDeviceId()
            );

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
                        "Created packet " + packetId + " (" + config.protocol() + ")");
            }

            recordEventLocked(SimulationEventType.SIMULATION_STARTED, null, null, null,
                    "Simulation started with " + config.packetCount() + " packets");
            scheduleRunnerLocked();
            snapshot = buildSnapshotLocked();
        }
        notifyListeners(snapshot);
    }

    @Override
    public void pause() {
        SimulationSnapshot snapshot = null;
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
        SimulationSnapshot snapshot = null;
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
            if (activeTopology == null || activeConfig == null || state == SimulationState.COMPLETED) {
                return buildSnapshotLocked();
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
            recordEventLocked(SimulationEventType.SIMULATION_RESET, null, null, null, "Simulation reset");
            snapshot = buildSnapshotLocked();
        }
        notifyListeners(snapshot);
    }

    @Override
    public void updateSpeed(double speedMultiplier) {
        if (!Double.isFinite(speedMultiplier) || speedMultiplier <= 0.0 || speedMultiplier > 10.0) {
            throw new IllegalArgumentException("Speed multiplier must be finite and between 0.0 (exclusive) and 10.0");
        }
        synchronized (lock) {
            this.speedMultiplier = speedMultiplier;
            if (state == SimulationState.RUNNING) {
                stopRunnerLocked();
                scheduleRunnerLocked();
            }
        }
    }

    @Override
    public void failConnection(String connectionId) {
        Objects.requireNonNull(connectionId, "Connection id must not be null");
        SimulationSnapshot snapshot = null;
        synchronized (lock) {
            if (activeTopology == null) {
                return;
            }
            List<Connection> updated = new ArrayList<>(activeTopology.connections().size());
            boolean changed = false;
            for (Connection c : activeTopology.connections()) {
                if (c.id().equals(connectionId) && c.status() != ConnectionStatus.DOWN) {
                    updated.add(c.withStatus(ConnectionStatus.DOWN));
                    changed = true;
                } else {
                    updated.add(c);
                }
            }
            if (!changed) {
                return;
            }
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
        notifyListeners(snapshot);
    }

    @Override
    public void restoreConnection(String connectionId) {
        Objects.requireNonNull(connectionId, "Connection id must not be null");
        SimulationSnapshot snapshot = null;
        synchronized (lock) {
            if (activeTopology == null) {
                return;
            }
            List<Connection> updated = new ArrayList<>(activeTopology.connections().size());
            boolean changed = false;
            for (Connection c : activeTopology.connections()) {
                if (c.id().equals(connectionId) && c.status() == ConnectionStatus.DOWN) {
                    updated.add(c.withStatus(ConnectionStatus.ACTIVE));
                    changed = true;
                } else {
                    updated.add(c);
                }
            }
            if (!changed) {
                return;
            }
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
    public void close() {
        synchronized (lock) {
            stopRunnerLocked();
        }
        scheduler.shutdownNow();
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
        SimulationSnapshot snapshot = null;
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
            Optional<Connection> linkOpt = (route.size() > hopIdx + 1)
                    ? findActiveConnection(activeTopology, route.get(hopIdx), route.get(hopIdx + 1))
                    : Optional.empty();

            if (linkOpt.isEmpty()) {
                // Attempt reroute from current device to destination
                List<String> newRoute = findShortestPath(activeTopology, pkt.currentDeviceId(), pkt.destinationDeviceId());
                if (newRoute.size() < 2) {
                    return dropPacketLocked(pkt, "No active route from " + pkt.currentDeviceId() + " to " + pkt.destinationDeviceId(), null);
                }
                route = newRoute;
                hopIdx = 0;
                linkOpt = findActiveConnection(activeTopology, route.get(0), route.get(1));
                if (linkOpt.isEmpty()) {
                    return dropPacketLocked(pkt, "Link down on rerouted path", null);
                }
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

        // IN_TRANSIT
        String fromId = pkt.currentDeviceId();
        String toId = pkt.nextDeviceId();
        Optional<Connection> linkOpt = findActiveConnection(activeTopology, fromId, toId);
        if (linkOpt.isEmpty()) {
            return dropPacketLocked(pkt, "Link failed during transit between " + fromId + " and " + toId, null);
        }

        Connection link = linkOpt.get();
        if (link.packetLossRate() > 0.0 && random.nextDouble() < link.packetLossRate()) {
            return dropPacketLocked(pkt, "Packet lost on link " + link.id(), link.id());
        }

        double devDelay = findDevice(activeTopology, fromId).map(Device::processingDelayMs).orElse(1.0);
        double stepLatency = Math.max(1.0, link.latencyMs() + devDelay);
        double progressIncrement = Math.max(0.25, 10.0 / stepLatency);
        double nextProgress = Math.min(1.0, pkt.hopProgress() + progressIncrement);
        double nextLatency = pkt.accumulatedLatencyMs() + (stepLatency * progressIncrement);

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
        return topology.devices().stream().filter(d -> d.id().equals(deviceId)).findFirst();
    }

    private static Optional<Connection> findActiveConnection(NetworkTopology topology, String a, String b) {
        return topology.connections().stream()
                .filter(c -> c.status() != ConnectionStatus.DOWN && c.connects(a, b))
                .findFirst();
    }

    private static List<String> findShortestPath(NetworkTopology topology, String sourceId, String targetId) {
        if (sourceId.equals(targetId)) {
            return List.of(sourceId);
        }
        Map<String, Device> deviceMap = new HashMap<>();
        for (Device d : topology.devices()) {
            deviceMap.put(d.id(), d);
        }
        Device src = deviceMap.get(sourceId);
        Device dst = deviceMap.get(targetId);
        if (src == null || dst == null || !src.canForwardTraffic() || !dst.canForwardTraffic()) {
            return List.of();
        }

        Map<String, Double> dist = new HashMap<>();
        Map<String, String> prev = new HashMap<>();
        PriorityQueue<String> pq = new PriorityQueue<>(Comparator.comparingDouble(id -> dist.getOrDefault(id, Double.POSITIVE_INFINITY)));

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
                    pq.remove(v);
                    pq.add(v);
                }
            }
        }

        if (!prev.containsKey(targetId)) {
            return List.of();
        }

        List<String> path = new ArrayList<>();
        for (String at = targetId; at != null; at = prev.get(at)) {
            path.add(at);
        }
        Collections.reverse(path);
        return List.copyOf(path);
    }
}
