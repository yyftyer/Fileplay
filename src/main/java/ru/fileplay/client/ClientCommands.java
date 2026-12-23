package ru.fileplay.client;

import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import ru.fileplay.ClientAudioCache;
import ru.fileplay.Fileplay;

/** Temporary client-side diagnostics for exercising catalog and cache networking. */
@EventBusSubscriber(modid = Fileplay.MOD_ID, value = Dist.CLIENT)
public final class ClientCommands {
    private ClientCommands() {}

    @SubscribeEvent
    public static void register(RegisterClientCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("fileplayclient")
                .then(Commands.literal("open").executes(context -> {
                    Minecraft.getInstance().setScreen(new FileplayScreen());
                    return 1;
                }))
                .then(Commands.literal("catalog").executes(context -> {
                    ClientAudioCache.requestCatalog();
                    context.getSource().sendSuccess(() -> Component.literal("[Fileplay] Catalog requested."), false);
                    return 1;
                }))
                .then(Commands.literal("list").executes(context -> {
                    var tracks = ClientAudioCache.catalog();
                    context.getSource().sendSuccess(() -> Component.literal("[Fileplay] Cached catalog: " + tracks.size() + " tracks."), false);
                    for (var track : tracks) {
                        context.getSource().sendSuccess(() -> Component.literal(
                                track.title() + "  [" + track.hash().substring(0, 12) + "]  " + track.size() + " bytes"), false);
                    }
                    return tracks.size();
                }))
                .then(Commands.literal("fetch")
                        .then(Commands.argument("sha256", StringArgumentType.word()).executes(context -> {
                            String hash = StringArgumentType.getString(context, "sha256");
                            ClientAudioCache.request(hash);
                            context.getSource().sendSuccess(() -> Component.literal("[Fileplay] Requested track " + hash.substring(0, Math.min(12, hash.length())) + "."), false);
                            return 1;
                        }))));
    }
}
