package ru.fileplay;

import com.google.gson.*;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;

/** Server-persisted playlists. Ownership is always keyed by the player's UUID. */
public final class PlayerPlaylists {
    private final Path file;
    private final Map<UUID, Map<String, List<String>>> playlists = new HashMap<>();

    public PlayerPlaylists(Path file) {
        this.file = file;
        load();
    }

    public synchronized boolean create(UUID owner, String name) {
        String key = normalize(name);
        if (key.isBlank() || key.length() > 32) return false;
        Map<String, List<String>> owned = playlists.computeIfAbsent(owner, ignored -> new TreeMap<>(String.CASE_INSENSITIVE_ORDER));
        if (owned.size() >= 50 || owned.containsKey(key)) return false;
        owned.put(key, new ArrayList<>());
        save();
        return true;
    }

    public synchronized boolean delete(UUID owner, String name) {
        Map<String, List<String>> owned = playlists.get(owner);
        if (owned == null || owned.remove(normalize(name)) == null) return false;
        if (owned.isEmpty()) playlists.remove(owner);
        save();
        return true;
    }

    public synchronized boolean add(UUID owner, String name, String trackId) {
        List<String> tracks = owned(owner, name);
        if (tracks == null || tracks.size() >= 100 || tracks.contains(trackId)) return false;
        tracks.add(trackId);
        save();
        return true;
    }

    public synchronized boolean remove(UUID owner, String name, String trackId) {
        List<String> tracks = owned(owner, name);
        if (tracks == null || !tracks.remove(trackId)) return false;
        save();
        return true;
    }

    public synchronized Map<String, List<String>> list(UUID owner) {
        Map<String, List<String>> owned = playlists.get(owner);
        if (owned == null) return Map.of();
        Map<String, List<String>> copy = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        owned.forEach((name, tracks) -> copy.put(name, List.copyOf(tracks)));
        return Collections.unmodifiableMap(copy);
    }

    public synchronized Optional<List<String>> get(UUID owner, String name) {
        List<String> tracks = owned(owner, name);
        return tracks == null ? Optional.empty() : Optional.of(List.copyOf(tracks));
    }

    private List<String> owned(UUID owner, String name) {
        Map<String, List<String>> owned = playlists.get(owner);
        return owned == null ? null : owned.get(normalize(name));
    }

    private static String normalize(String value) {
        return value == null ? "" : value.trim().replaceAll("[\\r\\n\\t]", " ");
    }

    private void load() {
        if (!Files.isRegularFile(file)) return;
        try {
            JsonObject root = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            for (var ownerEntry : root.entrySet()) {
                UUID owner = UUID.fromString(ownerEntry.getKey());
                if (!ownerEntry.getValue().isJsonObject()) continue;
                Map<String, List<String>> owned = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
                for (var playlistEntry : ownerEntry.getValue().getAsJsonObject().entrySet()) {
                    if (!playlistEntry.getValue().isJsonArray()) continue;
                    List<String> ids = new ArrayList<>();
                    for (JsonElement element : playlistEntry.getValue().getAsJsonArray())
                        if (element.isJsonPrimitive()) ids.add(element.getAsString());
                    owned.put(playlistEntry.getKey(), ids);
                }
                playlists.put(owner, owned);
            }
        } catch (Exception e) {
            Fileplay.LOGGER.error("Could not load playlists from {}", file, e);
        }
    }

    private void save() {
        try {
            Files.createDirectories(file.getParent());
            JsonObject root = new JsonObject();
            for (var owner : playlists.entrySet()) {
                JsonObject owned = new JsonObject();
                for (var playlist : owner.getValue().entrySet()) {
                    JsonArray ids = new JsonArray();
                    playlist.getValue().forEach(ids::add);
                    owned.add(playlist.getKey(), ids);
                }
                root.add(owner.getKey().toString(), owned);
            }
            Path tmp = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(tmp, new GsonBuilder().setPrettyPrinting().create().toJson(root));
            try { Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
            catch (AtomicMoveNotSupportedException ignored) { Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING); }
        } catch (IOException e) {
            Fileplay.LOGGER.error("Could not save playlists to {}", file, e);
        }
    }
}
