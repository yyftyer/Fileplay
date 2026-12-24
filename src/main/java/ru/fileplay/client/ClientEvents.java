package ru.fileplay.client;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import ru.fileplay.ClientAudioCache;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import ru.fileplay.Fileplay;

@EventBusSubscriber(modid = Fileplay.MOD_ID, value = Dist.CLIENT)
public final class ClientEvents {
    private ClientEvents() { }

    @SubscribeEvent
    public static void onClientLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        ClientAudioPlayer.stop();
        ClientAudioCache.reset();
    }
}
