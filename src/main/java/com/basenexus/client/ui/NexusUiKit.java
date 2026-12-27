package com.basenexus.client.ui;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;

import javax.annotation.Nullable;

/**
 * Shared "Nexus Tactical Dark" UI design system for all BaseNexus screens.
 * Palette:
 *   Graphite panels:  #0B1118 (translucent)
 *   Corner brackets:  #1F3A4D
 *   Cyan accent:      #2EE6FF
 *   Amber accent:     #FFB020
 *   Alert accent:     #FF3B4E
 *   Bio accent:       #C83CFF
 */
public final class NexusUiKit {
    private NexusUiKit() {}

    // Core Palette (ARGB)
    public static final int BG_BACKDROP     = 0x7A04080E;
    public static final int BG_PANEL        = 0xEA0B1118;
    public static final int BG_PANEL_SOLID  = 0xF50B1118;
    public static final int BG_SUBPANEL     = 0xCC0F1722;
    public static final int BG_HEADER       = 0xE6101B28;
    public static final int BG_SLOT         = 0xFF0E1620;
    public static final int BG_TRACK        = 0xFF070C12;

    public static final int BORDER_STEEL    = 0xFF1F3A4D;
    public static final int BORDER_SUBTLE   = 0xFF152735;
    public static final int BORDER_HOVER    = 0xFF2EE6FF;

    public static final int CYAN            = 0xFF2EE6FF;
    public static final int CYAN_DIM        = 0x552EE6FF;
    public static final int AMBER           = 0xFFFFB020;
    public static final int AMBER_DIM       = 0x55FFB020;
    public static final int ALERT           = 0xFFFF3B4E;
    public static final int ALERT_DIM       = 0x55FF3B4E;
    public static final int BIO             = 0xFFC83CFF;
    public static final int BIO_DIM         = 0x55C83CFF;
    public static final int OK              = 0xFF28E08B;
    public static final int OK_DIM          = 0x5528E08B;

    public static final int TEXT_PRIMARY    = 0xFFE6F4FA;
    public static final int TEXT_SECONDARY  = 0xFF93AFC2;
    public static final int TEXT_DIM        = 0xFF536F82;

    // Button surface colors
    private static final int BTN_BG_IDLE     = 0xD9101A26;
    private static final int BTN_BG_HOVER    = 0xE616283B;
    private static final int BTN_BG_ACTIVE   = 0xE6123346;
    private static final int BTN_BG_DISABLED = 0xAA0C1219;

    public static int withAlpha(int rgb, int alpha) {
        return (Mth.clamp(alpha, 0, 255) << 24) | (rgb & 0x00FFFFFF);
    }

    public static int colorForRatio(float ratio, boolean invertHeat) {
        float r = Mth.clamp(ratio, 0.0F, 1.0F);
        if (invertHeat) {
            if (r >= 0.80F) return ALERT;
            if (r >= 0.50F) return AMBER;
            return CYAN;
        }
        if (r <= 0.20F) return ALERT;
        if (r <= 0.45F) return AMBER;
        return OK;
    }

    /**
     * Draws a translucent graphite panel with steel border and beveled corner brackets.
     */
    public static void drawPanel(GuiGraphics g, int x, int y, int w, int h, int accentColor) {
        drawPanel(g, x, y, w, h, accentColor, true);
    }

    public static void drawPanel(GuiGraphics g, int x, int y, int w, int h, int accentColor, boolean scanlines) {
        // Outer soft shadow
        g.fill(x - 1, y - 1, x + w + 1, y + h + 1, 0x66000000);
        // Main translucent graphite body
        g.fill(x, y, x + w, y + h, BG_PANEL);
        // Subtle top inner sheen
        g.fill(x + 1, y + 1, x + w - 1, y + 2, withAlpha(accentColor, 38));
        // Primary steel frame
        g.renderOutline(x, y, w, h, BORDER_STEEL);
        // Secondary subtle inset border
        if (w > 8 && h > 8) {
            g.renderOutline(x + 2, y + 2, w - 4, h - 4, BORDER_SUBTLE);
        }
        if (scanlines && w > 12 && h > 12) {
            drawScanlineVignette(g, x + 2, y + 2, w - 4, h - 4);
        }
        // Crisp beveled corner brackets
        int brLen = Math.max(5, Math.min(11, Math.min(w, h) / 6));
        drawCornerBrackets(g, x, y, w, h, brLen, accentColor);
    }

