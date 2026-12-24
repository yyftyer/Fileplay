package ru.fileplay;

import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.network.PacketDistributor;
import ru.fileplay.client.ClientAudioPlayer;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.BitSet;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.regex.Pattern;

/** Client-side verified audio cache and synchronized playback handoff. */
public final class ClientAudioCache {
    private static final Pattern SHA256 = Pattern.compile("[a-f0-9]{64}");
    private static final Map<String, Transfer> TRANSFERS = new HashMap<>();
    private static volatile List<NetworkPayloads.TrackInfo> catalog = List.of();
    private static volatile List<NetworkPayloads.QueueEntry> queueEntries = List.of();
    private static volatile List<NetworkPayloads.PlaylistInfo> playlists = List.of();
    private static volatile String selectedTrackHash = "";
    private static volatile PendingPlayback pendingPlayback;

    private ClientAudioCache() {}

    public static void requestCatalog() {
        PacketDistributor.sendToServer(new NetworkPayloads.RequestCatalog());
    }

    public static List<NetworkPayloads.TrackInfo> catalog() {
        return catalog;
    }

    public static List<NetworkPayloads.QueueEntry> queueEntries() { return queueEntries; }
    public static List<NetworkPayloads.PlaylistInfo> playlists() { return playlists; }
    public static void requestPlaylists() { PacketDistributor.sendToServer(new NetworkPayloads.RequestPlaylists()); }
    public static void acceptPlaylists(List<NetworkPayloads.PlaylistInfo> values) { playlists = List.copyOf(values); }
    public static void playlistAction(NetworkPayloads.PlaylistActionType action, String name, String trackHash) {
        PacketDistributor.sendToServer(new NetworkPayloads.PlaylistAction(action, name, trackHash == null ? "" : trackHash));
    }
    public static void setSelectedTrackHash(String hash) { selectedTrackHash = hash == null ? "" : hash; }
    public static String selectedTrackHash() { return selectedTrackHash; }
    public static void requestQueue() { PacketDistributor.sendToServer(new NetworkPayloads.RequestQueue()); }
    public static void acceptQueue(List<NetworkPayloads.QueueEntry> entries) { queueEntries = List.copyOf(entries); }

    public static void acceptCatalog(List<NetworkPayloads.TrackInfo> tracks) {
        catalog = List.copyOf(tracks);
        Fileplay.LOGGER.info("Received Fileplay catalog: {} tracks", catalog.size());
    }

    public static void acceptPlaybackState(NetworkPayloads.PlaybackState state) {
        if (state.hash().isEmpty()) {
            pendingPlayback = null;
            ClientAudioPlayer.stop();
            return;
        }
        long gameTime = Minecraft.getInstance().level == null ? 0L : Minecraft.getInstance().level.getGameTime();
        pendingPlayback = new PendingPlayback(state, gameTime);
        Path cached = cachedFile(state.hash());
        if (cached != null) startPendingPlayback(cached);
        else request(state.hash());
    }

    private static synchronized void startPendingPlayback(Path file) {
        PendingPlayback pending = pendingPlayback;
        if (pending == null) return;
        long now = Minecraft.getInstance().level == null ? pending.receivedAtGameTime : Minecraft.getInstance().level.getGameTime();
        long ticks = pending.state.positionTicks();
        if (!pending.state.paused()) ticks += Math.max(0L, now - pending.receivedAtGameTime);
        ClientAudioPlayer.setCurrentRequester(pending.state.requesterId());
        ClientAudioPlayer.play(file, ticks * 50L);
        if (pending.state.paused()) ClientAudioPlayer.pause();
    }

    public static long currentDurationMillis() {
        PendingPlayback pending = pendingPlayback;
        if (pending == null) return 0L;
        return catalog.stream().filter(track -> track.hash().equals(pending.state.hash()))
                .mapToLong(NetworkPayloads.TrackInfo::durationMillis).findFirst().orElse(0L);
    }

    public static void seekBySeconds(int deltaSeconds) {
        PendingPlayback pending = pendingPlayback;
        if (pending == null) return;
        long targetMillis = Math.max(0L, ClientAudioPlayer.positionMillis() + deltaSeconds * 1_000L);
        PacketDistributor.sendToServer(new NetworkPayloads.RequestSeek(pending.state.playbackId(), targetMillis / 50L));
    }

    public static String nowPlayingLabel() {
        PendingPlayback pending = pendingPlayback;
        if (pending == null) return "—";
        return pending.state.title() + " — " + pending.state.requesterName();
    }

