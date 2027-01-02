package com.basenexus.client;

import com.basenexus.client.ui.HoloVoidBackdrop;
import com.basenexus.client.ui.NexusUiKit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

/**
 * V22 Aegis-Nexus Terminal Loading Screen shown during State.GENERATING (Solo & Co-op).
 *
 * <p>Fixes MC 1.21.1 {@code super.render()} double-{@code renderBackground()} z-order wipe
 * that hid the panel, header, progress bar, and phase text behind {@code 0xFF060A10} in 13.28.03.png.
 * Recomputes centered layout every frame so GUI scales 2/3/4 and any window resolution align cleanly.
 */
public class PrologueLoadingScreen extends Screen {
    private static final int MIN_PANEL_W = 280;
    private static final int MAX_PANEL_W = 368;
    private static final int PANEL_H = 160;

    private static float syncedProgress = 0.0F;
    private static boolean syncedCoopMode = false;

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
        // Layout is computed dynamically in render() so resizes and first-frame opens are always centered.
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // V28.1 100% opaque A.R.I.A. Holographic Simulation Void (zero Overworld bleed / Gaussian blur).
        HoloVoidBackdrop.render(g, this.width, this.height, partialTick);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        // Draw backdrop ONCE BEFORE the panel — do NOT call super.render() (MC 1.21.1 Screen.render()
        // calls renderBackground() a second time and wipes z=0 fills & shadow=false strings!).
        this.renderBackground(g, mouseX, mouseY, partialTick);

        int sw = this.width > 0 ? this.width : g.guiWidth();
        int sh = this.height > 0 ? this.height : g.guiHeight();
        int panelW = Mth.clamp(sw - 36, MIN_PANEL_W, MAX_PANEL_W);
        int left = (sw - panelW) / 2;
        int top = (sh - PANEL_H) / 2;

        // Animated border scanline glow around outer backdrop
        float pulse = 0.55F + 0.45F * (float) Math.sin((System.currentTimeMillis() % 4000L) / 4000.0D * Math.PI * 2.0D);
        int borderGlow = NexusUiKit.withAlpha(NexusUiKit.CYAN, Math.round(40 + pulse * 60));
        g.renderOutline(left - 4, top - 4, panelW + 8, PANEL_H + 8, borderGlow);

        // Main tactical dark panel + corner brackets + subtle scanlines
        NexusUiKit.drawPanel(g, left, top, panelW, PANEL_H, NexusUiKit.CYAN, true);

        // Header bar with centered title + mode badge
        g.fill(left + 1, top + 1, left + panelW - 1, top + 27, NexusUiKit.BG_HEADER);
        g.fill(left + 1, top + 27, left + panelW - 1, top + 28, NexusUiKit.withAlpha(NexusUiKit.CYAN, 200));
        g.fill(left + 6, top + 7, left + 8, top + 21, NexusUiKit.CYAN);

        Component title = Component.translatable("screen.basenexus.loading.title");
        int badgeW = syncedCoopMode ? 42 : 36;
        String modeLabel = syncedCoopMode ? "CO-OP" : "SOLO";
        int modeColor = syncedCoopMode ? NexusUiKit.AMBER : NexusUiKit.OK;
        int badgeX = left + panelW - badgeW - 8;
        g.fill(badgeX, top + 7, badgeX + badgeW, top + 21, NexusUiKit.withAlpha(modeColor, 42));
        g.renderOutline(badgeX, top + 7, badgeW, 14, NexusUiKit.withAlpha(modeColor, 200));
        g.drawCenteredString(this.font, modeLabel, badgeX + badgeW / 2, top + 10, modeColor);

        int titleMaxW = Math.max(100, badgeX - (left + 16));
        String titleClip = this.font.width(title) > titleMaxW
                ? this.font.plainSubstrByWidth(title.getString(), Math.max(20, titleMaxW - 6)) + "…"
                : title.getString();
        g.drawString(this.font, titleClip, left + 14, top + 10, NexusUiKit.CYAN, true);

        // Sub-header divider label
        int pct = Mth.clamp(Math.round(syncedProgress * 100.0F), 0, 100);
        String phaseKey = pct < 25 ? "screen.basenexus.loading.phase.terrain"
                : (pct < 60 ? "screen.basenexus.loading.phase.rooms"
                : (pct < 92 ? "screen.basenexus.loading.phase.systems"
                : "screen.basenexus.loading.phase.finalizing"));

