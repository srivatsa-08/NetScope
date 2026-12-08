package com.netscope.app.mock;

import com.netscope.api.exception.TopologyException;
import com.netscope.api.exception.ValidationException;
import com.netscope.api.model.Connection;
import com.netscope.api.model.ConnectionStatus;
import com.netscope.api.model.Device;
import com.netscope.api.model.DeviceStatus;
import com.netscope.api.model.DeviceType;
import com.netscope.api.model.NetworkSnapshot;
import com.netscope.api.model.NetworkTopology;
import com.netscope.api.model.SaveSlotInfo;
import com.netscope.api.sample.SampleTopologies;
import com.netscope.api.service.StorageService;
import com.netscope.api.validation.NetworkValidator;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Temporary in-memory StorageService used until netscope-storage (Old Lenovo teammate) is integrated.
 */
public class MockStorageService implements StorageService {

    private final Map<String, NetworkSnapshot> slots = new LinkedHashMap<>();
    private final AtomicLong slotSequence = new AtomicLong(1);

    public MockStorageService() {
        NetworkTopology office = SampleTopologies.officeNetwork();
        slots.put("slot-default-office", new NetworkSnapshot(
                "slot-default-office",
                office,
                Instant.now(),
                "NetScope Baseline",
                "1.0",
                "Preloaded mock save slot"
        ));
    }

    @Override
    public synchronized SaveSlotInfo saveTopology(NetworkTopology topology, String slotName) {
        if (slotName == null || slotName.isBlank()) {
            throw new ValidationException("Snapshot name must not be blank.");
        }
        NetworkValidator.validateTopologyIntegrity(topology);
        String id = "slot-" + System.currentTimeMillis() + "-" + slotSequence.getAndIncrement();
        NetworkTopology namedCopy = new NetworkTopology(
                topology.id(),
                slotName.trim(),
                topology.description(),
                topology.devices(),
                topology.connections(),
                Instant.now()
        );
        NetworkSnapshot snapshot = new NetworkSnapshot(id, namedCopy, Instant.now(), "Local User", "1.0", "Saved in mock memory store");
        slots.put(id, snapshot);
        return toSlotInfo(snapshot);
    }

    @Override
    public synchronized NetworkSnapshot loadTopology(String slotId) {
        NetworkSnapshot snapshot = slots.get(slotId);
        if (snapshot == null) {
            throw new TopologyException("Saved topology slot not found: " + slotId);
        }
        return snapshot;
    }

    @Override
    public synchronized List<SaveSlotInfo> listSavedTopologies() {
        return slots.values().stream()
                .map(this::toSlotInfo)
                .sorted(Comparator.comparing(SaveSlotInfo::savedAt).reversed())
                .toList();
    }

    @Override
    public synchronized void deleteSavedTopology(String slotId) {
        if (slots.remove(slotId) == null) {
            throw new TopologyException("Saved topology slot not found: " + slotId);
        }
    }

    @Override
    public String exportTopologyJson(NetworkTopology topology) {
        NetworkValidator.validateTopologyIntegrity(topology);
        StringBuilder sb = new StringBuilder();
        sb.append("{\n");
        sb.append("  \"schemaVersion\": \"1.0\",\n");
        sb.append("  \"id\": \"").append(escape(topology.id())).append("\",\n");
        sb.append("  \"name\": \"").append(escape(topology.name())).append("\",\n");
        sb.append("  \"description\": \"").append(escape(topology.description())).append("\",\n");
        sb.append("  \"devices\": [\n");
        for (int i = 0; i < topology.devices().size(); i++) {
            Device d = topology.devices().get(i);
            sb.append("    {")
                    .append("\"id\":\"").append(escape(d.id())).append("\",")
                    .append("\"name\":\"").append(escape(d.name())).append("\",")
                    .append("\"type\":\"").append(d.type().name()).append("\",")
                    .append("\"status\":\"").append(d.status().name()).append("\",")
                    .append("\"ip\":\"").append(escape(d.ipAddress())).append("\",")
                    .append("\"subnet\":\"").append(escape(d.subnetMask())).append("\",")
                    .append("\"mac\":\"").append(escape(d.macAddress())).append("\",")
                    .append("\"x\":").append(d.x()).append(",")
                    .append("\"y\":").append(d.y()).append(",")
                    .append("\"queue\":").append(d.queueCapacity()).append(",")
                    .append("\"delay\":").append(d.processingDelayMs())
                    .append("}").append(i + 1 < topology.devices().size() ? "," : "").append("\n");
        }
        sb.append("  ],\n");
        sb.append("  \"connections\": [\n");
        for (int i = 0; i < topology.connections().size(); i++) {
            Connection c = topology.connections().get(i);
            sb.append("    {")
                    .append("\"id\":\"").append(escape(c.id())).append("\",")
                    .append("\"source\":\"").append(escape(c.sourceDeviceId())).append("\",")
                    .append("\"target\":\"").append(escape(c.targetDeviceId())).append("\",")
                    .append("\"label\":\"").append(escape(c.label())).append("\",")
                    .append("\"bandwidth\":").append(c.bandwidthMbps()).append(",")
                    .append("\"latency\":").append(c.latencyMs()).append(",")
                    .append("\"loss\":").append(c.packetLossRate()).append(",")
                    .append("\"cost\":").append(c.cost()).append(",")
                    .append("\"status\":\"").append(c.status().name()).append("\"")
                    .append("}").append(i + 1 < topology.connections().size() ? "," : "").append("\n");
        }
        sb.append("  ]\n");
        sb.append("}\n");
        return sb.toString();
    }

