package ru.fileplay;

import com.google.gson.*;
import net.minecraft.server.MinecraftServer;

import java.io.IOException;
import java.nio.file.*;
import java.util.*;

public final class PlaybackQueue {
    private final Deque<QueuedTrack> queue = new ArrayDeque<>();
    private final Path persistenceFile;
    private QueuedTrack current;
    private Vote vote;
    private long playbackId;
    private long positionTicks;
    private long lastStartedGameTime = -1L;
    private boolean paused;

    public PlaybackQueue(Path persistenceFile) {
        this.persistenceFile = persistenceFile;
        load();
    }

    public synchronized boolean canEnqueue() { return current == null || queue.size() < FileplayConfig.maxQueuedTracks(); }

    public synchronized QueuedTrack enqueue(MusicLibrary.Track track, UUID requesterId, String requesterName) {
        if (!canEnqueue()) throw new IllegalStateException("Fileplay queue is full");
        QueuedTrack item = new QueuedTrack(track.id(), track.title(), requesterId, requesterName);
        if (current == null) {
            current = item;
            playbackId++;
            positionTicks = 0L;
            lastStartedGameTime = -1L;
            paused = false;
        } else queue.addLast(item);
        save();
        return item;
    }

    public synchronized Optional<QueuedTrack> current() { return Optional.ofNullable(current); }
    public synchronized List<QueuedTrack> queued() { return List.copyOf(queue); }
    public synchronized long playbackId() { return playbackId; }
    public synchronized boolean paused() { return paused; }
    public synchronized long positionTicks(long gameTime) {
        return positionTicks + (!paused && lastStartedGameTime >= 0L ? Math.max(0L, gameTime - lastStartedGameTime) : 0L);
    }
    public synchronized void startPlayback(long gameTime) {
        if (current == null) return;
        positionTicks = 0L;
        lastStartedGameTime = gameTime;
        paused = false;
        save();
    }
    public synchronized void pause(long gameTime) {
        if (current == null || paused) return;
        positionTicks = positionTicks(gameTime);
        paused = true;
        lastStartedGameTime = gameTime;
        save();
    }
    public synchronized void resume(long gameTime) {
        if (current == null || !paused) return;
        paused = false;
        lastStartedGameTime = gameTime;
        save();
    }
    public synchronized void seekTo(long targetTicks, long gameTime) {
        if (current == null) return;
        positionTicks = Math.max(0L, targetTicks);
        if (!paused) lastStartedGameTime = gameTime;
        save();
    }

    public synchronized Optional<QueuedTrack> skip() {
        current = queue.pollFirst();
        playbackId++;
        positionTicks = 0L;
        lastStartedGameTime = -1L;
        paused = false;
        vote = null;
        save();
        return Optional.ofNullable(current);
    }

    public synchronized VoteResult startVote(UUID initiator, MinecraftServer server, long now) {
        if (current == null) return VoteResult.NO_TRACK;
        if (vote != null && vote.playbackId == playbackId && now < vote.expiresAt) return VoteResult.ALREADY_ACTIVE;
        Set<UUID> electorate = new HashSet<>();
        server.getPlayerList().getPlayers().forEach(player -> electorate.add(player.getUUID()));
        if (!electorate.contains(initiator)) return VoteResult.NOT_ONLINE;
        vote = new Vote(playbackId, now + 30_000L, electorate);
        vote.yes.add(initiator);
        if (hasVotePassed(server)) { vote = null; return VoteResult.PASSED; }
        return VoteResult.STARTED;
    }

    public synchronized VoteResult castVote(UUID player, boolean yes, MinecraftServer server, long now) {
        if (current == null || vote == null || vote.playbackId != playbackId) return VoteResult.NO_VOTE;
        if (now >= vote.expiresAt) { vote = null; return VoteResult.EXPIRED; }
        if (!vote.electorate.contains(player) || server.getPlayerList().getPlayer(player) == null)
            return VoteResult.NOT_ONLINE;
        if (vote.yes.contains(player) || vote.no.contains(player)) return VoteResult.ALREADY_VOTED;
        (yes ? vote.yes : vote.no).add(player);
        if (hasVotePassed(server)) { vote = null; return VoteResult.PASSED; }
        return VoteResult.RECORDED;
    }