        // Progress bar frame (high-contrast centered track + animated cyan fill + glowing leading edge)
        int barX = left + 18;
        int barY = top + 48;
        int barW = panelW - 36;
        int barH = 22;
        int barColor = pct >= 100 ? NexusUiKit.OK : NexusUiKit.CYAN;

        g.fill(barX - 1, barY - 1, barX + barW + 1, barY + barH + 1, NexusUiKit.withAlpha(barColor, 65));
        g.fill(barX, barY, barX + barW, barY + barH, 0xFF060B12);
        g.renderOutline(barX, barY, barW, barH, barColor);

        int innerX = barX + 2;
        int innerY = barY + 2;
        int innerW = Math.max(4, barW - 4);
        int innerH = barH - 4;

        // Animated shimmer track even at 0% so screen feels immediately alive
        long nowMs = System.currentTimeMillis();
        float sweepT = (nowMs % 1600L) / 1600.0F;
        int sweepW = Math.max(28, innerW / 5);
        int sweepX = innerX + Math.round((innerW - sweepW) * sweepT);
        g.fill(sweepX, innerY, sweepX + sweepW, innerY + innerH, NexusUiKit.withAlpha(barColor, 40));

        // Actual progress fill + bright leading edge
        int fillW = Math.round(innerW * (pct / 100.0F));
        if (fillW > 0) {
            g.fill(innerX, innerY, innerX + fillW, innerY + innerH, NexusUiKit.withAlpha(barColor, 200));
            g.fill(innerX, innerY, innerX + fillW, innerY + 3, NexusUiKit.withAlpha(0xFFFFFF, 95));
            int leadX = Math.min(innerX + innerW - 2, innerX + fillW - 2);
            g.fill(leadX, innerY, leadX + 2, innerY + innerH, 0xFFFFFFFF);
        }

        // Crisp segmented tick lines inside progress bar
        for (int s = 1; s < 10; s++) {
            int tx = innerX + (innerW * s) / 10;
            g.fill(tx, innerY, tx + 1, innerY + innerH, 0x44050910);
        }

        // Centered bold percentage readout right over the bar center
        g.drawCenteredString(this.font, pct + "%", barX + barW / 2, barY + (barH - this.font.lineHeight) / 2 + 1, 0xFFFFFFFF);

        // Current generation phase text cleanly centered below bar
        Component phaseComp = Component.translatable(phaseKey);
        int phaseMaxW = panelW - 36;
        String phaseStr = this.font.width(phaseComp) > phaseMaxW
                ? this.font.plainSubstrByWidth(phaseComp.getString(), Math.max(20, phaseMaxW - 6)) + "…"
                : phaseComp.getString();
        g.drawCenteredString(this.font, phaseStr, left + panelW / 2, top + 82, NexusUiKit.TEXT_PRIMARY);

        // Subtle moving telemetry line below phase status
        int lineY = top + 102;
        int lineX = left + 26;
        int lineW = panelW - 52;
        g.fill(lineX, lineY, lineX + lineW, lineY + 1, NexusUiKit.BORDER_STEEL);
        int cursorX = lineX + Math.round((lineW - 24) * ((nowMs % 1800L) / 1800.0F));
        g.fill(cursorX, lineY - 1, cursorX + 24, lineY + 2, NexusUiKit.CYAN);

        // Footer hint cleanly centered at bottom of panel
        Component footer = Component.translatable(syncedCoopMode
                ? "screen.basenexus.loading.footer_coop"
                : "screen.basenexus.loading.footer_solo");
        String footStr = this.font.width(footer) > phaseMaxW
                ? this.font.plainSubstrByWidth(footer.getString(), Math.max(20, phaseMaxW - 6)) + "…"
                : footer.getString();
        g.drawCenteredString(this.font, footStr, left + panelW / 2, top + 114, NexusUiKit.TEXT_SECONDARY);

        // V28.1 animated rotating A.R.I.A. telemetry status line
        int tipIdx = (int) ((nowMs / 3200L) % 4L);
        Component tip = Component.translatable("screen.basenexus.loading.aria_tip." + tipIdx);
        String tipStr = this.font.width(tip) > phaseMaxW
                ? this.font.plainSubstrByWidth(tip.getString(), Math.max(20, phaseMaxW - 6)) + "..."
                : tip.getString();
        g.drawCenteredString(this.font, tipStr, left + panelW / 2, top + 134, NexusUiKit.withAlpha(NexusUiKit.CYAN, 210));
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
