package ru.fileplay.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import ru.fileplay.ClientAudioCache;
import ru.fileplay.NetworkPayloads;

import java.nio.file.Path;
import java.util.List;

/** First usable catalog browser; playback controls will be added with the audio engine. */
public final class FileplayScreen extends Screen {
    private static final int ROW_TOP = 72;
    private static final int ROW_HEIGHT = 19;
    private static final int VISIBLE_ROWS = 8;
    private int selectedIndex = -1;
    private String status = "Каталог ещё не загружен.";

    public FileplayScreen() {
        super(Component.literal("Fileplay"));
    }

    @Override
    protected void init() {
        int center = width / 2;
        int buttonY = height - 34;
        addRenderableWidget(Button.builder(Component.literal("Обновить"), button -> {
            ClientAudioCache.requestCatalog();
            status = "Запрашиваю каталог...";
        }).bounds(center - 154, buttonY, 92, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Скачать"), button -> downloadSelected())
                .bounds(center - 48, buttonY, 92, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Закрыть"), button -> onClose())
                .bounds(center + 58, buttonY, 92, 20).build());

        int playbackY = height - 60;
        addRenderableWidget(Button.builder(Component.literal("Preview"), button -> playSelected())
                .bounds(center - 132, playbackY, 82, 20).build());
        addRenderableWidget(Button.builder(Component.literal("⏯ Пауза"), button -> {
            ClientAudioPlayer.togglePause();
            status = ClientAudioPlayer.status();
        }).bounds(center - 41, playbackY, 82, 20).build());
        addRenderableWidget(Button.builder(Component.literal("■ Stop"), button -> {
            ClientAudioPlayer.stop();
            status = ClientAudioPlayer.status();
        }).bounds(center + 50, playbackY, 82, 20).build());

        int volumeY = height - 84;
        addRenderableWidget(Button.builder(Component.literal("Vol −"), button -> {
            float value = ClientAudioPlayer.adjustCurrentRequesterVolume(-0.1f);
            status = "Громкость автора: " + Math.round(value * 100) + "%";
        }).bounds(center - 132, volumeY, 82, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Vol +"), button -> {
            float value = ClientAudioPlayer.adjustCurrentRequesterVolume(0.1f);
            status = "Громкость автора: " + Math.round(value * 100) + "%";
        }).bounds(center - 41, volumeY, 82, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Mute"), button -> {
            boolean muted = ClientAudioPlayer.toggleCurrentRequesterMute();
            status = muted ? "Автор заглушён локально." : "Звук автора включён.";
        }).bounds(center + 50, volumeY, 82, 20).build());
        if (ClientAudioCache.catalog().isEmpty()) {
            ClientAudioCache.requestCatalog();
            status = "Запрашиваю каталог...";
        }
    }

    private void playSelected() {
        List<NetworkPayloads.TrackInfo> tracks = ClientAudioCache.catalog();
        if (selectedIndex < 0 || selectedIndex >= tracks.size()) {
            status = "Сначала выбери трек в списке.";
            return;
        }
        NetworkPayloads.TrackInfo track = tracks.get(selectedIndex);
        Path cached = ClientAudioCache.cachedFile(track.hash());
        if (cached == null) {
            ClientAudioCache.request(track.hash());
            status = "Трек не скачан. Запросил файл: " + track.title();
            return;
        }
        ClientAudioPlayer.play(cached);
        status = "Запущен локальный трек: " + track.title();
    }

    private void downloadSelected() {
        List<NetworkPayloads.TrackInfo> tracks = ClientAudioCache.catalog();
        if (selectedIndex < 0 || selectedIndex >= tracks.size()) {
            status = "Сначала выбери трек в списке.";
            return;
        }
        NetworkPayloads.TrackInfo track = tracks.get(selectedIndex);
        Path cached = ClientAudioCache.cachedFile(track.hash());
        if (cached != null) {
            status = "Уже в кэше: " + track.title();
            return;
        }
        ClientAudioCache.request(track.hash());
        status = "Запрошено скачивание: " + track.title();
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(font, title, width / 2, 20, 0xFFFFFF);
        List<NetworkPayloads.TrackInfo> tracks = ClientAudioCache.catalog();
        graphics.drawCenteredString(font, "Сейчас играет: " + ClientAudioCache.nowPlayingLabel(), width / 2, 39, 0xD0D0D0);
        graphics.drawString(font, "Треков: " + tracks.size(), width / 2 - 154, 55, 0xA0A0A0);
        int visible = Math.min(VISIBLE_ROWS, tracks.size());
        for (int i = 0; i < visible; i++) {
            NetworkPayloads.TrackInfo track = tracks.get(i);
            int y = ROW_TOP + i * ROW_HEIGHT;
            int color = i == selectedIndex ? 0xFFFF55 : 0xFFFFFF;
            String line = track.title() + "  [" + track.hash().substring(0, 10) + "]  " + formatSize(track.size());
            graphics.drawString(font, line, width / 2 - 154, y, color);
        }
        if (tracks.isEmpty()) {
            graphics.drawCenteredString(font, "Сервер пока не прислал список музыки.", width / 2, ROW_TOP + 8, 0xAAAAAA);
        } else if (tracks.size() > VISIBLE_ROWS) {
            graphics.drawString(font, "Показаны первые " + VISIBLE_ROWS + " треков.", width / 2 - 154,
                    ROW_TOP + VISIBLE_ROWS * ROW_HEIGHT, 0xA0A0A0);
        }
        graphics.drawCenteredString(font, status + " | " + ClientAudioPlayer.status(), width / 2, height - 108, 0xB0B0B0);
        graphics.drawCenteredString(font, "Громкость автора: " + Math.round(ClientAudioPlayer.currentRequesterVolume() * 100) + "% " +
                        (ClientAudioPlayer.isCurrentRequesterMuted() ? "(mute)" : "") + " • " + ClientAudioPlayer.positionMillis() / 1000 + " сек.",
                width / 2, height - 96, 0x909090);
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) return true;
        if (button == 0 && mouseX >= width / 2 - 160 && mouseX <= width / 2 + 160 &&
                mouseY >= ROW_TOP && mouseY < ROW_TOP + VISIBLE_ROWS * ROW_HEIGHT) {
            int index = (int) ((mouseY - ROW_TOP) / ROW_HEIGHT);
            if (index < ClientAudioCache.catalog().size()) {
                selectedIndex = index;
                status = "Выбран: " + ClientAudioCache.catalog().get(index).title();
                return true;
            }
        }
        return false;
    }

    private static String formatSize(long bytes) {
        if (bytes >= 1024L * 1024L) return String.format(java.util.Locale.ROOT, "%.1f MiB", bytes / 1048576.0);
        if (bytes >= 1024L) return String.format(java.util.Locale.ROOT, "%.1f KiB", bytes / 1024.0);
        return bytes + " B";
    }
}