    @Override
    public NetworkTopology importTopologyJson(String jsonPayload) {
        if (jsonPayload == null || jsonPayload.isBlank()) {
            throw new ValidationException("JSON payload must not be empty.");
        }
        String trimmed = jsonPayload.trim();
        if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) {
            throw new ValidationException("Malformed JSON topology: expected a JSON object.");
        }
        String devicesBlock = extractRequiredArrayBlock(trimmed, "devices");
        String connectionsBlock = extractRequiredArrayBlock(trimmed, "connections");

        try {
            String id = extractString(trimmed, "\"id\"\\s*:\\s*\"([^\"]*)\"", "topo-imported");
            String name = extractString(trimmed, "\"name\"\\s*:\\s*\"([^\"]*)\"", "Imported Topology");
            String desc = extractString(trimmed, "\"description\"\\s*:\\s*\"([^\"]*)\"", "");

            List<Device> devices = parseDevices(devicesBlock);
            List<Connection> connections = parseConnections(connectionsBlock);
            NetworkTopology topology = new NetworkTopology(id, name, desc, devices, connections, Instant.now());
            NetworkValidator.validateTopologyIntegrity(topology);
            return topology;
        } catch (ValidationException | TopologyException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ValidationException("Malformed JSON topology payload: " + ex.getMessage());
        }
    }

    @Override
    public boolean isMockImplementation() {
        return true;
    }

    private SaveSlotInfo toSlotInfo(NetworkSnapshot snapshot) {
        return new SaveSlotInfo(
                snapshot.snapshotId(),
                snapshot.topology().name(),
                snapshot.createdAt(),
                snapshot.topology().devices().size(),
                snapshot.topology().connections().size(),
                "JSON (Mock Store)",
                "in-memory://" + snapshot.snapshotId()
        );
    }

    private String escape(String text) {
        return text == null ? "" : text.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private String extractRequiredArrayBlock(String json, String key) {
        Matcher m = Pattern.compile("\"" + key + "\"\\s*:\\s*\\[(.*?)]", Pattern.DOTALL).matcher(json);
        if (!m.find()) {
            throw new ValidationException("Malformed JSON topology: missing '" + key + "' array.");
        }
        return m.group(1);
    }

    private List<Device> parseDevices(String block) {
        List<Device> list = new ArrayList<>();
        Matcher objMatcher = Pattern.compile("\\{(.*?)\\}", Pattern.DOTALL).matcher(block);
        while (objMatcher.find()) {
            String obj = objMatcher.group(1);
            String id = extractString(obj, "\"id\"\\s*:\\s*\"([^\"]+)\"", "");
            String name = extractString(obj, "\"name\"\\s*:\\s*\"([^\"]+)\"", "Node");
            DeviceType type = DeviceType.valueOf(extractString(obj, "\"type\"\\s*:\\s*\"([^\"]+)\"", "COMPUTER"));
            DeviceStatus status = DeviceStatus.valueOf(extractString(obj, "\"status\"\\s*:\\s*\"([^\"]+)\"", "ONLINE"));
            String ip = extractString(obj, "\"ip\"\\s*:\\s*\"([^\"]+)\"", "192.168.1.1");
            String subnet = extractString(obj, "\"subnet\"\\s*:\\s*\"([^\"]+)\"", "255.255.255.0");
            String mac = extractString(obj, "\"mac\"\\s*:\\s*\"([^\"]+)\"", "02:00:00:00:00:01");
            double x = extractDouble(obj, "\"x\"\\s*:\\s*([-0-9.]+)", 100.0);
            double y = extractDouble(obj, "\"y\"\\s*:\\s*([-0-9.]+)", 100.0);
            int queue = (int) extractDouble(obj, "\"queue\"\\s*:\\s*([0-9]+)", 64);
            double delay = extractDouble(obj, "\"delay\"\\s*:\\s*([0-9.]+)", 1.0);
            list.add(new Device(id, name, type, status, ip, subnet, mac, x, y, queue, delay, ""));
        }
        return list;
    }

    private List<Connection> parseConnections(String block) {
        List<Connection> list = new ArrayList<>();
        Matcher objMatcher = Pattern.compile("\\{(.*?)\\}", Pattern.DOTALL).matcher(block);
        while (objMatcher.find()) {
            String obj = objMatcher.group(1);
            String id = extractString(obj, "\"id\"\\s*:\\s*\"([^\"]+)\"", "");
            String src = extractString(obj, "\"source\"\\s*:\\s*\"([^\"]+)\"", "");
            String dst = extractString(obj, "\"target\"\\s*:\\s*\"([^\"]+)\"", "");
            String label = extractString(obj, "\"label\"\\s*:\\s*\"([^\"]*)\"", "");
            int bw = (int) extractDouble(obj, "\"bandwidth\"\\s*:\\s*([0-9]+)", 1000);
            double lat = extractDouble(obj, "\"latency\"\\s*:\\s*([0-9.]+)", 2.0);
            double loss = extractDouble(obj, "\"loss\"\\s*:\\s*([0-9.]+)", 0.0);
            double cost = extractDouble(obj, "\"cost\"\\s*:\\s*([0-9.]+)", 3.0);
            ConnectionStatus status = ConnectionStatus.valueOf(extractString(obj, "\"status\"\\s*:\\s*\"([^\"]+)\"", "ACTIVE"));
            list.add(new Connection(id, src, dst, label, bw, lat, loss, cost, status));
        }
        return list;
    }

    private String extractString(String input, String regex, String fallback) {
        Matcher m = Pattern.compile(regex).matcher(input);
        return m.find() ? m.group(1) : fallback;
    }

    private double extractDouble(String input, String regex, double fallback) {
        Matcher m = Pattern.compile(regex).matcher(input);
        if (m.find()) {
            return Double.parseDouble(m.group(1));
        }
        return fallback;
    }
}