    private boolean hasVotePassed(MinecraftServer server) {
        if (vote == null) return false;
        int eligibleOnline = 0;
        int yesOnline = 0;
        for (UUID id : vote.electorate) {
            if (server.getPlayerList().getPlayer(id) != null) {
                eligibleOnline++;
                if (vote.yes.contains(id)) yesOnline++;
            }
        }
        int required = Math.max(1, (int)Math.ceil(eligibleOnline * FileplayConfig.voteSkipThreshold()));
        return eligibleOnline > 0 && yesOnline >= required;
    }

    public synchronized boolean expireVote(long now) {
        if (vote != null && now >= vote.expiresAt) { vote = null; return true; }
        return false;
    }

    private void load() {
        if (!Files.isRegularFile(persistenceFile)) return;
        try {
            JsonObject root = JsonParser.parseString(Files.readString(persistenceFile)).getAsJsonObject();
            playbackId = root.has("playbackId") ? root.get("playbackId").getAsLong() : 0L;
            if (root.has("current") && root.get("current").isJsonObject()) current = readTrack(root.getAsJsonObject("current"));
            if (root.has("queue") && root.get("queue").isJsonArray()) {
                for (JsonElement element : root.getAsJsonArray("queue")) if (element.isJsonObject()) queue.addLast(readTrack(element.getAsJsonObject()));
            }
        } catch (Exception e) {
            Fileplay.LOGGER.error("Could not load persisted Fileplay queue from {}", persistenceFile, e);
        }
    }

    private void save() {
        try {
            Files.createDirectories(persistenceFile.getParent());
            JsonObject root = new JsonObject();
            root.addProperty("playbackId", playbackId);
            if (current != null) root.add("current", writeTrack(current));
            JsonArray items = new JsonArray();
            for (QueuedTrack item : queue) items.add(writeTrack(item));
            root.add("queue", items);
            Path temporary = persistenceFile.resolveSibling(persistenceFile.getFileName() + ".tmp");
            Files.writeString(temporary, new GsonBuilder().setPrettyPrinting().create().toJson(root));
            try { Files.move(temporary, persistenceFile, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
            catch (AtomicMoveNotSupportedException ignored) { Files.move(temporary, persistenceFile, StandardCopyOption.REPLACE_EXISTING); }
        } catch (IOException e) {
            Fileplay.LOGGER.error("Could not save Fileplay queue to {}", persistenceFile, e);
        }
    }

    private static JsonObject writeTrack(QueuedTrack item) {
        JsonObject json = new JsonObject();
        json.addProperty("trackId", item.trackId());
        json.addProperty("title", item.title());
        json.addProperty("requesterId", item.requesterId().toString());
        json.addProperty("requesterName", item.requesterName());
        return json;
    }

    private static QueuedTrack readTrack(JsonObject json) {
        return new QueuedTrack(json.get("trackId").getAsString(), json.get("title").getAsString(),
                UUID.fromString(json.get("requesterId").getAsString()), json.get("requesterName").getAsString());
    }

    public enum VoteResult { STARTED, ALREADY_ACTIVE, ALREADY_VOTED, NO_TRACK, NO_VOTE, EXPIRED, NOT_ONLINE, RECORDED, PASSED }
    public record QueuedTrack(String trackId, String title, UUID requesterId, String requesterName) { }

    private static final class Vote {
        final long playbackId, expiresAt;
        final Set<UUID> electorate;
        final Set<UUID> yes = new HashSet<>(), no = new HashSet<>();
        Vote(long playbackId, long expiresAt, Set<UUID> electorate) {
            this.playbackId = playbackId;
            this.expiresAt = expiresAt;
            this.electorate = Set.copyOf(electorate);
        }
    }
}
