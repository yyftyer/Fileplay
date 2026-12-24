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

        addRenderableWidget(Button.builder(Component.literal("Обновить"), button -> ClientAudioCache.requestPlaylists())
                .bounds(center - 154, 34, 92, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Назад"), button -> onClose())
                .bounds(center + 62, 34, 92, 20).build());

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
        graphics.drawString(font, "Мои плейлисты", width / 2 - 154, 58, 0xA0A0A0);
        graphics.drawString(font, "Треки выбранного", width / 2 + 4, 58, 0xA0A0A0);

        List<NetworkPayloads.PlaylistInfo> values = ClientAudioCache.playlists();
        for (int i = 0; i < Math.min(VISIBLE_ROWS, values.size()); i++) {
            NetworkPayloads.PlaylistInfo playlist = values.get(i);
            String line = playlist.name() + " (" + playlist.trackIds().size() + ")";
            graphics.drawString(font, line, width / 2 - 154, ROW_TOP + i * ROW_HEIGHT,
                    playlist.name().equals(selectedName) ? 0xFFFF55 : 0xFFFFFF);
        }
        if (values.isEmpty()) graphics.drawString(font, "Плейлистов пока нет.", width / 2 - 154, ROW_TOP, 0xAAAAAA);

        NetworkPayloads.PlaylistInfo selected = selectedPlaylist();
        if (selected != null) {
            List<String> ids = selected.trackIds();
            for (int i = 0; i < Math.min(VISIBLE_ROWS, ids.size()); i++) {
                String hash = ids.get(i);
                String title = ClientAudioCache.catalog().stream().filter(track -> track.hash().equals(hash))
                        .map(NetworkPayloads.TrackInfo::title).findFirst().orElse(hash.substring(0, 10));
                graphics.drawString(font, title, width / 2 + 4, ROW_TOP + i * ROW_HEIGHT,
                        i == selectedTrackIndex ? 0xFFFF55 : 0xFFFFFF);
            }
            if (ids.isEmpty()) graphics.drawString(font, "Плейлист пуст.", width / 2 + 4, ROW_TOP, 0xAAAAAA);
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
            if (row < values.size()) {
                selectedName = values.get(row).name();
                selectedTrackIndex = -1;
                status = "Выбран плейлист: " + selectedName;
                return true;
            }
        } else if (mouseX >= width / 2 + 4 && mouseX <= width / 2 + 160) {
            NetworkPayloads.PlaylistInfo selected = selectedPlaylist();
            if (selected != null && row < selected.trackIds().size()) {
                selectedTrackIndex = row;
                status = "Выбран трек плейлиста.";
                return true;
            }
        }
        return false;
    }
}
