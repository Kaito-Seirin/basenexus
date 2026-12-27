package com.basenexus.client;

import com.basenexus.client.ui.NexusUiKit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

/**
 * V17 opaque dark tactical loading screen shown during State.GENERATING.
 * - Explicitly overrides renderBackground (ZERO Gaussian blur).
 * - ZERO Co-op Lobby buttons (Solo skips Lobby completely: GENERATING -> WAKEUP!).
 * - Smooth 0% -> 100% generation gauge + phase status text.
 */
public class PrologueLoadingScreen extends Screen {
    private static final int PANEL_W = 316;
    private static final int PANEL_H = 126;

    private static float syncedProgress = 0.0F;
    private static boolean syncedCoopMode = false;

    private int left;
    private int top;

    public PrologueLoadingScreen() {
        super(Component.translatable("screen.basenexus.loading.title"));
    }

    public static void updateProgress(String state, float genProgress, boolean coopMode) {
        syncedProgress = Mth.clamp(genProgress, 0.0F, 1.0F);
        syncedCoopMode = coopMode;

        Minecraft mc = Minecraft.getInstance();
        if ("GENERATING".equals(state)) {
            if (!(mc.screen instanceof PrologueLoadingScreen)) {
                mc.setScreen(new PrologueLoadingScreen());
            }
        } else if (mc.screen instanceof PrologueLoadingScreen) {
            mc.setScreen(null);
        }
    }

    @Override
    protected void init() {
        left = (this.width - PANEL_W) / 2;
        top = (this.height - PANEL_H) / 2;
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // Solid opaque dark tactical backdrop (NO vanilla Gaussian blur!)
        g.fill(0, 0, this.width, this.height, 0xFF060A10);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(g, mouseX, mouseY, partialTick);

        NexusUiKit.drawPanel(g, left, top, PANEL_W, PANEL_H, NexusUiKit.CYAN);
        NexusUiKit.drawHeaderBar(g, this.font, left + 2, top + 2, PANEL_W - 4, 22,
                Component.translatable("screen.basenexus.loading.title"), NexusUiKit.CYAN);

        int pct = Math.round(syncedProgress * 100.0F);
        String phaseKey = pct < 25 ? "screen.basenexus.loading.phase.terrain"
                : (pct < 60 ? "screen.basenexus.loading.phase.rooms"
                : (pct < 92 ? "screen.basenexus.loading.phase.systems"
                : "screen.basenexus.loading.phase.finalizing"));

        g.drawString(this.font, Component.translatable(phaseKey),
                left + 16, top + 36, NexusUiKit.TEXT_PRIMARY, false);

        NexusUiKit.drawSegmentedGauge(g, this.font, left + 16, top + 54, PANEL_W - 32, 16,
                pct, 100, 24, pct >= 100 ? NexusUiKit.OK : NexusUiKit.CYAN,
                "", pct + "%");

        // Animated scanline cursor cue
        float t = (System.currentTimeMillis() % 1800L) / 1800.0F;
        int dotX = left + 16 + Math.round((PANEL_W - 40) * t);
        g.fill(left + 16, top + 80, left + PANEL_W - 16, top + 81, NexusUiKit.BORDER_SUBTLE);
        g.fill(dotX, top + 79, dotX + 8, top + 82, NexusUiKit.CYAN);

        Component footer = Component.translatable(syncedCoopMode
                ? "screen.basenexus.loading.footer_coop"
                : "screen.basenexus.loading.footer_solo");
        g.drawCenteredString(this.font, footer, left + PANEL_W / 2, top + 96, NexusUiKit.TEXT_DIM);

        super.render(g, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return false;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
