package com.netscope.storage.json;

import com.netscope.api.exception.TopologyException;
import com.netscope.api.exception.ValidationException;
import com.netscope.api.model.Connection;
import com.netscope.api.model.ConnectionStatus;
import com.netscope.api.model.Device;
import com.netscope.api.model.DeviceStatus;
import com.netscope.api.model.DeviceType;
import com.netscope.api.model.NetworkSnapshot;
import com.netscope.api.model.NetworkTopology;
import com.netscope.api.validation.NetworkValidator;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure-Java recursive-descent JSON serializer and parser for {@link NetworkTopology}
 * and {@link NetworkSnapshot} envelopes.
 */
public final class JsonCodec {

    private static final String SCHEMA_VERSION = "1.0";

    private JsonCodec() {
    }

    public static String serializeTopology(NetworkTopology topology) {
        NetworkValidator.validateTopologyIntegrity(topology);
        StringBuilder sb = new StringBuilder(512);
        appendTopologyObject(sb, topology, 0);
        sb.append('\n');
        return sb.toString();
    }

    public static String serializeSnapshot(NetworkSnapshot snapshot) {
        if (snapshot == null) {
            throw new ValidationException("Snapshot must not be null.");
        }
        NetworkValidator.validateTopologyIntegrity(snapshot.topology());
        StringBuilder sb = new StringBuilder(640);
        sb.append("{\n");
        sb.append("  \"schemaVersion\": ").append(quote(snapshot.schemaVersion())).append(",\n");
        sb.append("  \"snapshotId\": ").append(quote(snapshot.snapshotId())).append(",\n");
        sb.append("  \"createdAt\": ").append(quote(snapshot.createdAt().toString())).append(",\n");
        sb.append("  \"author\": ").append(quote(snapshot.author())).append(",\n");
        sb.append("  \"notes\": ").append(quote(snapshot.notes())).append(",\n");
        sb.append("  \"topology\": ");
        appendTopologyObject(sb, snapshot.topology(), 2);
        sb.append("\n}\n");
        return sb.toString();
    }

    public static NetworkTopology parseTopology(String jsonPayload) {
        Map<String, Object> root = parseRootObject(jsonPayload);
        return mapToTopology(root);
    }

    public static NetworkSnapshot parseSnapshot(String jsonPayload) {
        Map<String, Object> root = parseRootObject(jsonPayload);
        String snapshotId = requireNonBlankString(root, "snapshotId");
        String author = optionalString(root, "author", "NetScope User");
        String schemaVersion = optionalString(root, "schemaVersion", SCHEMA_VERSION);
        String notes = optionalString(root, "notes", "");
        Instant createdAt = parseInstant(optionalString(root, "createdAt", null), Instant.now());

        Object topologyObj = root.get("topology");
        if (!(topologyObj instanceof Map<?, ?> rawTopology)) {
            throw new ValidationException("Malformed snapshot JSON: missing 'topology' object.");
        }
        NetworkTopology topology = mapToTopology(asStringMap(rawTopology));
        return new NetworkSnapshot(snapshotId, topology, createdAt, author, schemaVersion, notes);
    }

    private static Map<String, Object> parseRootObject(String jsonPayload) {
        if (jsonPayload == null || jsonPayload.isBlank()) {
            throw new ValidationException("JSON payload must not be empty.");
        }
        Object parsed = new Parser(jsonPayload).parseRoot();
        if (!(parsed instanceof Map<?, ?> raw)) {
            throw new ValidationException("Malformed JSON: expected a top-level JSON object.");
        }
        return asStringMap(raw);
    }

