package ru.fileplay;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import java.util.function.Supplier;

public final class FileplayCommands {
    private FileplayCommands() { }
    public static void register(CommandDispatcher<CommandSourceStack> dispatcher, Supplier<MusicLibrary> library) {
        dispatcher.register(Commands.literal("fileplay")
            .then(Commands.literal("list").executes(ctx -> {
                MusicLibrary lib = library.get();
                if (lib == null) { ctx.getSource().sendFailure(Component.literal("Fileplay library is not ready.")); return 0; }
                var tracks = lib.getTracks();
                ctx.getSource().sendSuccess(() -> Component.literal("Fileplay: " + tracks.size() + " audio file(s) in fileplaymusik."), false);
                tracks.stream().limit(20).forEach(track -> ctx.getSource().sendSuccess(() -> Component.literal(" • " + track.title() + " (" + track.fileName() + ")"), false));
                return tracks.size();
            }))
            .then(Commands.literal("skip").requires(source -> source.hasPermission(2)).executes(ctx -> {
                ctx.getSource().sendFailure(Component.literal("Playback queue is not initialized in this build.")); return 0;
            }))
            .then(Commands.literal("voteskip").executes(ctx -> {
                ctx.getSource().sendFailure(Component.literal("Voting is not initialized in this build.")); return 0;
            })));
    }
}