    public static void drawSubPanel(GuiGraphics g, int x, int y, int w, int h, int borderColor) {
        g.fill(x, y, x + w, y + h, BG_SUBPANEL);
        g.renderOutline(x, y, w, h, borderColor);
    }

    public static void drawSubPanelWithBrackets(GuiGraphics g, int x, int y, int w, int h, int borderColor, int bracketColor) {
        drawSubPanel(g, x, y, w, h, borderColor);
        drawCornerBrackets(g, x, y, w, h, Math.max(4, Math.min(7, Math.min(w, h) / 5)), bracketColor);
    }

    public static void drawHeaderBar(GuiGraphics g, int x, int y, int w, int h, int accentColor) {
        g.fill(x + 1, y + 1, x + w - 1, y + h, BG_HEADER);
        g.fill(x + 1, y + h, x + w - 1, y + h + 1, withAlpha(accentColor, 180));
        // Left indicator tick
        g.fill(x + 4, y + 4, x + 6, y + h - 3, accentColor);
    }

    public static void drawHeaderBar(GuiGraphics g, Font font, int x, int y, int w, int h, Component title, int accentColor) {
        drawHeaderBar(g, x, y, w, h, accentColor);
        g.drawString(font, title, x + 10, y + (h - font.lineHeight) / 2 + 1, accentColor, false);
    }

    /**
     * Crisp beveled corner brackets (#1F3A4D outer accent or semantic color).
     */
    public static void drawCornerBrackets(GuiGraphics g, int x, int y, int w, int h, int len, int color) {
        int l = Math.max(2, Math.min(len, Math.min(w, h) / 2));
        // Top-left
        g.fill(x, y, x + l, y + 2, color);
        g.fill(x, y, x + 2, y + l, color);
        g.fill(x + 1, y + 1, x + 3, y + 3, color);
        // Top-right
        g.fill(x + w - l, y, x + w, y + 2, color);
        g.fill(x + w - 2, y, x + w, y + l, color);
        g.fill(x + w - 3, y + 1, x + w - 1, y + 3, color);
        // Bottom-left
        g.fill(x, y + h - 2, x + l, y + h, color);
        g.fill(x, y + h - l, x + 2, y + h, color);
        g.fill(x + 1, y + h - 3, x + 3, y + h - 1, color);
        // Bottom-right
        g.fill(x + w - l, y + h - 2, x + w, y + h, color);
        g.fill(x + w - 2, y + h - l, x + w, y + h, color);
        g.fill(x + w - 3, y + h - 3, x + w - 1, y + h - 1, color);
    }

    /**
     * Subtle scanline + edge vignette overlay to give tactical depth without blurring text.
     */
    public static void drawScanlineVignette(GuiGraphics g, int x, int y, int w, int h) {
        for (int sy = y + 2; sy < y + h - 1; sy += 3) {
            g.fill(x, sy, x + w, sy + 1, 0x10000000);
        }
        int vigH = Math.min(12, h / 5);
        int vigW = Math.min(12, w / 5);
        for (int i = 0; i < vigH; i++) {
            int a = (int) ((1.0F - i / (float) Math.max(1, vigH)) * 28.0F);
            int col = withAlpha(0x000000, a);
            g.fill(x, y + i, x + w, y + i + 1, col);
            g.fill(x, y + h - 1 - i, x + w, y + h - i, col);
        }
        for (int i = 0; i < vigW; i++) {
            int a = (int) ((1.0F - i / (float) Math.max(1, vigW)) * 20.0F);
            int col = withAlpha(0x000000, a);
            g.fill(x + i, y, x + i + 1, y + h, col);
            g.fill(x + w - 1 - i, y, x + w - i, y + h, col);
        }
    }

