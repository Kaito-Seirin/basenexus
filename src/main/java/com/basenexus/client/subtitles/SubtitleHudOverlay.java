package com.basenexus.client.subtitles;

import com.basenexus.client.ui.NexusUiKit;
import com.basenexus.item.SeedZeroCaseItem;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;

import java.lang.reflect.Field;
import java.util.List;

/**
 * Director-approved tactical cinema subtitle HUD overlay.
 *
 * <p>Layout & palette:
 * <ul>
 *   <li>Bottom-center above hotbar (and survival hearts/XP bar), max 2 wrapped lines.</li>
 *   <li>Translucent {@code #0B1118} dark tactical pill with colored accent bar and corner ticks.</li>
 *   <li>Colored speaker tags:
 *       FACILITY {@code #2EE6FF}, PROTOMIND glitch {@code #FF3B4E},
 *       GUARD {@code #A6FF4D}, SCIENTIST {@code #FFB020}.</li>
 *   <li>Subtle chromatic glitch + glyph corruption for PROTOMIND takeover segments.</li>
 * </ul>
 */
public final class SubtitleHudOverlay {
    private static final int PILL_BG_RGB = 0x0B1118;
    private static final int MAX_LINES = 2;
    private static final int PILL_MAX_WIDTH = 440;
    private static final int PILL_PAD_X = 9;
    private static final int PILL_PAD_Y = 5;
    private static final char[] GLITCH_GLYPHS = {'█', '▓', '▒', '░', '#', '%', '/', '!'};
    private static Field overlayMessageTimeField;
    private static boolean overlayFieldLookedUp = false;

    private SubtitleHudOverlay() {}

