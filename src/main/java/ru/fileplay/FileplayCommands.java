package ru.fileplay;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import java.util.function.Supplier;

public final class FileplayCommands {
    private FileplayCommands() { }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher,
                                Supplier<MusicLibrary> library,
                                Supplier<PlaybackQueue> queueSupplier, Supplier<PlayerPlaylists> playlistSupplier) {
        dispatcher.register(Commands.literal("fileplay")
            .then(Commands.literal("list").executes(ctx -> {
                MusicLibrary lib = library.get();
                if (lib == null) { ctx.getSource().sendFailure(Component.literal("Fileplay library is not ready.")); return 0; }
                var tracks = lib.getTracks();
                ctx.getSource().sendSuccess(() -> Component.literal("Fileplay: " + tracks.size() + " audio file(s)."), false);
                tracks.stream().limit(20).forEach(track ->
                    ctx.getSource().sendSuccess(() -> Component.literal(track.id().substring(0, 8) + " — " + track.title()), false));
                return tracks.size();
            }))
            .then(Commands.literal("add").then(Commands.argument("trackId", StringArgumentType.word()).executes(ctx -> {
                MusicLibrary lib = library.get();
                PlaybackQueue queue = queueSupplier.get();
                if (lib == null || queue == null) { ctx.getSource().sendFailure(Component.literal("Fileplay is not ready.")); return 0; }
                String id = StringArgumentType.getString(ctx, "trackId");
                var track = lib.find(id);
                if (track.isEmpty()) { ctx.getSource().sendFailure(Component.literal("Unknown track ID. Use /fileplay list.")); return 0; }
                ServerPlayer player = ctx.getSource().getPlayerOrException();
                if (!queue.canEnqueue()) {
                    ctx.getSource().sendFailure(Component.literal("Fileplay queue is full (maximum 500 queued tracks)."));
                    return 0;
                }
                boolean wasIdle = queue.current().isEmpty();
                var item = queue.enqueue(track.get(), player.getUUID(), player.getGameProfile().getName());
                boolean becameCurrent = wasIdle;
                if (becameCurrent) {
                    queue.startPlayback(ctx.getSource().getServer().overworld().getGameTime());
                    NetworkPayloads.broadcastPlaybackState(ctx.getSource().getServer());
                }
                String state = becameCurrent ? "Selected as current" : "Added to queue";
                ctx.getSource().getServer().getPlayerList().broadcastSystemMessage(
                    Component.literal("[Fileplay] " + state + ": " + item.title() + " (by " + item.requesterName() + ")"), false);
                return 1;
            })))
            .then(Commands.literal("queue").executes(ctx -> {
                PlaybackQueue queue = queueSupplier.get();
                if (queue == null) { ctx.getSource().sendFailure(Component.literal("Fileplay is not ready.")); return 0; }
                var current = queue.current();
                ctx.getSource().sendSuccess(() -> Component.literal("Current: " + current.map(PlaybackQueue.QueuedTrack::title).orElse("nothing")), false);
                int i = 1;
                for (var item : queue.queued()) {
                    final int index = i++;
                    ctx.getSource().sendSuccess(() -> Component.literal(index + ". " + item.title() + " — " + item.requesterName()), false);
                }
                return 1;
            }))
            .then(Commands.literal("skip").requires(source -> source.hasPermission(2)).executes(ctx -> {
                PlaybackQueue queue = queueSupplier.get();
                if (queue == null) return 0;
                var next = queue.skip();
                if (next.isPresent()) queue.startPlayback(ctx.getSource().getServer().overworld().getGameTime());
                NetworkPayloads.broadcastPlaybackState(ctx.getSource().getServer());
                ctx.getSource().getServer().getPlayerList().broadcastSystemMessage(
                    Component.literal("[Fileplay] Skipped. Next: " + next.map(PlaybackQueue.QueuedTrack::title).orElse("queue empty")), false);
                return 1;
            }))
            .then(Commands.literal("voteskip").executes(ctx -> {
                PlaybackQueue queue = queueSupplier.get();
                if (queue == null) return 0;
                ServerPlayer player = ctx.getSource().getPlayerOrException();
                var result = queue.startVote(player.getUUID(), ctx.getSource().getServer(), System.currentTimeMillis());
                if (result == PlaybackQueue.VoteResult.PASSED) {
                    var next = queue.skip();
                    if (next.isPresent()) queue.startPlayback(ctx.getSource().getServer().overworld().getGameTime());
                    NetworkPayloads.broadcastPlaybackState(ctx.getSource().getServer());
                    ctx.getSource().getServer().getPlayerList().broadcastSystemMessage(
                        Component.literal("[Fileplay] Vote passed immediately. Next: " + next.map(PlaybackQueue.QueuedTrack::title).orElse("queue empty")), false);
                    return 1;
                }
                if (result != PlaybackQueue.VoteResult.STARTED) {
                    ctx.getSource().sendFailure(Component.literal("Cannot start vote: " + result.name()));
                    return 0;
                }
                ctx.getSource().getServer().getPlayerList().broadcastSystemMessage(
                    Component.literal("[Fileplay] Vote skip started by " + player.getGameProfile().getName() + ". Use /fileplay vote yes|no (30 seconds)."), false);
                return 1;
            }))
            .then(Commands.literal("pause").requires(source -> source.hasPermission(2)).executes(ctx -> {
                PlaybackQueue queue = queueSupplier.get();
                if (queue == null) return 0;
                queue.pause(ctx.getSource().getServer().overworld().getGameTime());
                NetworkPayloads.broadcastPlaybackState(ctx.getSource().getServer());
                return 1;
            }))
            .then(Commands.literal("resume").requires(source -> source.hasPermission(2)).executes(ctx -> {
                PlaybackQueue queue = queueSupplier.get();
                if (queue == null) return 0;
                queue.resume(ctx.getSource().getServer().overworld().getGameTime());
                NetworkPayloads.broadcastPlaybackState(ctx.getSource().getServer());
                return 1;
            }))
            .then(Commands.literal("vote")
                .then(Commands.literal("yes").executes(ctx -> castVote(ctx.getSource(), queueSupplier, true)))
                .then(Commands.literal("no").executes(ctx -> castVote(ctx.getSource(), queueSupplier, false))))
        );

        dispatcher.register(Commands.literal("fileplay")
            .then(Commands.literal("playlist")
                .then(Commands.literal("create").then(Commands.argument("name", StringArgumentType.string()).executes(ctx -> {
                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                    PlayerPlaylists store = playlistSupplier.get();
                    boolean ok = store != null && store.create(player.getUUID(), StringArgumentType.getString(ctx, "name"));
                    if (ok) ctx.getSource().sendSuccess(() -> Component.literal("Playlist created."), false);
                    else ctx.getSource().sendFailure(Component.literal("Cannot create playlist (name may already exist or be invalid)."));
                    return ok ? 1 : 0;
                })))
                .then(Commands.literal("delete").then(Commands.argument("name", StringArgumentType.string()).executes(ctx -> {
                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                    PlayerPlaylists store = playlistSupplier.get();
                    boolean ok = store != null && store.delete(player.getUUID(), StringArgumentType.getString(ctx, "name"));
                    if (ok) ctx.getSource().sendSuccess(() -> Component.literal("Playlist deleted."), false);
                    else ctx.getSource().sendFailure(Component.literal("Playlist not found; only your own playlists can be deleted."));
                    return ok ? 1 : 0;
                })))
                .then(Commands.literal("list").executes(ctx -> {
                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                    PlayerPlaylists store = playlistSupplier.get();
                    if (store == null) return 0;
                    var owned = store.list(player.getUUID());
                    ctx.getSource().sendSuccess(() -> Component.literal("Your playlists: " + owned.size()), false);
                    owned.forEach((name, ids) -> ctx.getSource().sendSuccess(() -> Component.literal(name + " (" + ids.size() + " tracks)"), false));
                    return owned.size();
                }))
                .then(Commands.literal("play").then(Commands.argument("name", StringArgumentType.string()).executes(ctx -> {
                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                    PlayerPlaylists store = playlistSupplier.get();
                    MusicLibrary lib = library.get();
                    PlaybackQueue queue = queueSupplier.get();
                    if (store == null || lib == null || queue == null) return 0;
                    var ids = store.get(player.getUUID(), StringArgumentType.getString(ctx, "name"));
                    if (ids.isEmpty()) {
                        ctx.getSource().sendFailure(Component.literal("Playlist not found."));
                        return 0;
                    }
                    boolean wasIdle = queue.current().isEmpty();
                    int added = 0;
                    for (String id : ids.get()) {
                        var track = lib.find(id);
                        if (track.isPresent()) {
                            queue.enqueue(track.get(), player.getUUID(), player.getGameProfile().getName());
                            added++;
                        }
                    }
                    if (wasIdle && queue.current().isPresent()) {
                        queue.startPlayback(ctx.getSource().getServer().overworld().getGameTime());
                        NetworkPayloads.broadcastPlaybackState(ctx.getSource().getServer());
                    }
                    final int count = added;
                    ctx.getSource().sendSuccess(() -> Component.literal("Queued " + count + " track(s) from playlist."), false);
                    return added;
                })))
                .then(Commands.literal("add").then(Commands.argument("name", StringArgumentType.string())
                    .then(Commands.argument("trackId", StringArgumentType.word()).executes(ctx -> {
                        ServerPlayer player = ctx.getSource().getPlayerOrException();
                        PlayerPlaylists store = playlistSupplier.get();
                        MusicLibrary lib = library.get();
                        String trackId = StringArgumentType.getString(ctx, "trackId");
                        boolean validTrack = lib != null && lib.find(trackId).isPresent();
                        boolean ok = store != null && validTrack && store.add(player.getUUID(), StringArgumentType.getString(ctx, "name"), trackId);
                        if (ok) ctx.getSource().sendSuccess(() -> Component.literal("Track added to your playlist."), false);
                        else ctx.getSource().sendFailure(Component.literal("Playlist or track not found, or track already exists."));
                        return ok ? 1 : 0;
                    }))))
                .then(Commands.literal("remove").then(Commands.argument("name", StringArgumentType.string())
                    .then(Commands.argument("trackId", StringArgumentType.word()).executes(ctx -> {
                        ServerPlayer player = ctx.getSource().getPlayerOrException();
                        PlayerPlaylists store = playlistSupplier.get();
                        boolean ok = store != null && store.remove(player.getUUID(), StringArgumentType.getString(ctx, "name"), StringArgumentType.getString(ctx, "trackId"));
                        if (ok) ctx.getSource().sendSuccess(() -> Component.literal("Track removed from your playlist."), false);
                        else ctx.getSource().sendFailure(Component.literal("Playlist or track not found."));
                        return ok ? 1 : 0;
                    }))))
            ));
    }

    private static int castVote(CommandSourceStack source, Supplier<PlaybackQueue> queueSupplier, boolean yes)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        PlaybackQueue queue = queueSupplier.get();
        if (queue == null) return 0;
        ServerPlayer player = source.getPlayerOrException();
        var result = queue.castVote(player.getUUID(), yes, source.getServer(), System.currentTimeMillis());
        if (result == PlaybackQueue.VoteResult.PASSED) {
            var next = queue.skip();
            if (next.isPresent()) queue.startPlayback(source.getServer().overworld().getGameTime());
            NetworkPayloads.broadcastPlaybackState(source.getServer());
            source.getServer().getPlayerList().broadcastSystemMessage(
                Component.literal("[Fileplay] Vote passed. Next: " + next.map(PlaybackQueue.QueuedTrack::title).orElse("queue empty")), false);
            return 1;
        }
        if (result == PlaybackQueue.VoteResult.RECORDED) {
            source.getServer().getPlayerList().broadcastSystemMessage(
                Component.literal("[Fileplay] " + player.getGameProfile().getName() + " voted " + (yes ? "YES" : "NO") + "."), false);
            return 1;
        }
        source.sendFailure(Component.literal("Vote unavailable: " + result.name().toLowerCase().replace('_', ' ')));
        return 0;
    }
}
