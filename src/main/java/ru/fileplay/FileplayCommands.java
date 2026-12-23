package ru.fileplay;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.StringArgumentType;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import java.util.function.Supplier;

public final class FileplayCommands {
    private FileplayCommands() { }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher,
                                Supplier<MusicLibrary> library,
                                Supplier<PlaybackQueue> queueSupplier) {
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
                var item = queue.enqueue(track.get(), player.getUUID(), player.getGameProfile().getName());
                String state = queue.current().filter(item::equals).isPresent() ? "Selected as current" : "Added to queue";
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
                ctx.getSource().getServer().getPlayerList().broadcastSystemMessage(
                    Component.literal("[Fileplay] Skipped. Next: " + next.map(PlaybackQueue.QueuedTrack::title).orElse("queue empty")), false);
                return 1;
            }))
            .then(Commands.literal("voteskip").executes(ctx -> {
                PlaybackQueue queue = queueSupplier.get();
                if (queue == null) return 0;
                ServerPlayer player = ctx.getSource().getPlayerOrException();
                var result = queue.startVote(player.getUUID(), System.currentTimeMillis());
                if (result != PlaybackQueue.VoteResult.STARTED) {
                    ctx.getSource().sendFailure(Component.literal("Cannot start vote: " + result.name()));
                    return 0;
                }
                ctx.getSource().getServer().getPlayerList().broadcastSystemMessage(
                    Component.literal("[Fileplay] Vote skip started by " + player.getGameProfile().getName() + ". Use /fileplay vote yes|no (30 seconds)."), false);
                return 1;
            }))
            .then(Commands.literal("vote")
                .then(Commands.literal("yes").executes(ctx -> castVote(ctx.getSource(), queueSupplier, true)))
                .then(Commands.literal("no").executes(ctx -> castVote(ctx.getSource(), queueSupplier, false))))
        );
    }

    private static int castVote(CommandSourceStack source, Supplier<PlaybackQueue> queueSupplier, boolean yes)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        PlaybackQueue queue = queueSupplier.get();
        if (queue == null) return 0;
        ServerPlayer player = source.getPlayerOrException();
        var result = queue.castVote(player.getUUID(), yes, source.getServer(), System.currentTimeMillis());
        if (result == PlaybackQueue.VoteResult.PASSED) {
            var next = queue.skip();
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