    /**
     * {@code LayeredDraw.Layer} entry point for {@code RegisterGuiLayersEvent.registerAboveAll(...)}.
     */
    public static void render(GuiGraphics g, DeltaTracker deltaTracker) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null || mc.player == null || mc.options.hideGui) return;
        if (mc.screen != null && !(mc.screen instanceof ChatScreen)) return;

        NexusSubtitleEngine.ActiveDisplay active = NexusSubtitleEngine.updateAndSnapshot();
        if (active == null || active.alpha() <= 0.02F) return;

        Font font = mc.font;
        int sw = mc.getWindow().getGuiScaledWidth();
        int sh = mc.getWindow().getGuiScaledHeight();

        String displayTag = active.glitch() ? corruptTagIfPulsing(active.tag(), active.cueElapsedMs()) : active.tag();
        String fullText = active.glitch() ? corruptBodySparsely(active.text(), active.segElapsedMs()) : active.text();

        int maxPillW = Math.min(PILL_MAX_WIDTH, sw - 28);
        int maxTextW = Math.max(120, maxPillW - PILL_PAD_X * 2 - 4);

        Component tagComp = Component.literal(displayTag + " ");
        int tagW = font.width(tagComp);

        // Wrap combined text into at most 2 lines.
        Component combined = Component.literal(displayTag + " " + fullText);
        List<FormattedCharSequence> wrapped = font.split(combined, maxTextW);
        int lineCount = Math.min(MAX_LINES, Math.max(1, wrapped.size()));
        boolean truncated = wrapped.size() > MAX_LINES;

        int contentW = 0;
        for (int i = 0; i < lineCount; i++) {
            contentW = Math.max(contentW, font.width(wrapped.get(i)));
        }
        if (truncated) {
            contentW = Math.max(contentW, maxTextW);
        }

        int pillW = Math.min(maxPillW, contentW + PILL_PAD_X * 2 + 4);
        int lineH = font.lineHeight + 2;
        int pillH = lineCount * lineH + PILL_PAD_Y * 2 - 2;

        // Bottom-center cleanly above hotbar + survival hearts/armor/XP + action bar / prologue meltdown timer.
        // V20: shift UP by 34px whenever the prologue meltdown timer or any action-bar message is visible so they NEVER collide!
        boolean survivalHud = mc.gameMode != null && mc.gameMode.canHurtPlayer();
        boolean timerOrActionBarActive = SeedZeroCaseItem.isClientPrologueActive() || isVanillaActionBarActive(mc);
        int bottomOffset = (mc.screen instanceof ChatScreen)
                ? 32
                : ((survivalHud ? 68 : 48) + (timerOrActionBarActive ? 34 : 0));
        int px = (sw - pillW) / 2;
        int py = Math.max(24, sh - bottomOffset - pillH);

        // Glitch micro-jitter for PROTOMIND takeover segments
        int jitterX = 0;
        int jitterY = 0;
        if (active.glitch()) {
            long phase = active.cueElapsedMs() / 55L;
            int hash = mixHash(phase);
            if ((hash & 7) == 0) {
                jitterX = ((hash >> 3) & 1) == 0 ? -1 : 1;
            }
            if ((hash & 31) == 0) {
                jitterY = ((hash >> 5) & 1) == 0 ? -1 : 1;
            }
        }
        px += jitterX;
        py += jitterY;

        float alpha = Mth.clamp(active.alpha(), 0.0F, 1.0F);
        int bgAlpha = Math.round(alpha * 218.0F);      // ~85% opaque #0B1118
        int borderAlpha = Math.round(alpha * 185.0F);
        int accentAlpha = Math.round(alpha * 245.0F);
        int textAlpha = Math.round(alpha * 255.0F);

        int bgCol = NexusUiKit.withAlpha(PILL_BG_RGB, bgAlpha);
        int borderCol = NexusUiKit.withAlpha(active.glitch() ? 0x5A1C25 : 0x1F3A4D, borderAlpha);
        int accentCol = NexusUiKit.withAlpha(active.colorArgb(), accentAlpha);
        int bodyCol = NexusUiKit.withAlpha(0xE6F4FA, textAlpha);

        // Soft outer shadow
        g.fill(px - 1, py - 1, px + pillW + 1, py + pillH + 1, NexusUiKit.withAlpha(0x000000, Math.round(alpha * 95.0F)));
        // Translucent #0B1118 tactical pill body
        g.fill(px, py, px + pillW, py + pillH, bgCol);
        // Subtle inner scanline sheen on top pixel
        g.fill(px + 2, py + 1, px + pillW - 2, py + 2, NexusUiKit.withAlpha(active.colorArgb(), Math.round(alpha * 44.0F)));
        // Frame + left colored speaker bar
        g.renderOutline(px, py, pillW, pillH, borderCol);
        g.fill(px, py, px + 3, py + pillH, accentCol);
        // Minimal right corner ticks
        g.fill(px + pillW - 6, py, px + pillW, py + 1, accentCol);
        g.fill(px + pillW - 6, py + pillH - 1, px + pillW, py + pillH, accentCol);

        // Optional glitch chromatic pulse line
        if (active.glitch() && ((active.cueElapsedMs() / 90L) % 6L == 0L)) {
            int scanY = py + 2 + (int) (Math.abs(mixHash(active.cueElapsedMs() / 37L)) % Math.max(1, pillH - 4));
            g.fill(px + 3, scanY, px + pillW - 1, scanY + 1, NexusUiKit.withAlpha(0xFF3B4E, Math.round(alpha * 65.0F)));
        }

        // Render max 2 wrapped lines with colored speaker tag prefix on line 0
        int txBase = px + PILL_PAD_X + 3;
        int tyBase = py + PILL_PAD_Y;

        for (int i = 0; i < lineCount; i++) {
            int ty = tyBase + i * lineH;
            if (i == 0) {
                // Draw tag in speaker color (with optional cyan/crimson chromatic ghost on glitch)
                if (active.glitch() && ((active.cueElapsedMs() / 70L) & 3L) == 0L) {
                    g.drawString(font, displayTag, txBase - 1, ty,
                            NexusUiKit.withAlpha(0x2EE6FF, Math.round(alpha * 120.0F)), false);
                }
                g.drawString(font, displayTag, txBase, ty, accentCol, true);

                // Extract line 0 remainder after tag cleanly
                String line0Full = sequenceToString(wrapped.get(0));
                String prefix = displayTag + " ";
                String remainder = line0Full.startsWith(prefix)
                        ? line0Full.substring(prefix.length())
                        : (line0Full.startsWith(displayTag) ? line0Full.substring(displayTag.length()) : line0Full);
                if (truncated && lineCount == 1) {
                    remainder = fitWithEllipsis(font, remainder, Math.max(16, maxTextW - tagW));
                }
                g.drawString(font, remainder, txBase + tagW, ty, bodyCol, true);
            } else {
                String lineStr = sequenceToString(wrapped.get(i));
                if (truncated) {
                    lineStr = fitWithEllipsis(font, lineStr, maxTextW);
                }
                g.drawString(font, lineStr, txBase, ty, bodyCol, true);
            }
        }
    }

    /**
     * Convenience hook if registered via {@code NeoForge.EVENT_BUS.addListener(SubtitleHudOverlay::onRenderGuiPost)}.
     */
    public static void onRenderGuiPost(RenderGuiLayerEvent.Post event) {
        if (!event.getName().getPath().equals("chat")) return;
        render(event.getGuiGraphics(), event.getPartialTick());
    }

    private static String corruptTagIfPulsing(String tag, long elapsedMs) {
        long tick = elapsedMs / 85L;
        int h = mixHash(tick);
        if ((h & 15) != 0 || tag.length() < 4) return tag;
        char[] chars = tag.toCharArray();
        int idx = 1 + (Math.abs(h >> 4) % (chars.length - 2));
        chars[idx] = GLITCH_GLYPHS[Math.abs(h >> 8) % GLITCH_GLYPHS.length];
        return new String(chars);
    }

    private static String corruptBodySparsely(String body, long segElapsedMs) {
        // Heavier corruption in the first 350ms of a takeover transition, sparse flicker afterwards.
        boolean burst = segElapsedMs < 350L;
        long bucket = segElapsedMs / (burst ? 45L : 110L);
        int h = mixHash(bucket * 31L + 7L);
        if (!burst && (h & 7) != 0) return body;
        if (body.length() < 6) return body;

        char[] chars = body.toCharArray();
        int swaps = burst ? Math.min(3, chars.length / 8 + 1) : 1;
        for (int s = 0; s < swaps; s++) {
            int hs = mixHash(bucket + s * 97L);
            int idx = Math.abs(hs) % chars.length;
            if (chars[idx] != ' ' && chars[idx] != '—' && chars[idx] != '.') {
                chars[idx] = GLITCH_GLYPHS[Math.abs(hs >> 6) % GLITCH_GLYPHS.length];
            }
        }
        return new String(chars);
    }

    private static String sequenceToString(FormattedCharSequence seq) {
        StringBuilder sb = new StringBuilder();
        seq.accept((index, style, codePoint) -> {
            sb.appendCodePoint(codePoint);
            return true;
        });
        return sb.toString();
    }

    private static String fitWithEllipsis(Font font, String text, int maxW) {
        if (font.width(text) <= maxW) return text;
        int ellW = font.width("…");
        String cut = font.plainSubstrByWidth(text, Math.max(4, maxW - ellW));
        return cut + "…";
    }

    private static boolean isVanillaActionBarActive(Minecraft mc) {
        if (mc == null || mc.gui == null) return false;
        try {
            if (!overlayFieldLookedUp) {
                overlayFieldLookedUp = true;
                for (String name : new String[]{"overlayMessageTime", "f_92990_"}) {
                    try {
                        Field f = Gui.class.getDeclaredField(name);
                        f.setAccessible(true);
                        overlayMessageTimeField = f;
                        break;
                    } catch (NoSuchFieldException ignored) {}
                }
            }
            if (overlayMessageTimeField != null) {
                return overlayMessageTimeField.getInt(mc.gui) > 0;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private static int mixHash(long x) {
        long z = x * 0x9E3779B97F4A7C15L;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return (int) (z ^ (z >>> 31));
    }
}