    private static NetworkTopology mapToTopology(Map<String, Object> map) {
        String id = optionalString(map, "id", "topo-imported");
        if (id.isBlank()) {
            id = "topo-imported";
        }
        String name = optionalString(map, "name", "Imported Topology");
        if (name.isBlank()) {
            name = "Imported Topology";
        }
        String description = optionalString(map, "description", "");
        Instant lastModified = parseInstant(optionalString(map, "lastModified", null), Instant.now());

        List<Object> rawDevices = requireArray(map, "devices");
        List<Object> rawConnections = requireArray(map, "connections");

        List<Device> devices = new ArrayList<>(rawDevices.size());
        for (Object item : rawDevices) {
            if (!(item instanceof Map<?, ?> rawDev)) {
                throw new ValidationException("Malformed JSON: each entry in 'devices' must be an object.");
            }
            devices.add(mapToDevice(asStringMap(rawDev)));
        }

        List<Connection> connections = new ArrayList<>(rawConnections.size());
        for (Object item : rawConnections) {
            if (!(item instanceof Map<?, ?> rawConn)) {
                throw new ValidationException("Malformed JSON: each entry in 'connections' must be an object.");
            }
            connections.add(mapToConnection(asStringMap(rawConn)));
        }

        try {
            NetworkTopology topology = new NetworkTopology(id, name, description, devices, connections, lastModified);
            NetworkValidator.validateTopologyIntegrity(topology);
            return topology;
        } catch (ValidationException | TopologyException ex) {
            throw ex;
        } catch (IllegalArgumentException ex) {
            throw new ValidationException("Invalid topology data: " + ex.getMessage());
        }
    }

    private static Device mapToDevice(Map<String, Object> m) {
        try {
            String id = requireNonBlankString(m, "id");
            String name = optionalString(m, "name", id);
            DeviceType type = parseEnum(DeviceType.class, requireNonBlankString(m, "type"), "device type");
            DeviceStatus status = parseEnum(DeviceStatus.class, optionalString(m, "status", "ONLINE"), "device status");
            String ip = optionalAliasString(m, "ipAddress", "ip", "192.168.1.1");
            String subnet = optionalAliasString(m, "subnetMask", "subnet", "255.255.255.0");
            String mac = optionalAliasString(m, "macAddress", "mac", "02:00:00:00:00:01");
            double x = optionalDouble(m, "x", 100.0);
            double y = optionalDouble(m, "y", 100.0);
            int queue = (int) Math.round(optionalAliasDouble(m, "queueCapacity", "queue", 64.0));
            double delay = optionalAliasDouble(m, "processingDelayMs", "delay", type.getDefaultProcessingDelayMs());
            String notes = optionalString(m, "notes", "");
            return new Device(id, name, type, status, ip, subnet, mac, x, y, queue, delay, notes);
        } catch (ValidationException ex) {
            throw ex;
        } catch (IllegalArgumentException ex) {
            throw new ValidationException("Invalid device entry: " + ex.getMessage());
        }
    }

    private static Connection mapToConnection(Map<String, Object> m) {
        try {
            String id = requireNonBlankString(m, "id");
            String src = requireAliasString(m, "sourceDeviceId", "source");
            String dst = requireAliasString(m, "targetDeviceId", "target");
            String label = optionalString(m, "label", "");
            int bw = (int) Math.round(optionalAliasDouble(m, "bandwidthMbps", "bandwidth", 1000.0));
            double latency = optionalAliasDouble(m, "latencyMs", "latency", 2.0);
            double loss = optionalAliasDouble(m, "packetLossRate", "loss", 0.0);
            double cost = optionalDouble(m, "cost", 3.0);
            ConnectionStatus status = parseEnum(ConnectionStatus.class, optionalString(m, "status", "ACTIVE"), "connection status");
            return new Connection(id, src, dst, label, bw, latency, loss, cost, status);
        } catch (ValidationException ex) {
            throw ex;
        } catch (IllegalArgumentException ex) {
            throw new ValidationException("Invalid connection entry: " + ex.getMessage());
        }
    }