    public static void drawDividerH(GuiGraphics g, int x, int y, int w) {
        g.fill(x, y, x + w, y + 1, BORDER_STEEL);
    }

    public static void drawDividerV(GuiGraphics g, int x, int y, int h) {
        g.fill(x, y, x + 1, y + h, BORDER_STEEL);
    }

    /**
     * Draws a crisp 18x18 slot backdrop matching vanilla AbstractContainerMenu slot coordinates (offset -1, -1).
     */
    public static void drawSlotFrame(GuiGraphics g, int sx, int sy, boolean unlocked, int accentColor) {
        g.fill(sx, sy, sx + 18, sy + 18, unlocked ? BG_SLOT : 0x88080D12);
        g.renderOutline(sx, sy, 18, 18, unlocked ? BORDER_STEEL : BORDER_SUBTLE);
        if (unlocked) {
            g.fill(sx + 1, sy + 1, sx + 3, sy + 2, withAlpha(accentColor, 120));
            g.fill(sx + 1, sy + 1, sx + 2, sy + 3, withAlpha(accentColor, 120));
        } else {
            // subtle locked crosshatch
            g.fill(sx + 3, sy + 8, sx + 15, sy + 10, 0x33354A5A);
            g.fill(sx + 8, sy + 3, sx + 10, sy + 15, 0x33354A5A);
        }
    }

    /**
     * Horizontal segmented gauge for FE / Shield / Thermal / Bandwidth / Core HP.
     */
    public static void drawSegmentedGauge(GuiGraphics g, Font font, int x, int y, int w, int h,
                                          int val, int max, int segments, int color,
                                          String label, String valueText) {
        g.fill(x, y, x + w, y + h, BG_TRACK);
        g.renderOutline(x, y, w, h, BORDER_STEEL);

        float frac = max > 0 ? Mth.clamp((float) val / max, 0.0F, 1.0F) : 0.0F;
        int segCount = Math.max(4, segments);
        int innerX = x + 2;
        int innerY = y + 2;
        int innerW = Math.max(4, w - 4);
        int innerH = Math.max(2, h - 4);
        int gap = innerW > segCount * 4 ? 1 : 0;
        float segW = (innerW - gap * (segCount - 1)) / (float) segCount;
        int filledSegs = Math.round(frac * segCount);
        if (frac > 0.001F && filledSegs == 0) filledSegs = 1;

        for (int i = 0; i < segCount; i++) {
            int sx0 = innerX + Math.round(i * (segW + gap));
            int sx1 = (i == segCount - 1) ? (innerX + innerW) : Math.max(sx0 + 1, innerX + Math.round((i + 1) * segW + i * gap));
            if (i < filledSegs) {
                g.fill(sx0, innerY, sx1, innerY + innerH, withAlpha(color, 175));
                g.fill(sx0, innerY, sx1, innerY + 1, withAlpha(0xFFFFFF, 70));
            } else {
                g.fill(sx0, innerY, sx1, innerY + innerH, 0xFF101822);
            }
        }

        if (label != null && !label.isEmpty()) {
            g.drawString(font, label, x + 4, y + Math.max(1, (h - font.lineHeight) / 2 + 1), TEXT_PRIMARY, true);
        }
        if (valueText != null && !valueText.isEmpty()) {
            int tw = font.width(valueText);
            g.drawString(font, valueText, x + w - tw - 4, y + Math.max(1, (h - font.lineHeight) / 2 + 1), TEXT_PRIMARY, true);
        }
    }

