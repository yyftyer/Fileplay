package ru.fileplay;

import net.minecraft.server.MinecraftServer;
import java.util.*;

public final class PlaybackQueue {
    private final Deque<QueuedTrack> queue = new ArrayDeque<>();
    private QueuedTrack current;
    private Vote vote;
    private long playbackId;

    public synchronized QueuedTrack enqueue(MusicLibrary.Track track, UUID requesterId, String requesterName) {
        QueuedTrack item = new QueuedTrack(track.id(), track.title(), requesterId, requesterName);
        if (current == null) { current = item; playbackId++; } else queue.addLast(item);
        return item;
    }
    public synchronized Optional<QueuedTrack> current() { return Optional.ofNullable(current); }
    public synchronized List<QueuedTrack> queued() { return List.copyOf(queue); }
    public synchronized Optional<QueuedTrack> skip() { current = queue.pollFirst(); playbackId++; vote = null; return Optional.ofNullable(current); }
    public synchronized VoteResult startVote(UUID initiator, long now) {
        if (current == null) return VoteResult.NO_TRACK;
        if (vote != null && vote.playbackId == playbackId && now < vote.expiresAt) return VoteResult.ALREADY_ACTIVE;
        vote = new Vote(playbackId, now + 30_000L); vote.yes.add(initiator); return VoteResult.STARTED;
    }
    public synchronized VoteResult castVote(UUID player, boolean yes, MinecraftServer server, long now) {
        if (current == null || vote == null || vote.playbackId != playbackId) return VoteResult.NO_VOTE;
        if (now >= vote.expiresAt) { vote = null; return VoteResult.EXPIRED; }
        if (server.getPlayerList().getPlayer(player) == null) return VoteResult.NOT_ONLINE;
        vote.yes.remove(player); vote.no.remove(player); (yes ? vote.yes : vote.no).add(player);
        int eligible = server.getPlayerList().getPlayers().size();
        int required = Math.max(1, (int)Math.ceil(eligible * 0.60));
        if (vote.yes.size() >= required) { vote = null; return VoteResult.PASSED; }
        return VoteResult.RECORDED;
    }
    public synchronized boolean expireVote(long now) { if (vote != null && now >= vote.expiresAt) { vote = null; return true; } return false; }
    public enum VoteResult { STARTED, ALREADY_ACTIVE, NO_TRACK, NO_VOTE, EXPIRED, NOT_ONLINE, RECORDED, PASSED }
    public record QueuedTrack(String trackId, String title, UUID requesterId, String requesterName) { }
    private static final class Vote {
        final long playbackId, expiresAt; final Set<UUID> yes = new HashSet<>(), no = new HashSet<>();
        Vote(long playbackId, long expiresAt) { this.playbackId = playbackId; this.expiresAt = expiresAt; }
    }
}
