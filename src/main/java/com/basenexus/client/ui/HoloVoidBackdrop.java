package com.basenexus.client.ui;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.util.Mth;

/**
 * V28.1 100% opaque A.R.I.A. Holographic Simulation Chamber backdrop shared by
 * {@code WorldStartChoiceScreen}, {@code PrologueLobbyScreen}, and {@code PrologueLoadingScreen}.
 * Pure {@link GuiGraphics#fill} drawing (zero GL state leaks, zero Overworld grass/sky bleed!).
 */
public final class HoloVoidBackdrop {
    private static final double[][] OCTA_VERTS = {
            { 0.0,  1.25,  0.0},
            { 0.0, -1.25,  0.0},
            { 0.85, 0.0,   0.0},
            {-0.85, 0.0,   0.0},
            { 0.0,  0.0,   0.85},
            { 0.0,  0.0,  -0.85}
    };
    private static final int[][] OCTA_EDGES = {
            {0, 2}, {0, 3}, {0, 4}, {0, 5},
            {1, 2}, {1, 3}, {1, 4}, {1, 5},
            {2, 4}, {4, 3}, {3, 5}, {5, 2}
    };

    private HoloVoidBackdrop() {}

    public static void render(GuiGraphics g, int w, int h, float partialTick) {
        if (w <= 0 || h <= 0) return;
        double t = (System.currentTimeMillis() % 3600000L) / 1000.0D;

        // 1. 100% opaque deep simulation void gradient (#03070E base)
        g.fill(0, 0, w, h, 0xFF03070E);
        int horizonY = Math.round(h * 0.56F);
        g.fillGradient(0, 0, w, horizonY, 0xFF02050A, 0xFF061626);
        g.fillGradient(0, horizonY, w, h, 0xFF071B2C, 0xFF02060D);

        // 2. Subtle ceiling structural ribs (top dome silhouette)
        int cx = w / 2;
        for (int i = -4; i <= 4; i++) {
            int topX = cx + Math.round(i * (w * 0.14F));
            int endX = cx + Math.round(i * (w * 0.06F));
            drawLine(g, topX, 0, endX, Math.round(h * 0.24F), 0x1F2EE6FF);
        }
        for (int r = 1; r <= 3; r++) {
            int ry = Math.round(h * (0.06F * r));
            g.fill(0, ry, w, ry + 1, (r == 3 ? 0x16 : 0x20) << 24 | 0x2EE6FF);
        }

        // 3. Receding perspective cyan grid floor
        int gridColorH = 0x2B2EE6FF;
        int gridColorR = 0x282EE6FF;
        float scroll = (float) ((t * 0.42D) % 1.0D);
        int rows = 10;
        for (int i = 0; i < rows; i++) {
            float u = (i + scroll) / rows;
            float depth = u * u;
            int y = horizonY + Math.round(depth * (h - horizonY));
            int alpha = Mth.clamp(Math.round(18 + depth * 52), 10, 72);
            g.fill(0, y, w, y + 1, (alpha << 24) | 0x2EE6FF);
        }
        g.fill(0, horizonY, w, horizonY + 1, 0x662EE6FF);
        for (int i = -7; i <= 7; i++) {
            int bx = cx + Math.round(i * (w * 0.135F));
            int hx = cx + Math.round(i * (w * 0.018F));
            drawLine(g, hx, horizonY, bx, h, gridColorR);
        }

        // 4. Center rotating 3D wireframe octahedron crystal + dual orbital rings
        int objY = Math.round(h * 0.46F);
        float scale = Math.max(46.0F, Math.min(w, h) * 0.19F);
        double rotY = t * 0.55D;
        double rotX = 0.28D + Math.sin(t * 0.35D) * 0.14D;
        double cosY = Math.cos(rotY), sinY = Math.sin(rotY);
        double cosX = Math.cos(rotX), sinX = Math.sin(rotX);

        int[] sx = new int[OCTA_VERTS.length];
        int[] sy = new int[OCTA_VERTS.length];
        for (int i = 0; i < OCTA_VERTS.length; i++) {
            double x = OCTA_VERTS[i][0];
            double y = OCTA_VERTS[i][1];
            double z = OCTA_VERTS[i][2];
            double rx = x * cosY - z * sinY;
            double rz = x * sinY + z * cosY;
            double ry = y * cosX - rz * sinX;
            double rz2 = y * sinX + rz * cosX;
            double persp = 3.6D / (3.6D + rz2);
            sx[i] = cx + Math.round((float) (rx * persp * scale));
            sy[i] = objY - Math.round((float) (ry * persp * scale));
        }
        for (int[] e : OCTA_EDGES) {
            drawLine(g, sx[e[0]], sy[e[0]], sx[e[1]], sy[e[1]], 0x4E2EE6FF);
        }
        // Subtle glowing nucleus dot
        int corePulse = Math.round(45 + 35 * (float) Math.sin(t * 2.4D));
        g.fill(cx - 3, objY - 3, cx + 3, objY + 3, (corePulse << 24) | 0x2EE6FF);

        // Dual tilted orbital rings
        drawOrbitRing(g, cx, objY, scale * 1.48F, 0.36F, 0.42D + t * 0.18D, 0x3A2EE6FF, 28);
        drawOrbitRing(g, cx, objY, scale * 1.82F, -0.52F, -0.35D - t * 0.14D, 0x2EFFB020, 28);

        // 5. Drifting cyan & amber telemetry motes
        for (int i = 0; i < 20; i++) {
            double seedX = ((i * 73 + 19) % 100) / 100.0D;
            double seedY = ((i * 41 + 7) % 100) / 100.0D;
            double spd = 0.018D + (i % 5) * 0.009D;
            int mx = Math.round((float) (((seedX + Math.sin(t * 0.25D + i) * 0.02D) % 1.0D + 1.0D) % 1.0D * w));
            int my = Math.round((float) (((seedY - t * spd) % 1.0D + 1.0D) % 1.0D * h));
            boolean amber = (i % 4 == 0);
            int alpha = Math.round(48 + 42 * (float) (0.5D + 0.5D * Math.sin(t * 2.0D + i)));
            int col = (alpha << 24) | (amber ? 0xFFB020 : 0x2EE6FF);
            g.fill(mx, my, mx + (i % 3 == 0 ? 2 : 1), my + (i % 3 == 0 ? 2 : 1), col);
        }

        // 6. Crisp CRT scanlines (every 3px, subtle)
        for (int y = 0; y < h; y += 3) {
            g.fill(0, y, w, y + 1, 0x16000000);
        }

        // 7. Soft radial edge vignette
        int vBand = Math.max(18, Math.min(w, h) / 10);
        for (int i = 0; i < vBand; i++) {
            int a = Math.round((1.0F - i / (float) vBand) * 115.0F);
            int c = (a << 24) | 0x000000;
            g.fill(0, i, w, i + 1, c);
            g.fill(0, h - 1 - i, w, h - i, c);
            g.fill(i, 0, i + 1, h, c);
            g.fill(w - 1 - i, 0, w - i, h, c);
        }

        // 8. Corner technical HUD reticle marks
        int m = 10;
        int len = 16;
        int cornerCol = 0x662EE6FF;
        g.fill(m, m, m + len, m + 1, cornerCol);
        g.fill(m, m, m + 1, m + len, cornerCol);
        g.fill(w - m - len, m, w - m, m + 1, cornerCol);
        g.fill(w - m - 1, m, w - m, m + len, cornerCol);
        g.fill(m, h - m - 1, m + len, h - m, cornerCol);
        g.fill(m, h - m - len, m + 1, h - m, cornerCol);
        g.fill(w - m - len, h - m - 1, w - m, h - m, cornerCol);
        g.fill(w - m - 1, h - m - len, w - m, h - m, cornerCol);

        // Minimal corner telemetry label (pure numeric/system IDs)
        Font font = net.minecraft.client.Minecraft.getInstance().font;
        if (font != null) {
            long sec = ((long) t) % 3600L;
            String clock = String.format("A.R.I.A. // SIM %02d:%02d", sec / 60L, sec % 60L);
            g.drawString(font, "SEC-01 // GRID 68m", m + 5, m + 4, 0x552EE6FF, false);
            g.drawString(font, clock, w - m - 5 - font.width(clock), h - m - 11, 0x552EE6FF, false);
        }
    }

