package com.netscope.storage.snapshot;

import com.netscope.api.exception.NetScopeException;
import com.netscope.api.exception.TopologyException;
import com.netscope.api.exception.ValidationException;
import com.netscope.api.model.NetworkSnapshot;
import com.netscope.api.model.NetworkTopology;
import com.netscope.api.model.SaveSlotInfo;
import com.netscope.api.service.StorageService;
import com.netscope.api.validation.NetworkValidator;
import com.netscope.storage.json.JsonCodec;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * File-backed {@link StorageService} persisting {@link NetworkSnapshot} envelopes as UTF-8 JSON files.
 */
public class FileStorageService implements StorageService {

    public static final String SNAPSHOT_EXTENSION = ".netscope.json";
    private static final Pattern SAFE_SLOT_ID = Pattern.compile("^[A-Za-z0-9_-]{1,96}$");

    private final Path storageDirectory;
    private final AtomicLong slotSequence = new AtomicLong(1L);

    public FileStorageService() {
        this(defaultStorageDirectory());
    }

    public FileStorageService(Path storageDirectory) {
        this.storageDirectory = Objects.requireNonNull(storageDirectory, "Storage directory must not be null")
                .toAbsolutePath()
                .normalize();
    }

    public static Path defaultStorageDirectory() {
        return Path.of(System.getProperty("user.home", "."), ".netscope", "snapshots");
    }

    public Path getStorageDirectory() {
        return storageDirectory;
    }

    @Override
    public synchronized SaveSlotInfo saveTopology(NetworkTopology topology, String slotName) {
        if (topology == null) {
            throw new ValidationException("Topology must not be null.");
        }
        if (slotName == null || slotName.isBlank()) {
            throw new ValidationException("Snapshot name must not be blank.");
        }
        NetworkValidator.validateTopologyIntegrity(topology);

        String trimmedName = slotName.trim();
        Instant now = Instant.now();
        String slotId = "slot-" + now.toEpochMilli() + "-" + slotSequence.getAndIncrement();

        NetworkTopology namedCopy = new NetworkTopology(
                topology.id(),
                trimmedName,
                topology.description(),
                topology.devices(),
                topology.connections(),
                now
        );
        String author = System.getProperty("user.name", "NetScope User");
        NetworkSnapshot snapshot = new NetworkSnapshot(
                slotId,
                namedCopy,
                now,
                author,
                "1.0",
                "Saved locally in netscope-storage"
        );

        String json = JsonCodec.serializeSnapshot(snapshot);
        Path targetFile = resolveSlotFile(slotId);
        writeAtomically(targetFile, json);
        return toSlotInfo(snapshot, targetFile);
    }

    @Override
    public synchronized NetworkSnapshot loadTopology(String slotId) {
        Path file = resolveSlotFile(slotId);
        if (!Files.isRegularFile(file)) {
            throw new TopologyException("Saved topology snapshot not found: " + slotId);
        }
        try {
            String json = Files.readString(file, StandardCharsets.UTF_8);
            return JsonCodec.parseSnapshot(json);
        } catch (IOException ex) {
            throw new NetScopeException("Failed to read snapshot '" + slotId + "': " + ex.getMessage(), ex);
        }
    }

    @Override
    public synchronized List<SaveSlotInfo> listSavedTopologies() {
        if (!Files.isDirectory(storageDirectory)) {
            return List.of();
        }
        List<SaveSlotInfo> slots = new ArrayList<>();
        try (Stream<Path> stream = Files.list(storageDirectory)) {
            List<Path> files = stream
                    .filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().endsWith(SNAPSHOT_EXTENSION))
                    .toList();
            for (Path file : files) {
                try {
                    String json = Files.readString(file, StandardCharsets.UTF_8);
                    NetworkSnapshot snapshot = JsonCodec.parseSnapshot(json);
                    slots.add(toSlotInfo(snapshot, file));
                } catch (RuntimeException | IOException ignored) {
                    // Skip unreadable or corrupted individual snapshot files so valid slots remain accessible
                }
            }
        } catch (IOException ex) {
            throw new NetScopeException("Failed to list saved snapshots: " + ex.getMessage(), ex);
        }
        slots.sort(Comparator.comparing(SaveSlotInfo::savedAt).reversed());
        return List.copyOf(slots);
    }

    @Override
    public synchronized void deleteSavedTopology(String slotId) {
        Path file = resolveSlotFile(slotId);
        if (!Files.isRegularFile(file)) {
            throw new TopologyException("Saved topology snapshot not found: " + slotId);
        }
        try {
            Files.delete(file);
        } catch (IOException ex) {
            throw new NetScopeException("Failed to delete snapshot '" + slotId + "': " + ex.getMessage(), ex);
        }
    }

    @Override
    public String exportTopologyJson(NetworkTopology topology) {
        return JsonCodec.serializeTopology(topology);
    }

    @Override
    public NetworkTopology importTopologyJson(String jsonPayload) {
        return JsonCodec.parseTopology(jsonPayload);
    }

    @Override
    public boolean isMockImplementation() {
        return false;
    }

    private Path resolveSlotFile(String slotId) {
        if (slotId == null || slotId.isBlank()) {
            throw new ValidationException("Snapshot slot id must not be blank.");
        }
        String trimmed = slotId.trim();
        if (!SAFE_SLOT_ID.matcher(trimmed).matches()) {
            throw new ValidationException("Invalid snapshot slot id: " + slotId);
        }
        Path resolved = storageDirectory.resolve(trimmed + SNAPSHOT_EXTENSION).normalize();
        if (!resolved.startsWith(storageDirectory)) {
            throw new ValidationException("Snapshot path escapes storage directory.");
        }
        return resolved;
    }

    private void writeAtomically(Path targetFile, String content) {
        try {
            Files.createDirectories(storageDirectory);
            Path tempFile = Files.createTempFile(storageDirectory, ".tmp-", SNAPSHOT_EXTENSION);
            try {
                Files.writeString(tempFile, content, StandardCharsets.UTF_8);
                try {
                    Files.move(tempFile, targetFile, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException ex) {
                    Files.move(tempFile, targetFile, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(tempFile);
            }
        } catch (IOException ex) {
            throw new NetScopeException("Failed to write snapshot to disk: " + ex.getMessage(), ex);
        }
    }

    private SaveSlotInfo toSlotInfo(NetworkSnapshot snapshot, Path file) {
        return new SaveSlotInfo(
                snapshot.snapshotId(),
                snapshot.topology().name(),
                snapshot.createdAt(),
                snapshot.topology().devices().size(),
                snapshot.topology().connections().size(),
                "JSON (File Store)",
                file.toString()
        );
    }
}
