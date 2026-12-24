package ru.fileplay.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import ru.fileplay.ClientAudioCache;
import ru.fileplay.NetworkPayloads;

import java.util.List;

public final class QueueScreen extends Screen {
    private static final int ROW_TOP = 72;
    private static final int ROW_HEIGHT = 19;
    private static final int VISIBLE_ROWS = 8;
    private final Screen parent;
    private int pageIndex;

    public QueueScreen(Screen parent) {
        super(Component.literal("Fileplay Queue"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int center = width / 2;
        addRenderableWidget(Button.builder(Component.literal("‹"), button -> pageIndex = Math.max(0, pageIndex - 1))
                .bounds(center - 154, 34, 26, 18).build());
        addRenderableWidget(Button.builder(Component.literal("›"), button -> {
            int pages = Math.max(1, (ClientAudioCache.queueEntries().size() + VISIBLE_ROWS - 1) / VISIBLE_ROWS);
            pageIndex = Math.min(pages - 1, pageIndex + 1);
        }).bounds(center + 128, 34, 26, 18).build());
        addRenderableWidget(Button.builder(Component.literal("Обновить"), button -> ClientAudioCache.requestQueue())
                .bounds(center - 154, height - 34, 92, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Назад"), button -> onClose())
                .bounds(center + 62, height - 34, 92, 20).build());
        ClientAudioCache.requestQueue();
    }

    @Override
    public void onClose() {
        if (minecraft != null) minecraft.setScreen(parent);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(font, title, width / 2, 20, 0xFFFFFF);
        graphics.drawCenteredString(font, "Сейчас играет: " + ClientAudioCache.nowPlayingLabel(), width / 2, 39, 0xD0D0D0);
        List<NetworkPayloads.QueueEntry> entries = ClientAudioCache.queueEntries();
        int pages = Math.max(1, (entries.size() + VISIBLE_ROWS - 1) / VISIBLE_ROWS);
        pageIndex = Math.max(0, Math.min(pageIndex, pages - 1));
        graphics.drawString(font, "Элементов: " + entries.size(), width / 2 - 154, 55, 0xA0A0A0);
        graphics.drawString(font, "Страница " + (pageIndex + 1) + "/" + pages, width / 2 + 55, 55, 0xA0A0A0);
        int start = pageIndex * VISIBLE_ROWS;
        int visible = Math.min(VISIBLE_ROWS, Math.max(0, entries.size() - start));
        for (int row = 0; row < visible; row++) {
            int index = start + row;
            NetworkPayloads.QueueEntry entry = entries.get(index);
            String prefix = entry.current() ? "▶ Сейчас: " : (index + 1) + ". ";
            String line = prefix + entry.title() + " — " + entry.requesterName();
            graphics.drawString(font, line, width / 2 - 154, ROW_TOP + row * ROW_HEIGHT,
                    entry.current() ? 0x55FF55 : 0xFFFFFF);
        }
        if (entries.isEmpty()) graphics.drawCenteredString(font, "Очередь пуста.", width / 2, ROW_TOP + 8, 0xAAAAAA);
        super.render(graphics, mouseX, mouseY, partialTick);
    }
}