    private static void drawOrbitRing(GuiGraphics g, int cx, int cy, float radius,
                                      float tiltX, double rollZ, int color, int segs) {
        double cosZ = Math.cos(rollZ), sinZ = Math.sin(rollZ);
        int prevX = 0, prevY = 0;
        for (int i = 0; i <= segs; i++) {
            double ang = (Math.PI * 2.0D * i) / segs;
            double lx = Math.cos(ang) * radius;
            double ly = Math.sin(ang) * radius * tiltX;
            int px = cx + Math.round((float) (lx * cosZ - ly * sinZ));
            int py = cy + Math.round((float) (lx * sinZ + ly * cosZ));
            if (i > 0) {
                drawLine(g, prevX, prevY, px, py, color);
            }
            prevX = px;
            prevY = py;
        }
    }

    private static void drawLine(GuiGraphics g, int x0, int y0, int x1, int y1, int color) {
        int dx = x1 - x0;
        int dy = y1 - y0;
        int steps = Math.max(Math.abs(dx), Math.abs(dy));
        if (steps <= 0) {
            g.fill(x0, y0, x0 + 1, y0 + 1, color);
            return;
        }
        // Step lightly for long lines so GUI fill count stays fast and crisp
        int stride = steps > 120 ? Math.max(2, steps / 90) : (steps > 40 ? 2 : 1);
        for (int i = 0; i <= steps; i += stride) {
            float u = i / (float) steps;
            int px = x0 + Math.round(dx * u);
            int py = y0 + Math.round(dy * u);
            g.fill(px, py, px + 1, py + 1, color);
        }
    }
}
