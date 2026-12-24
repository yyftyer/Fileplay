package ru.fileplay;

import com.mojang.logging.LogUtils;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.network.chat.Component;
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
        NeoForge.EVENT_BUS.addListener(this::onPlayerLogin);
        NeoForge.EVENT_BUS.addListener(this::onPlayerLogout);
        LOGGER.info("Fileplay loaded.");
    }

    private void onServerStarted(ServerStartedEvent event) {
        FileplayConfig.load();
        library = new MusicLibrary(event.getServer().getServerDirectory());
        library.start();
        queue = new PlaybackQueue(library.getDirectory().resolve("queue.json"));
        queue.current().ifPresent(ignored -> queue.startPlayback(event.getServer().overworld().getGameTime()));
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

    private void onPlayerLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && player.getServer() != null)
            NetworkPayloads.sendPlaybackState(player, player.getServer());
    }

    private void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        NetworkPayloads.playerLoggedOut(event.getEntity().getUUID());
    }

    private void onServerTick(ServerTickEvent.Post event) {
        if (queue != null && library != null && queue.current().isPresent() && !queue.paused()) {
            long gameTime = event.getServer().overworld().getGameTime();
            var current = queue.current().orElseThrow();
            var track = library.find(current.trackId());
            if (track.isPresent() && track.get().durationMillis() > 0L &&
                    queue.positionTicks(gameTime) * 50L >= track.get().durationMillis()) {
                var next = queue.skip();
                if (next.isPresent()) queue.startPlayback(gameTime);
                NetworkPayloads.broadcastPlaybackState(event.getServer());
                broadcast(event.getServer(), Component.literal("[Fileplay] Track finished. Next: " +
                        next.map(PlaybackQueue.QueuedTrack::title).orElse("queue empty")));
            }
        }
        if (queue != null && queue.expireVote(System.currentTimeMillis())) {
            broadcast(event.getServer(), Component.literal("[Fileplay] Vote skip expired."));
        }
    }

    public static void broadcast(MinecraftServer server, Component message) {
        if (FileplayConfig.chatNotifications()) server.getPlayerList().broadcastSystemMessage(message, false);
    }

    public static MusicLibrary getLibrary() { return library; }
    public static PlaybackQueue getQueue() { return queue; }
    public static PlayerPlaylists getPlaylists() { return playlists; }
}
