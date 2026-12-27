package com.basenexus.client;

import com.basenexus.client.ui.NexusUiKit;
import com.basenexus.item.LoreDataPadItem;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

import java.util.List;

/**
 * Nexus Archive Lore reader using NexusUiKit (ZERO background blur for crisp legibility).
 */
public class LoreViewerScreen extends Screen {
    private int entryIndex;

    public LoreViewerScreen(int entryIndex) {
        super(Component.translatable("gui.basenexus.lore.header"));
        this.entryIndex = Math.max(0, Math.min(LoreDataPadItem.MAX_ENTRIES - 1, entryIndex));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    protected void init() {
        int boxW = Math.min(352, width - 32);
        int boxH = 192;
        int x = (width - boxW) / 2;
        int y = (height - boxH) / 2;

        addRenderableWidget(NexusUiKit.button(x + 12, y + boxH - 28, 76, 19,
                Component.translatable("gui.basenexus.lore.prev"), b -> {
                    entryIndex = (entryIndex - 1 + LoreDataPadItem.MAX_ENTRIES) % LoreDataPadItem.MAX_ENTRIES;
                }, NexusUiKit.CYAN));

        addRenderableWidget(NexusUiKit.button(x + boxW / 2 - 42, y + boxH - 28, 84, 19,
                Component.translatable("gui.basenexus.lore.close"), b -> onClose(), NexusUiKit.TEXT_SECONDARY));

        addRenderableWidget(NexusUiKit.button(x + boxW - 88, y + boxH - 28, 76, 19,
                Component.translatable("gui.basenexus.lore.next"), b -> {
                    entryIndex = (entryIndex + 1) % LoreDataPadItem.MAX_ENTRIES;
                }, NexusUiKit.CYAN));
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // Crisp dark scrim with NO vanilla blur
        g.fill(0, 0, width, height, NexusUiKit.BG_BACKDROP);
        int boxW = Math.min(352, width - 32);
        int boxH = 192;
        int x = (width - boxW) / 2;
        int y = (height - boxH) / 2;

        NexusUiKit.drawPanel(g, x, y, boxW, boxH, NexusUiKit.CYAN);
        NexusUiKit.drawHeaderBar(g, x, y, boxW, 22, NexusUiKit.CYAN);
        NexusUiKit.drawSubPanel(g, x + 10, y + 29, boxW - 20, boxH - 76, NexusUiKit.BORDER_SUBTLE);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        int boxW = Math.min(352, width - 32);
        int boxH = 192;
        int x = (width - boxW) / 2;
        int y = (height - boxH) / 2;

        Component titleComp = Component.translatable("basenexus.lore." + entryIndex + ".title");
        g.drawCenteredString(font, titleComp, x + boxW / 2, y + 8, NexusUiKit.CYAN);

        Component bodyComp = Component.translatable("basenexus.lore." + entryIndex + ".body");
        List<FormattedCharSequence> lines = font.split(bodyComp, boxW - 32);
        int ty = y + 36;
        for (FormattedCharSequence line : lines) {
            if (ty > y + boxH - 52) break;
            g.drawString(font, line, x + 16, ty, NexusUiKit.TEXT_PRIMARY, false);
            ty += 11;
        }

        Component footer = Component.translatable("gui.basenexus.lore.counter", entryIndex + 1, LoreDataPadItem.MAX_ENTRIES);
        g.drawCenteredString(font, footer, x + boxW / 2, y + boxH - 42, NexusUiKit.TEXT_SECONDARY);
    }
}