    public static synchronized void reset() {
        pendingPlayback = null;
        catalog = List.of();
        queueEntries = List.of();
        playlists = List.of();
        selectedTrackHash = "";
        TRANSFERS.clear();
    }

    public static void enqueue(String sha256) {
        PacketDistributor.sendToServer(new NetworkPayloads.RequestEnqueue(sha256));
    }

    public static void request(String sha256) {
        if (sha256 == null || !SHA256.matcher(sha256).matches()) return;
        PacketDistributor.sendToServer(new NetworkPayloads.RequestTrack(sha256));
    }

    public static synchronized Path cachedFile(String sha256) {
        if (!SHA256.matcher(sha256).matches()) return null;
        Path file = cacheDirectory().resolve(sha256 + ".audio");
        return Files.isRegularFile(file) ? file : null;
    }

    public static synchronized void accept(NetworkPayloads.TrackChunk chunk) {
        if (!SHA256.matcher(chunk.hash()).matches() || chunk.data().length > NetworkPayloads.CHUNK_BYTES ||
                chunk.totalChunks() < 1 || chunk.index() < 0 || chunk.index() >= chunk.totalChunks() ||
                chunk.totalBytes() < 1 || chunk.totalBytes() > 256L * 1024L * 1024L) return;
        try {
            Path directory = cacheDirectory();
            Files.createDirectories(directory);
            Path part = directory.resolve(chunk.hash() + ".part");
            Transfer transfer = TRANSFERS.get(chunk.hash());
            if (transfer == null) {
                transfer = new Transfer(part, chunk.totalChunks(), chunk.totalBytes());
                TRANSFERS.put(chunk.hash(), transfer);
                try (RandomAccessFile file = new RandomAccessFile(part.toFile(), "rw")) {
                    file.setLength(chunk.totalBytes());
                }
            }
            if (transfer.totalChunks != chunk.totalChunks() || transfer.totalBytes != chunk.totalBytes()) {
                TRANSFERS.remove(chunk.hash());
                Files.deleteIfExists(part);
                return;
            }
            if (!transfer.received.get(chunk.index())) {
                long offset = (long) chunk.index() * NetworkPayloads.CHUNK_BYTES;
                try (RandomAccessFile file = new RandomAccessFile(part.toFile(), "rw")) {
                    file.seek(offset);
                    file.write(chunk.data());
                }
                transfer.received.set(chunk.index());
                transfer.receivedCount++;
            }
            if (transfer.receivedCount == transfer.totalChunks) {
                if (!sha256(part).equals(chunk.hash())) {
                    TRANSFERS.remove(chunk.hash());
                    Files.deleteIfExists(part);
                    Fileplay.LOGGER.warn("Fileplay cache hash mismatch for {}", chunk.hash());
                    return;
                }
                Path destination = directory.resolve(chunk.hash() + ".audio");
                try { Files.move(part, destination, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
                catch (AtomicMoveNotSupportedException ignored) {
                    Files.move(part, destination, StandardCopyOption.REPLACE_EXISTING);
                }
                TRANSFERS.remove(chunk.hash());
                Fileplay.LOGGER.info("Cached Fileplay track {}", chunk.hash());
                Minecraft.getInstance().execute(() -> {
                    PendingPlayback pending = pendingPlayback;
                    if (pending == null) return;
                    if (pending.state.hash().equals(chunk.hash())) startPendingPlayback(destination);
                    else if (cachedFile(pending.state.hash()) == null) request(pending.state.hash());
                });
            }
        } catch (IOException e) {
            TRANSFERS.remove(chunk.hash());
            Fileplay.LOGGER.warn("Could not write Fileplay cache chunk", e);
        }
    }

    private static Path cacheDirectory() {
        return Minecraft.getInstance().gameDirectory.toPath().resolve("fileplay").resolve("cache");
    }

    private static String sha256(Path file) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (var input = Files.newInputStream(file)) {
                byte[] buffer = new byte[64 * 1024];
                int read;
                while ((read = input.read(buffer)) != -1) digest.update(buffer, 0, read);
            }
            return java.util.HexFormat.of().formatHex(digest.digest());
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private record PendingPlayback(NetworkPayloads.PlaybackState state, long receivedAtGameTime) { }

    private static final class Transfer {
        final Path part;
        final int totalChunks;
        final long totalBytes;
        final BitSet received;
        int receivedCount;
        Transfer(Path part, int totalChunks, long totalBytes) {
            this.part = part;
            this.totalChunks = totalChunks;
            this.totalBytes = totalBytes;
            this.received = new BitSet(totalChunks);
        }
    }
}