    private static void appendTopologyObject(StringBuilder sb, NetworkTopology topology, int baseIndent) {
        String pad = " ".repeat(baseIndent);
        String inner = " ".repeat(baseIndent + 2);
        String itemPad = " ".repeat(baseIndent + 4);

        sb.append("{\n");
        sb.append(inner).append("\"schemaVersion\": ").append(quote(SCHEMA_VERSION)).append(",\n");
        sb.append(inner).append("\"id\": ").append(quote(topology.id())).append(",\n");
        sb.append(inner).append("\"name\": ").append(quote(topology.name())).append(",\n");
        sb.append(inner).append("\"description\": ").append(quote(topology.description())).append(",\n");
        sb.append(inner).append("\"lastModified\": ").append(quote(topology.lastModified().toString())).append(",\n");

        sb.append(inner).append("\"devices\": [");
        List<Device> devices = topology.devices();
        if (!devices.isEmpty()) {
            sb.append('\n');
            for (int i = 0; i < devices.size(); i++) {
                Device d = devices.get(i);
                sb.append(itemPad).append('{')
                        .append("\"id\": ").append(quote(d.id())).append(", ")
                        .append("\"name\": ").append(quote(d.name())).append(", ")
                        .append("\"type\": ").append(quote(d.type().name())).append(", ")
                        .append("\"status\": ").append(quote(d.status().name())).append(", ")
                        .append("\"ipAddress\": ").append(quote(d.ipAddress())).append(", ")
                        .append("\"subnetMask\": ").append(quote(d.subnetMask())).append(", ")
                        .append("\"macAddress\": ").append(quote(d.macAddress())).append(", ")
                        .append("\"x\": ").append(d.x()).append(", ")
                        .append("\"y\": ").append(d.y()).append(", ")
                        .append("\"queueCapacity\": ").append(d.queueCapacity()).append(", ")
                        .append("\"processingDelayMs\": ").append(d.processingDelayMs()).append(", ")
                        .append("\"notes\": ").append(quote(d.notes()))
                        .append('}');
                if (i + 1 < devices.size()) {
                    sb.append(',');
                }
                sb.append('\n');
            }
            sb.append(inner);
        }
        sb.append("],\n");

        sb.append(inner).append("\"connections\": [");
        List<Connection> connections = topology.connections();
        if (!connections.isEmpty()) {
            sb.append('\n');
            for (int i = 0; i < connections.size(); i++) {
                Connection c = connections.get(i);
                sb.append(itemPad).append('{')
                        .append("\"id\": ").append(quote(c.id())).append(", ")
                        .append("\"sourceDeviceId\": ").append(quote(c.sourceDeviceId())).append(", ")
                        .append("\"targetDeviceId\": ").append(quote(c.targetDeviceId())).append(", ")
                        .append("\"label\": ").append(quote(c.label())).append(", ")
                        .append("\"bandwidthMbps\": ").append(c.bandwidthMbps()).append(", ")
                        .append("\"latencyMs\": ").append(c.latencyMs()).append(", ")
                        .append("\"packetLossRate\": ").append(c.packetLossRate()).append(", ")
                        .append("\"cost\": ").append(c.cost()).append(", ")
                        .append("\"status\": ").append(quote(c.status().name()))
                        .append('}');
                if (i + 1 < connections.size()) {
                    sb.append(',');
                }
                sb.append('\n');
            }
            sb.append(inner);
        }
        sb.append("]\n");
        sb.append(pad).append('}');
    }

