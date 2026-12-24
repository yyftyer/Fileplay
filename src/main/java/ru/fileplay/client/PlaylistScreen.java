package ru.fileplay.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import ru.fileplay.ClientAudioCache;
import ru.fileplay.NetworkPayloads;

import java.util.List;

public final class PlaylistScreen extends Screen {
    private static final int ROW_TOP = 76;
    private static final int ROW_HEIGHT = 19;
    private static final int VISIBLE_ROWS = 8;
    private final Screen parent;
    private EditBox nameInput;
    private String selectedName = "";
    private int selectedTrackIndex = -1;
    private int playlistPage;
    private int trackPage;
    private String status = "Выбери плейлист или создай новый.";

    public PlaylistScreen(Screen parent) {
        super(Component.literal("Fileplay Playlists"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int center = width / 2;
        nameInput = new EditBox(font, center - 154, height - 60, 308, 20, Component.literal("Playlist name"));
        nameInput.setMaxLength(32);
        nameInput.setHint(Component.literal("Название нового плейлиста"));
        addRenderableWidget(nameInput);

        addRenderableWidget(Button.builder(Component.literal("‹"), button -> playlistPage = Math.max(0, playlistPage - 1))
                .bounds(center - 154, 34, 26, 18).build());
        addRenderableWidget(Button.builder(Component.literal("›"), button -> {
            int pages = Math.max(1, (ClientAudioCache.playlists().size() + VISIBLE_ROWS - 1) / VISIBLE_ROWS);
            playlistPage = Math.min(pages - 1, playlistPage + 1);
        }).bounds(center - 124, 34, 26, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Обновить"), button -> ClientAudioCache.requestPlaylists())
                .bounds(center - 92, 34, 80, 18).build());
        addRenderableWidget(Button.builder(Component.literal("‹"), button -> trackPage = Math.max(0, trackPage - 1))
                .bounds(center + 98, 34, 26, 18).build());
        addRenderableWidget(Button.builder(Component.literal("›"), button -> {
            NetworkPayloads.PlaylistInfo selected = selectedPlaylist();
            int pages = Math.max(1, (selected == null ? 0 : selected.trackIds().size() + VISIBLE_ROWS - 1) / VISIBLE_ROWS);
            trackPage = Math.min(pages - 1, trackPage + 1);
        }).bounds(center + 128, 34, 26, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Назад"), button -> onClose())
                .bounds(center + 4, 34, 80, 18).build());

        addRenderableWidget(Button.builder(Component.literal("Создать"), button -> createPlaylist())
                .bounds(center - 154, height - 34, 56, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Удалить"), button -> action(NetworkPayloads.PlaylistActionType.DELETE, ""))
                .bounds(center - 92, height - 34, 56, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Играть"), button -> action(NetworkPayloads.PlaylistActionType.PLAY, ""))
                .bounds(center - 30, height - 34, 56, 20).build());
        addRenderableWidget(Button.builder(Component.literal("+Трек"), button -> addTrack())
                .bounds(center + 32, height - 34, 56, 20).build());
        addRenderableWidget(Button.builder(Component.literal("−Трек"), button -> removeTrack())
                .bounds(center + 94, height - 34, 56, 20).build());
        ClientAudioCache.requestPlaylists();
    }

    private void createPlaylist() {
        String name = nameInput.getValue().trim();
        if (name.isBlank()) {
            status = "Введи название плейлиста.";
            return;
        }
        action(NetworkPayloads.PlaylistActionType.CREATE, "");
        nameInput.setValue("");
    }

    private void action(NetworkPayloads.PlaylistActionType type, String hash) {
        if (selectedName.isBlank() && type != NetworkPayloads.PlaylistActionType.CREATE) {
            status = "Сначала выбери плейлист.";
            return;
        }
        String name = type == NetworkPayloads.PlaylistActionType.CREATE ? nameInput.getValue().trim() : selectedName;
        if (name.isBlank()) return;
        ClientAudioCache.playlistAction(type, name, hash);
        status = "Запрос отправлен: " + type.name().toLowerCase(java.util.Locale.ROOT);
    }

    private void addTrack() {
        String hash = ClientAudioCache.selectedTrackHash();
        if (hash.isBlank()) {
            status = "Сначала выбери трек в каталоге.";
            return;
        }
        action(NetworkPayloads.PlaylistActionType.ADD, hash);
    }

    private void removeTrack() {
        NetworkPayloads.PlaylistInfo playlist = selectedPlaylist();
        if (playlist == null || selectedTrackIndex < 0 || selectedTrackIndex >= playlist.trackIds().size()) {
            status = "Выбери трек справа.";
            return;
        }
        action(NetworkPayloads.PlaylistActionType.REMOVE, playlist.trackIds().get(selectedTrackIndex));
    }

    private NetworkPayloads.PlaylistInfo selectedPlaylist() {
        return ClientAudioCache.playlists().stream().filter(item -> item.name().equals(selectedName)).findFirst().orElse(null);
    }

    @Override
    public void onClose() {
        if (minecraft != null) minecraft.setScreen(parent);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(font, title, width / 2, 20, 0xFFFFFF);
        List<NetworkPayloads.PlaylistInfo> values = ClientAudioCache.playlists();
        int playlistPages = Math.max(1, (values.size() + VISIBLE_ROWS - 1) / VISIBLE_ROWS);
        playlistPage = Math.max(0, Math.min(playlistPage, playlistPages - 1));
        graphics.drawString(font, "Мои плейлисты " + (playlistPage + 1) + "/" + playlistPages, width / 2 - 154, 58, 0xA0A0A0);
        int playlistStart = playlistPage * VISIBLE_ROWS;
        for (int i = 0; i < Math.min(VISIBLE_ROWS, Math.max(0, values.size() - playlistStart)); i++) {
            NetworkPayloads.PlaylistInfo item = values.get(playlistStart + i);
            String line = item.name() + " (" + item.trackIds().size() + ")";
            graphics.drawString(font, line, width / 2 - 154, ROW_TOP + i * ROW_HEIGHT,
                    item.name().equals(selectedName) ? 0xFFFF55 : 0xFFFFFF);
        }
        if (values.isEmpty()) graphics.drawString(font, "Плейлистов пока нет.", width / 2 - 154, ROW_TOP, 0xAAAAAA);

        NetworkPayloads.PlaylistInfo selected = selectedPlaylist();
        if (selected != null) {
            List<String> ids = selected.trackIds();
            int trackPages = Math.max(1, (ids.size() + VISIBLE_ROWS - 1) / VISIBLE_ROWS);
            trackPage = Math.max(0, Math.min(trackPage, trackPages - 1));
            graphics.drawString(font, "Треки " + (trackPage + 1) + "/" + trackPages, width / 2 + 4, 58, 0xA0A0A0);
            int trackStart = trackPage * VISIBLE_ROWS;
            for (int i = 0; i < Math.min(VISIBLE_ROWS, Math.max(0, ids.size() - trackStart)); i++) {
                int index = trackStart + i;
                String hash = ids.get(index);
                String title = ClientAudioCache.catalog().stream().filter(track -> track.hash().equals(hash))
                        .map(NetworkPayloads.TrackInfo::title).findFirst().orElse(hash.substring(0, 10));
                graphics.drawString(font, title, width / 2 + 4, ROW_TOP + i * ROW_HEIGHT,
                        index == selectedTrackIndex ? 0xFFFF55 : 0xFFFFFF);
            }
            if (ids.isEmpty()) graphics.drawString(font, "Плейлист пуст.", width / 2 + 4, ROW_TOP, 0xAAAAAA);
        } else {
            graphics.drawString(font, "Треки", width / 2 + 4, 58, 0xA0A0A0);
        }
        graphics.drawCenteredString(font, status, width / 2, height - 84, 0xB0B0B0);
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) return true;
        if (button != 0 || mouseY < ROW_TOP || mouseY >= ROW_TOP + VISIBLE_ROWS * ROW_HEIGHT) return false;
        int row = (int) ((mouseY - ROW_TOP) / ROW_HEIGHT);
        if (mouseX >= width / 2 - 160 && mouseX < width / 2 - 4) {
            List<NetworkPayloads.PlaylistInfo> values = ClientAudioCache.playlists();
            int index = playlistPage * VISIBLE_ROWS + row;
            if (index < values.size()) {
                selectedName = values.get(index).name();
                selectedTrackIndex = -1;
                trackPage = 0;
                status = "Выбран плейлист: " + selectedName;
                return true;
            }
        } else if (mouseX >= width / 2 + 4 && mouseX <= width / 2 + 160) {
            NetworkPayloads.PlaylistInfo selected = selectedPlaylist();
            int index = trackPage * VISIBLE_ROWS + row;
            if (selected != null && index < selected.trackIds().size()) {
                selectedTrackIndex = index;
                status = "Выбран трек плейлиста.";
                return true;
            }
        }
        return false;
    }
}
