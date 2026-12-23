package ru.fileplay;

import java.io.IOException;
import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioSystem;
import java.io.InputStream;
import java.nio.file.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

public final class MusicLibrary implements AutoCloseable {
    private static final Set<String> EXTENSIONS = Set.of("ogg", "mp3", "wav", "flac", "m4a", "aac");
    private final Path directory;
    private final Map<String, Track> tracks = new ConcurrentHashMap<>();
    private final AtomicBoolean running = new AtomicBoolean();
    private WatchService watchService;
    private Thread watcher;

    public MusicLibrary(Path serverDirectory) {
        directory = serverDirectory.resolve("fileplaymusik").toAbsolutePath().normalize();
    }

    public Path getDirectory() { return directory; }

    public void start() {
        try {
            Files.createDirectories(directory);
            scan();
            watchService = FileSystems.getDefault().newWatchService();
            directory.register(watchService, StandardWatchEventKinds.ENTRY_CREATE,
                    StandardWatchEventKinds.ENTRY_DELETE, StandardWatchEventKinds.ENTRY_MODIFY);
            running.set(true);
            watcher = new Thread(this::watchLoop, "Fileplay-Library-Watcher");
            watcher.setDaemon(true);
            watcher.start();
        } catch (IOException e) {
            Fileplay.LOGGER.error("Could not initialize Fileplay music library", e);
        }
    }

    public Collection<Track> getTracks() {
        return tracks.values().stream()
                .sorted(Comparator.comparing(Track::title, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    public Optional<Track> find(String id) {
        if (id == null || id.isBlank()) return Optional.empty();
        Track exact = tracks.get(id);
        if (exact != null) return Optional.of(exact);
        List<Track> matches = tracks.values().stream()
                .filter(track -> track.id().startsWith(id))
                .limit(2)
                .toList();
        return matches.size() == 1 ? Optional.of(matches.get(0)) : Optional.empty();
    }

    private void scan() throws IOException {
        try (Stream<Path> files = Files.list(directory)) {
            files.filter(Files::isRegularFile).filter(this::isAudio).forEach(this::index);
        }
    }

    private boolean isAudio(Path path) {
        String name = path.getFileName().toString();
        int dot = name.lastIndexOf('.');
        return dot > 0 && EXTENSIONS.contains(name.substring(dot + 1).toLowerCase(Locale.ROOT));
    }

    private void index(Path path) {
        try {
            Path normalized = path.toAbsolutePath().normalize();
            if (!normalized.getParent().equals(directory) || !Files.isRegularFile(normalized)) return;
            String name = normalized.getFileName().toString();
            String hash = sha256(normalized);
            String title = name.substring(0, name.lastIndexOf('.'));
            // A file may be rewritten in place; discard its previous content hash to avoid stale duplicates.
            tracks.entrySet().removeIf(entry -> entry.getValue().fileName().equals(name));
            long durationMillis = readDurationMillis(normalized);
            tracks.put(hash, new Track(hash, hash, name, title, Files.size(normalized), durationMillis, normalized));
        } catch (IOException e) {
            Fileplay.LOGGER.warn("Could not index audio file {}", path, e);
        }
    }

    private static long readDurationMillis(Path path) {
        try {
            AudioFileFormat audio = AudioSystem.getAudioFileFormat(path.toFile());
            Object duration = audio.properties().get("duration");
            if (duration instanceof Number number && number.longValue() > 0L)
                return number.longValue() / 1_000L;
            int frames = audio.getFrameLength();
            float frameRate = audio.getFormat().getFrameRate();
            if (frames > 0 && frameRate > 0.0f) return Math.round(frames * 1000.0 / frameRate);
        } catch (Exception ignored) {
            // Some containers do not expose duration in their header. Playback remains available,
            // but automatic advance is disabled for those tracks until a duration can be determined.
        }
        return 0L;
    }

    private static String sha256(Path path) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream input = Files.newInputStream(path)) {
                byte[] buffer = new byte[64 * 1024];
                int read;
                while ((read = input.read(buffer)) != -1) digest.update(buffer, 0, read);
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is required by the Java runtime", impossible);
        }
    }

    private void watchLoop() {
        while (running.get()) {
            try {
                WatchKey key = watchService.take();
                for (WatchEvent<?> event : key.pollEvents()) {
                    if (!(event.context() instanceof Path relative)) continue;
                    Path changed = directory.resolve(relative).normalize();
                    if (!changed.getParent().equals(directory)) continue;
                    if (event.kind() == StandardWatchEventKinds.ENTRY_DELETE) {
                        String name = relative.toString();
                        tracks.entrySet().removeIf(entry -> entry.getValue().fileName().equals(name));
                    } else if (isAudio(changed)) {
                        Thread.sleep(250);
                        index(changed);
                    }
                }
                if (!key.reset()) break;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            } catch (ClosedWatchServiceException e) {
                break;
            } catch (Exception e) {
                Fileplay.LOGGER.warn("Fileplay library watcher error", e);
            }
        }
    }

    @Override public void close() {
        running.set(false);
        try { if (watchService != null) watchService.close(); } catch (IOException ignored) { }
        if (watcher != null) watcher.interrupt();
    }

    public record Track(String id, String sha256, String fileName, String title, long size, long durationMillis, Path path) { }
}