    private static String quote(String value) {
        if (value == null) {
            return "\"\"";
        }
        StringBuilder sb = new StringBuilder(value.length() + 4);
        sb.append('"');
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            switch (ch) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (ch < 0x20) {
                        sb.append(String.format("\\u%04x", (int) ch));
                    } else {
                        sb.append(ch);
                    }
                }
            }
        }
        sb.append('"');
        return sb.toString();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asStringMap(Map<?, ?> raw) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : raw.entrySet()) {
            out.put(String.valueOf(entry.getKey()), entry.getValue());
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private static List<Object> requireArray(Map<String, Object> m, String key) {
        Object val = m.get(key);
        if (!(val instanceof List<?> list)) {
            throw new ValidationException("Malformed JSON topology: missing '" + key + "' array.");
        }
        return (List<Object>) list;
    }

    private static String requireNonBlankString(Map<String, Object> m, String key) {
        Object val = m.get(key);
        if (!(val instanceof String s) || s.isBlank()) {
            throw new ValidationException("Malformed JSON: missing or blank '" + key + "'.");
        }
        return s;
    }

    private static String requireAliasString(Map<String, Object> m, String primaryKey, String aliasKey) {
        Object val = m.containsKey(primaryKey) ? m.get(primaryKey) : m.get(aliasKey);
        if (!(val instanceof String s) || s.isBlank()) {
            throw new ValidationException("Malformed JSON: missing or blank '" + primaryKey + "'.");
        }
        return s;
    }

    private static String optionalString(Map<String, Object> m, String key, String fallback) {
        Object val = m.get(key);
        return val instanceof String s ? s : fallback;
    }

    private static String optionalAliasString(Map<String, Object> m, String primary, String alias, String fallback) {
        Object val = m.containsKey(primary) ? m.get(primary) : m.get(alias);
        return val instanceof String s ? s : fallback;
    }

    private static double optionalDouble(Map<String, Object> m, String key, double fallback) {
        if (!m.containsKey(key) || m.get(key) == null) {
            return fallback;
        }
        Object val = m.get(key);
        if (val instanceof Number n) {
            return n.doubleValue();
        }
        throw new ValidationException("Malformed JSON: expected numeric value for '" + key + "'.");
    }

    private static double optionalAliasDouble(Map<String, Object> m, String primary, String alias, double fallback) {
        String chosen = m.containsKey(primary) ? primary : (m.containsKey(alias) ? alias : null);
        return chosen == null ? fallback : optionalDouble(m, chosen, fallback);
    }

    private static <E extends Enum<E>> E parseEnum(Class<E> enumType, String raw, String label) {
        try {
            return Enum.valueOf(enumType, raw.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            throw new ValidationException("Unknown " + label + ": '" + raw + "'.");
        }
    }

    private static Instant parseInstant(String iso, Instant fallback) {
        if (iso == null || iso.isBlank()) {
            return fallback;
        }
        try {
            return Instant.parse(iso.trim());
        } catch (Exception ex) {
            return fallback;
        }
    }

    /**
     * Minimal RFC-8259 recursive-descent JSON parser.
     */
    private static final class Parser {
        private final String src;
        private int pos = 0;

        private Parser(String src) {
            this.src = src;
        }

        private Object parseRoot() {
            skipWhitespace();
            Object val = parseValue();
            skipWhitespace();
            if (pos < src.length()) {
                throw new ValidationException("Malformed JSON: unexpected trailing content at index " + pos + ".");
            }
            return val;
        }

        private Object parseValue() {
            skipWhitespace();
            if (pos >= src.length()) {
                throw new ValidationException("Malformed JSON: unexpected end of input.");
            }
            char c = src.charAt(pos);
            return switch (c) {
                case '{' -> parseObject();
                case '[' -> parseArray();
                case '"' -> parseString();
                case 't', 'f' -> parseBoolean();
                case 'n' -> parseNull();
                default -> {
                    if (c == '-' || (c >= '0' && c <= '9')) {
                        yield parseNumber();
                    }
                    throw new ValidationException("Malformed JSON: unexpected character '" + c + "' at index " + pos + ".");
                }
            };
        }

        private Map<String, Object> parseObject() {
            expect('{');
            Map<String, Object> map = new LinkedHashMap<>();
            skipWhitespace();
            if (peek('}')) {
                pos++;
                return map;
            }
            while (true) {
                skipWhitespace();
                if (!peek('"')) {
                    throw new ValidationException("Malformed JSON: expected object key string at index " + pos + ".");
                }
                String key = parseString();
                skipWhitespace();
                expect(':');
                Object value = parseValue();
                map.put(key, value);
                skipWhitespace();
                if (peek(',')) {
                    pos++;
                } else if (peek('}')) {
                    pos++;
                    break;
                } else {
                    throw new ValidationException("Malformed JSON: expected ',' or '}' at index " + pos + ".");
                }
            }
            return map;
        }

        private List<Object> parseArray() {
            expect('[');
            List<Object> list = new ArrayList<>();
            skipWhitespace();
            if (peek(']')) {
                pos++;
                return list;
            }
            while (true) {
                list.add(parseValue());
                skipWhitespace();
                if (peek(',')) {
                    pos++;
                } else if (peek(']')) {
                    pos++;
                    break;
                } else {
                    throw new ValidationException("Malformed JSON: expected ',' or ']' at index " + pos + ".");
                }
            }
            return list;
        }

        private String parseString() {
            expect('"');
            StringBuilder sb = new StringBuilder();
            while (pos < src.length()) {
                char c = src.charAt(pos++);
                if (c == '"') {
                    return sb.toString();
                }
                if (c == '\\') {
                    if (pos >= src.length()) {
                        throw new ValidationException("Malformed JSON: incomplete escape sequence.");
                    }
                    char esc = src.charAt(pos++);
                    switch (esc) {
                        case '"', '\\', '/' -> sb.append(esc);
                        case 'b' -> sb.append('\b');
                        case 'f' -> sb.append('\f');
                        case 'n' -> sb.append('\n');
                        case 'r' -> sb.append('\r');
                        case 't' -> sb.append('\t');
                        case 'u' -> {
                            if (pos + 4 > src.length()) {
                                throw new ValidationException("Malformed JSON: invalid unicode escape.");
                            }
                            String hex = src.substring(pos, pos + 4);
                            pos += 4;
                            try {
                                sb.append((char) Integer.parseInt(hex, 16));
                            } catch (NumberFormatException ex) {
                                throw new ValidationException("Malformed JSON: invalid unicode escape '\\u" + hex + "'.");
                            }
                        }
                        default -> throw new ValidationException("Malformed JSON: invalid escape '\\" + esc + "'.");
                    }
                } else if (c < 0x20) {
                    throw new ValidationException("Malformed JSON: unescaped control character in string.");
                } else {
                    sb.append(c);
                }
            }
            throw new ValidationException("Malformed JSON: unterminated string literal.");
        }

        private Number parseNumber() {
            int start = pos;
            if (peek('-')) {
                pos++;
            }
            int digitsStart = pos;
            while (pos < src.length() && Character.isDigit(src.charAt(pos))) {
                pos++;
            }
            if (pos == digitsStart) {
                throw new ValidationException("Malformed JSON: invalid number at index " + start + ".");
            }
            boolean isFloat = false;
            if (peek('.')) {
                isFloat = true;
                pos++;
                int fracStart = pos;
                while (pos < src.length() && Character.isDigit(src.charAt(pos))) {
                    pos++;
                }
                if (pos == fracStart) {
                    throw new ValidationException("Malformed JSON: expected digits after decimal point at index " + pos + ".");
                }
            }
            if (pos < src.length() && (src.charAt(pos) == 'e' || src.charAt(pos) == 'E')) {
                isFloat = true;
                pos++;
                if (pos < src.length() && (src.charAt(pos) == '+' || src.charAt(pos) == '-')) {
                    pos++;
                }
                int expStart = pos;
                while (pos < src.length() && Character.isDigit(src.charAt(pos))) {
                    pos++;
                }
                if (pos == expStart) {
                    throw new ValidationException("Malformed JSON: expected exponent digits at index " + pos + ".");
                }
            }
            String token = src.substring(start, pos);
            try {
                if (!isFloat) {
                    long l = Long.parseLong(token);
                    return (l >= Integer.MIN_VALUE && l <= Integer.MAX_VALUE) ? (int) l : l;
                }
                double d = Double.parseDouble(token);
                if (!Double.isFinite(d)) {
                    throw new ValidationException("Malformed JSON: non-finite number '" + token + "'.");
                }
                return d;
            } catch (NumberFormatException ex) {
                throw new ValidationException("Malformed JSON: invalid number '" + token + "'.");
            }
        }

        private Boolean parseBoolean() {
            if (src.startsWith("true", pos)) {
                pos += 4;
                return Boolean.TRUE;
            }
            if (src.startsWith("false", pos)) {
                pos += 5;
                return Boolean.FALSE;
            }
            throw new ValidationException("Malformed JSON: invalid boolean literal at index " + pos + ".");
        }

        private Object parseNull() {
            if (src.startsWith("null", pos)) {
                pos += 4;
                return null;
            }
            throw new ValidationException("Malformed JSON: invalid literal at index " + pos + ".");
        }

        private void skipWhitespace() {
            while (pos < src.length() && Character.isWhitespace(src.charAt(pos))) {
                pos++;
            }
        }

        private boolean peek(char expected) {
            return pos < src.length() && src.charAt(pos) == expected;
        }

        private void expect(char expected) {
            if (pos >= src.length() || src.charAt(pos) != expected) {
                throw new ValidationException("Malformed JSON: expected '" + expected + "' at index " + pos + ".");
            }
            pos++;
        }
    }
}