    /**
     * Vertical segmented tank gauge (e.g. Core Cooling Unit coolant tank).
     */
    public static void drawVerticalSegmentedTank(GuiGraphics g, int x, int y, int w, int h,
                                                 int val, int max, int segments, int color) {
        g.fill(x, y, x + w, y + h, BG_TRACK);
        g.renderOutline(x, y, w, h, BORDER_STEEL);

        float frac = max > 0 ? Mth.clamp((float) val / max, 0.0F, 1.0F) : 0.0F;
        int segCount = Math.max(4, segments);
        int innerX = x + 2;
        int innerY = y + 2;
        int innerW = Math.max(2, w - 4);
        int innerH = Math.max(4, h - 4);
        int gap = 1;
        float segH = (innerH - gap * (segCount - 1)) / (float) segCount;
        int filledSegs = Math.round(frac * segCount);
        if (frac > 0.001F && filledSegs == 0) filledSegs = 1;

        for (int i = 0; i < segCount; i++) {
            int sy1 = innerY + innerH - Math.round(i * (segH + gap));
            int sy0 = Math.min(sy1 - 1, innerY + innerH - Math.round((i + 1) * segH + i * gap));
            if (i < filledSegs) {
                g.fill(innerX, sy0, innerX + innerW, sy1, withAlpha(color, 210));
                g.fill(innerX, sy0, innerX + 2, sy1, withAlpha(0xFFFFFF, 65));
            } else {
                g.fill(innerX, sy0, innerX + innerW, sy1, 0xFF101822);
            }
        }
        drawCornerBrackets(g, x, y, w, h, 4, color);
    }

    /**
     * Draw a compact pill/status badge.
     */
    public static void drawBadge(GuiGraphics g, Font font, int x, int y, Component text, int accentColor) {
        int tw = font.width(text);
        int bw = tw + 8;
        int bh = 12;
        g.fill(x, y, x + bw, y + bh, withAlpha(accentColor, 36));
        g.renderOutline(x, y, bw, bh, withAlpha(accentColor, 180));
        g.drawString(font, text, x + 4, y + 2, accentColor, false);
    }

    /**
     * Animated boot scanline sweep used on screen open.
     */
    public static void drawFadeInSweep(GuiGraphics g, int x, int y, int w, int h, float fade, int accentColor) {
        int scanY = y + Math.round(fade * (h - 2));
        int scanAlpha = Mth.clamp(Math.round((1.0F - fade) * 180.0F), 0, 255);
        g.fill(x + 2, scanY, x + w - 2, scanY + 2, withAlpha(accentColor, scanAlpha));
        int borderAlpha = Mth.clamp(Math.round((1.0F - fade) * 140.0F), 0, 255);
        g.renderOutline(x - 1, y - 1, w + 2, h + 2, withAlpha(accentColor, borderAlpha));
        RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
    }

    public static String fmtFe(int fe) {
        if (fe >= 1_000_000) return String.format("%.1fM", fe / 1_000_000.0F);
        if (fe >= 1_000) return String.format("%.1fk", fe / 1_000.0F);
        return String.valueOf(fe);
    }

    public static String fmtPct(int val, int max) {
        if (max <= 0) return "0%";
        return Math.round(100.0F * Mth.clamp(val / (float) max, 0.0F, 1.0F)) + "%";
    }

    public static TacticalButton button(int x, int y, int w, int h, Component message,
                                        Button.OnPress onPress) {
        return new TacticalButton(x, y, w, h, message, onPress, CYAN);
    }

    public static TacticalButton button(int x, int y, int w, int h, Component message,
                                        Button.OnPress onPress, int accentColor) {
        return new TacticalButton(x, y, w, h, message, onPress, accentColor);
    }

    public static TacticalButton button(int x, int y, int w, int h, Component message,
                                        Button.OnPress onPress, int accentColor, @Nullable Component tooltip) {
        TacticalButton btn = new TacticalButton(x, y, w, h, message, onPress, accentColor);
        if (tooltip != null) btn.setTooltip(Tooltip.create(tooltip));
        return btn;
    }

