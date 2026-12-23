package ru.fileplay;

import com.mojang.logging.LogUtils;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import org.slf4j.Logger;

@Mod(Fileplay.MOD_ID)
public final class Fileplay {
    public static final String MOD_ID = "fileplay";
    public static final Logger LOGGER = LogUtils.getLogger();
    private static MusicLibrary library;
    private static final PlaybackQueue QUEUE = new PlaybackQueue();
    public Fileplay(IEventBus modBus) {
        NeoForge.EVENT_BUS.addListener(this::onServerStarted);
        NeoForge.EVENT_BUS.addListener(this::onServerStopping);
        NeoForge.EVENT_BUS.addListener(this::onRegisterCommands);
        LOGGER.info("Fileplay loaded.");
    }
    private void onServerStarted(ServerStartedEvent event) {
        library = new MusicLibrary(event.getServer().getServerDirectory());
        library.start();
        LOGGER.info("Fileplay music library: {}", library.getDirectory());
    }
    private void onServerStopping(ServerStoppingEvent event) { if (library != null) { library.close(); library = null; } }
    private void onRegisterCommands(RegisterCommandsEvent event) { FileplayCommands.register(event.getDispatcher(), () -> library, QUEUE); }
    public static MusicLibrary getLibrary() { return library; }
    public static PlaybackQueue getQueue() { return QUEUE; }
}
