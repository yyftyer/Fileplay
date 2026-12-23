package ru.fileplay;

import com.mojang.logging.LogUtils;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

@Mod(Fileplay.MOD_ID)
public final class Fileplay {
    public static final String MOD_ID = "fileplay";
    public static final Logger LOGGER = LogUtils.getLogger();
    private static MusicLibrary library;
    private static PlaybackQueue queue;
    private static PlayerPlaylists playlists;

    public Fileplay(IEventBus modBus) {
        modBus.addListener(NetworkPayloads::register);
        NeoForge.EVENT_BUS.addListener(this::onServerStarted);
        NeoForge.EVENT_BUS.addListener(this::onServerStopping);
        NeoForge.EVENT_BUS.addListener(this::onRegisterCommands);
        NeoForge.EVENT_BUS.addListener(this::onServerTick);
        LOGGER.info("Fileplay loaded.");
    }

    private void onServerStarted(ServerStartedEvent event) {
        library = new MusicLibrary(event.getServer().getServerDirectory());
        library.start();
        queue = new PlaybackQueue(library.getDirectory().resolve("queue.json"));
        playlists = new PlayerPlaylists(library.getDirectory().resolve("playlists.json"));
        LOGGER.info("Fileplay music library: {}", library.getDirectory());
    }

    private void onServerStopping(ServerStoppingEvent event) {
        if (library != null) { library.close(); library = null; }
        queue = null;
        playlists = null;
    }

    private void onRegisterCommands(RegisterCommandsEvent event) {
        FileplayCommands.register(event.getDispatcher(), () -> library, () -> queue, () -> playlists);
    }

    private void onServerTick(ServerTickEvent.Post event) {
        if (queue != null && queue.expireVote(System.currentTimeMillis())) {
            event.getServer().getPlayerList().broadcastSystemMessage(
                    net.minecraft.network.chat.Component.literal("[Fileplay] Vote skip expired."), false);
        }
    }

    public static MusicLibrary getLibrary() { return library; }
    public static PlaybackQueue getQueue() { return queue; }
    public static PlayerPlaylists getPlaylists() { return playlists; }
}