    /**
     * Crisp Nexus Tactical Dark button with hover / active / disabled / locked states.
     */
    public static class TacticalButton extends Button {
        private int accentColor;
        private boolean selected = false;
        private boolean locked = false;
        private boolean tabStyle = false;

        public TacticalButton(int x, int y, int w, int h, Component message, OnPress onPress, int accentColor) {
            super(x, y, w, h, message, onPress, DEFAULT_NARRATION);
            this.accentColor = accentColor;
        }

        public TacticalButton setAccent(int accentColor) {
            this.accentColor = accentColor;
            return this;
        }

        public TacticalButton setSelected(boolean selected) {
            this.selected = selected;
            return this;
        }

        public boolean isSelected() {
            return selected;
        }

        public TacticalButton setLocked(boolean locked) {
            this.locked = locked;
            if (locked) this.active = false;
            return this;
        }

        public boolean isLocked() {
            return locked;
        }

        public TacticalButton setTabStyle(boolean tabStyle) {
            this.tabStyle = tabStyle;
            return this;
        }

        @Override
        protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
            int x = getX();
            int y = getY();
            int w = getWidth();
            int h = getHeight();
            boolean hov = isHovered() && active && !locked;

            int bg;
            int border;
            int textCol;
            if (locked) {
                bg = 0xAA0A0E14;
                border = 0xFF2B2230;
                textCol = TEXT_DIM;
            } else if (!active) {
                bg = BTN_BG_DISABLED;
                border = BORDER_SUBTLE;
                textCol = TEXT_DIM;
            } else if (selected) {
                bg = BTN_BG_ACTIVE;
                border = accentColor;
                textCol = 0xFFFFFFFF;
            } else if (hov) {
                bg = BTN_BG_HOVER;
                border = accentColor;
                textCol = 0xFFFFFFFF;
            } else {
                bg = BTN_BG_IDLE;
                border = BORDER_STEEL;
                textCol = TEXT_PRIMARY;
            }

            g.fill(x, y, x + w, y + h, bg);

            if (tabStyle) {
                g.renderOutline(x, y, w, h, selected ? border : BORDER_SUBTLE);
                if (selected) {
                    g.fill(x + 1, y + h - 2, x + w - 1, y + h, accentColor);
                    g.fill(x + 1, y + 1, x + w - 1, y + 2, withAlpha(accentColor, 85));
                } else if (hov) {
                    g.fill(x + 1, y + h - 1, x + w - 1, y + h, withAlpha(accentColor, 140));
                }
            } else {
                g.renderOutline(x, y, w, h, border);
                if (selected || hov) {
                    int bLen = Math.max(3, Math.min(5, Math.min(w, h) / 3));
                    g.fill(x, y, x + bLen, y + 1, accentColor);
                    g.fill(x, y, x + 1, y + bLen, accentColor);
                    g.fill(x + w - bLen, y + h - 1, x + w, y + h, accentColor);
                    g.fill(x + w - 1, y + h - bLen, x + w, y + h, accentColor);
                }
                if (selected) {
                    g.fill(x + 2, y + 3, x + 4, y + h - 3, accentColor);
                }
                if (locked) {
                    g.fill(x + 2, y + 2, x + 5, y + 5, withAlpha(ALERT, 160));
                }
            }

            Font font = Minecraft.getInstance().font;
            Component msg = getMessage();
            int maxTextW = Math.max(8, w - 6);
            String rendered = font.plainSubstrByWidth(msg.getString(), maxTextW);
            // Preserve component formatting if it already fits
            int tx;
            int ty = y + (h - font.lineHeight) / 2 + 1;
            if (font.width(msg) <= maxTextW) {
                tx = x + (w - font.width(msg)) / 2;
                g.drawString(font, msg, tx, ty, textCol, false);
            } else {
                String clipped = font.plainSubstrByWidth(msg.getString(), Math.max(4, maxTextW - 5)) + "…";
                tx = x + (w - font.width(clipped)) / 2;
                g.drawString(font, clipped, tx, ty, textCol, false);
            }
        }
    }
}
