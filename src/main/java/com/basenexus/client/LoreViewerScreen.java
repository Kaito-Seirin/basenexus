package com.basenexus.client;

import com.basenexus.item.LoreDataPadItem;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.List;

/**
 * Экран чтения архивных журналов «Инициатива Нексус» (RU/EN локализация).
 */
public class LoreViewerScreen extends Screen {
    private int entryIndex;

    public LoreViewerScreen(int entryIndex) {
        super(Component.literal("Архив Инициативы Нексус"));
        this.entryIndex = Math.max(0, Math.min(LoreDataPadItem.MAX_ENTRIES - 1, entryIndex));
    }

    @Override
    protected void init() {
        int boxW = Math.min(340, width - 32);
        int boxH = 186;
        int x = (width - boxW) / 2;
        int y = (height - boxH) / 2;

        addRenderableWidget(Button.builder(Component.literal("◀ Пред."), b -> {
            entryIndex = (entryIndex - 1 + LoreDataPadItem.MAX_ENTRIES) % LoreDataPadItem.MAX_ENTRIES;
        }).bounds(x + 12, y + boxH - 28, 72, 20).build());

        addRenderableWidget(Button.builder(Component.literal("Закрыть"), b -> onClose())
                .bounds(x + boxW / 2 - 42, y + boxH - 28, 84, 20).build());

        addRenderableWidget(Button.builder(Component.literal("След. ▶"), b -> {
            entryIndex = (entryIndex + 1) % LoreDataPadItem.MAX_ENTRIES;
        }).bounds(x + boxW - 84, y + boxH - 28, 72, 20).build());
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        g.fill(0, 0, width, height, 0x99040A12);
        int boxW = Math.min(340, width - 32);
        int boxH = 186;
        int x = (width - boxW) / 2;
        int y = (height - boxH) / 2;

        g.fill(x, y, x + boxW, y + boxH, 0xEE08131E);
        g.renderOutline(x, y, boxW, boxH, 0xFF00D8FF);
        g.fill(x + 1, y + 1, x + boxW - 1, y + 24, 0xFF0E2436);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        int boxW = Math.min(340, width - 32);
        int boxH = 186;
        int x = (width - boxW) / 2;
        int y = (height - boxH) / 2;

        Component titleComp = Component.translatable("basenexus.lore." + entryIndex + ".title");
        g.drawCenteredString(font, titleComp, x + boxW / 2, y + 8, 0x55FFFF);

        Component bodyComp = Component.translatable("basenexus.lore." + entryIndex + ".body");
        List<FormattedCharSequence> lines = font.split(bodyComp, boxW - 28);
        int ty = y + 34;
        for (FormattedCharSequence line : lines) {
            g.drawString(font, line, x + 14, ty, 0xD8EEF8, false);
            ty += 11;
        }

        String footer = "АРХИВ НЕКСУСА // ЗАПИСЬ " + (entryIndex + 1) + " / " + LoreDataPadItem.MAX_ENTRIES;
        g.drawCenteredString(font, footer, x + boxW / 2, y + boxH - 42, 0x6699AA);
    }
}
