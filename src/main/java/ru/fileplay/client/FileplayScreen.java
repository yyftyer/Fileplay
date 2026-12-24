package ru.fileplay.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import ru.fileplay.ClientAudioCache;
import ru.fileplay.NetworkPayloads;

import java.nio.file.Path;
import java.util.List;

/** Client catalog browser with download, preview, and local requester controls. */
public final class FileplayScreen extends Screen {
    private static final int ROW_TOP = 72;
    private static final int ROW_HEIGHT = 19;
    private static final int VISIBLE_ROWS = 8;
    private int selectedIndex = -1;
    private int pageIndex = 0;
    private String status = "Каталог ещё не загружен.";

    public FileplayScreen() {
        super(Component.literal("Fileplay"));
    }

    @Override
    protected void init() {
        int center = width / 2;
        int buttonY = height - 34;
        addRenderableWidget(Button.builder(Component.literal("‹"), button -> pageIndex = Math.max(0, pageIndex - 1))
                .bounds(center - 154, 34, 26, 18).build());
        addRenderableWidget(Button.builder(Component.literal("›"), button -> {
            int pages = Math.max(1, (ClientAudioCache.catalog().size() + VISIBLE_ROWS - 1) / VISIBLE_ROWS);
            pageIndex = Math.min(pages - 1, pageIndex + 1);
        }).bounds(center + 128, 34, 26, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Обнов."), button -> {
            ClientAudioCache.requestCatalog();
            status = "Запрашиваю каталог...";
        }).bounds(center - 154, buttonY, 56, 20).build());
        addRenderableWidget(Button.builder(Component.literal("В очередь"), button -> enqueueSelected())
                .bounds(center - 92, buttonY, 56, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Очередь"), button -> {
            ClientAudioCache.requestQueue();
            Minecraft.getInstance().setScreen(new QueueScreen(this));
        }).bounds(center - 30, buttonY, 56, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Плейл."), button -> {
            ClientAudioCache.requestPlaylists();
            Minecraft.getInstance().setScreen(new PlaylistScreen(this));
        }).bounds(center + 32, buttonY, 56, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Закрыть"), button -> onClose())
                .bounds(center + 94, buttonY, 56, 20).build());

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
        boolean canSeek = Minecraft.getInstance().player != null && Minecraft.getInstance().player.hasPermissions(2);
        Button seekBack = addRenderableWidget(Button.builder(Component.literal("−10s"), button -> {
            ClientAudioCache.seekBySeconds(-10);
            status = "Запросил перемотку назад.";
        }).bounds(center - 154, volumeY, 56, 20).build());
        seekBack.active = canSeek;
        addRenderableWidget(Button.builder(Component.literal("Vol−"), button -> {
            float value = ClientAudioPlayer.adjustCurrentRequesterVolume(-0.1f);
            status = "Громкость автора: " + Math.round(value * 100) + "%";
        }).bounds(center - 92, volumeY, 56, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Vol+"), button -> {
            float value = ClientAudioPlayer.adjustCurrentRequesterVolume(0.1f);
            status = "Громкость автора: " + Math.round(value * 100) + "%";
        }).bounds(center - 30, volumeY, 56, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Mute"), button -> {
            boolean muted = ClientAudioPlayer.toggleCurrentRequesterMute();
            status = muted ? "Автор заглушён локально." : "Звук автора включён.";
        }).bounds(center + 32, volumeY, 56, 20).build());
        Button seekForward = addRenderableWidget(Button.builder(Component.literal("+10s"), button -> {
            ClientAudioCache.seekBySeconds(10);
            status = "Запросил перемотку вперёд.";
        }).bounds(center + 94, volumeY, 56, 20).build());
        seekForward.active = canSeek;
        if (ClientAudioCache.catalog().isEmpty()) {
            ClientAudioCache.requestCatalog();
            status = "Запрашиваю каталог...";
        }
    }

    private void enqueueSelected() {
        List<NetworkPayloads.TrackInfo> tracks = ClientAudioCache.catalog();
        if (selectedIndex < 0 || selectedIndex >= tracks.size()) {
            status = "Сначала выбери трек в списке.";
            return;
        }
        NetworkPayloads.TrackInfo track = tracks.get(selectedIndex);
        ClientAudioCache.enqueue(track.hash());
        status = "Отправлен запрос на добавление: " + track.title();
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
        int pages = Math.max(1, (tracks.size() + VISIBLE_ROWS - 1) / VISIBLE_ROWS);
        pageIndex = Math.max(0, Math.min(pageIndex, pages - 1));
        graphics.drawCenteredString(font, "Сейчас играет: " + ClientAudioCache.nowPlayingLabel(), width / 2, 39, 0xD0D0D0);
        graphics.drawString(font, "Треков: " + tracks.size(), width / 2 - 154, 55, 0xA0A0A0);
        graphics.drawString(font, "Страница " + (pageIndex + 1) + "/" + pages, width / 2 + 55, 55, 0xA0A0A0);
        int start = pageIndex * VISIBLE_ROWS;
        int visible = Math.min(VISIBLE_ROWS, Math.max(0, tracks.size() - start));
        for (int row = 0; row < visible; row++) {
            int index = start + row;
            NetworkPayloads.TrackInfo track = tracks.get(index);
            int y = ROW_TOP + row * ROW_HEIGHT;
            int color = index == selectedIndex ? 0xFFFF55 : 0xFFFFFF;
            String line = track.title() + "  [" + track.hash().substring(0, 10) + "]  " + formatSize(track.size()) +
                    (track.durationMillis() > 0L ? "  " + formatTime(track.durationMillis()) : "");
            graphics.drawString(font, line, width / 2 - 154, y, color);
        }
        if (tracks.isEmpty()) {
            graphics.drawCenteredString(font, "Сервер пока не прислал список музыки.", width / 2, ROW_TOP + 8, 0xAAAAAA);
        } else if (tracks.size() > VISIBLE_ROWS) {
            graphics.drawString(font, "Показаны треки " + (start + 1) + "–" + (start + visible) + ".", width / 2 - 154,
                    ROW_TOP + VISIBLE_ROWS * ROW_HEIGHT, 0xA0A0A0);
        }
        long duration = ClientAudioCache.currentDurationMillis();
        long position = ClientAudioPlayer.positionMillis();
        graphics.drawCenteredString(font, formatTime(position) + " / " + formatTime(duration), width / 2, height - 128, 0x909090);
        int barX = width / 2 - 154, barY = height - 116, barWidth = 308;
        graphics.fill(barX, barY, barX + barWidth, barY + 4, 0xFF404040);
        if (duration > 0L) {
            int filled = (int) Math.round(barWidth * Math.min(1.0, position / (double) duration));
            graphics.fill(barX, barY, barX + filled, barY + 4, 0xFF55AA55);
        }
        graphics.drawCenteredString(font, status + " | " + ClientAudioPlayer.status() +
                        " | requester volume " + Math.round(ClientAudioPlayer.currentRequesterVolume() * 100) + "% " +
                        (ClientAudioPlayer.isCurrentRequesterMuted() ? "(mute)" : ""),
                width / 2, height - 96, 0xB0B0B0);
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) return true;
        if (button == 0 && mouseX >= width / 2 - 160 && mouseX <= width / 2 + 160 &&
                mouseY >= ROW_TOP && mouseY < ROW_TOP + VISIBLE_ROWS * ROW_HEIGHT) {
            int index = pageIndex * VISIBLE_ROWS + (int) ((mouseY - ROW_TOP) / ROW_HEIGHT);
            if (index < ClientAudioCache.catalog().size()) {
                selectedIndex = index;
                ClientAudioCache.setSelectedTrackHash(ClientAudioCache.catalog().get(index).hash());
                status = "Выбран: " + ClientAudioCache.catalog().get(index).title();
                return true;
            }
        }
        return false;
    }

    private static String formatTime(long millis) {
        long seconds = Math.max(0L, millis) / 1000L;
        return String.format(java.util.Locale.ROOT, "%02d:%02d", seconds / 60L, seconds % 60L);
    }

    private static String formatSize(long bytes) {
        if (bytes >= 1024L * 1024L) return String.format(java.util.Locale.ROOT, "%.1f MiB", bytes / 1048576.0);
        if (bytes >= 1024L) return String.format(java.util.Locale.ROOT, "%.1f KiB", bytes / 1024.0);
        return bytes + " B";
    }
}
