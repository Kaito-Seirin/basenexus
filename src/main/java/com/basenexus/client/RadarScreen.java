package com.basenexus.client;

import com.basenexus.client.ui.NexusUiKit;
import com.basenexus.client.ui.NexusUiKit.TacticalButton;
import com.basenexus.compat.ModIntegrations;
import com.basenexus.menu.RadarMenu;
import com.basenexus.network.NexusPackets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public class RadarScreen extends AbstractContainerScreen<RadarMenu> {
    private static final String[] COMPASS_KEYS = {
            "gui.basenexus.compass.n", "gui.basenexus.compass.ne",
            "gui.basenexus.compass.e", "gui.basenexus.compass.se",
            "gui.basenexus.compass.s", "gui.basenexus.compass.sw",
            "gui.basenexus.compass.w", "gui.basenexus.compass.nw"
    };
    private TacticalButton filterBtn;
    private TacticalButton sirenBtn;

    private record RadarBlip(double x, double z, int blockX, int blockZ, double distSq, boolean isPlayer, String name) {}

    private int[] cachedTerrainColors = null;
    private BlockPos cachedRadarPos = null;
    private int cachedScanRadius = -1;
    private ResourceLocation cachedDim = null;
    private long lastTerrainScanTime = 0L;

    private final List<RadarBlip> cachedBlips = new ArrayList<>();
    private BlockPos cachedBlipRadarPos = null;
    private int cachedBlipScanRadius = -1;
    private int cachedBlipFilter = -1;
    private ResourceLocation cachedBlipDim = null;
    private long lastBlipScanTime = 0L;

    private void refreshBlipCache(Minecraft mc, BlockPos rp, int scanR, int filter) {
        if (mc.level == null || scanR <= 0) {
            cachedBlips.clear();
            return;
        }
        ResourceLocation dim = mc.level.dimension().location();
        long now = System.currentTimeMillis();
        if (rp.equals(cachedBlipRadarPos)
                && scanR == cachedBlipScanRadius
                && filter == cachedBlipFilter
                && dim.equals(cachedBlipDim)
                && now - lastBlipScanTime < 250L) {
            return;
        }
        cachedBlips.clear();
        cachedBlipRadarPos = rp.immutable();
        cachedBlipScanRadius = scanR;
        cachedBlipFilter = filter;
        cachedBlipDim = dim;
        lastBlipScanTime = now;

        double rcx = rp.getX() + 0.5;
        double rcy = rp.getY() + 0.5;
        double rcz = rp.getZ() + 0.5;
        AABB box = new AABB(rp).inflate(scanR);
        for (Entity e : mc.level.getEntities(null, box)) {
            boolean isPlayer = e instanceof Player;
            boolean isEnemy = ModIntegrations.isHostileThreat(e);
            if (!isPlayer && !isEnemy) continue;
            if (filter == 1 && !isPlayer) continue;
            if (filter == 2 && !isEnemy) continue;
            String name = e.getName().getString();
            if (name.length() > 11) name = name.substring(0, 11);
            cachedBlips.add(new RadarBlip(e.getX(), e.getZ(), e.getBlockX(), e.getBlockZ(),
                    e.distanceToSqr(rcx, rcy, rcz), isPlayer, name));
        }
        cachedBlips.sort(Comparator.comparingDouble(RadarBlip::distSq));
    }

    public RadarScreen(RadarMenu menu, Inventory inv, Component title) {
        super(menu, inv, title);
        this.imageWidth = 360;
        this.imageHeight = 232;
    }

    @Override
    protected void init() {
        super.init();
        int rx = leftPos + 156;
        filterBtn = addRenderableWidget(NexusUiKit.button(rx, topPos + 136, 94, 18,
                Component.translatable("gui.basenexus.radar.filter.all"),
                b -> PacketDistributor.sendToServer(new NexusPackets.RadarActionPayload(menu.getRadarPos(), 1)),
                NexusUiKit.CYAN));
        sirenBtn = addRenderableWidget(NexusUiKit.button(rx + 98, topPos + 136, 94, 18,
                Component.translatable("gui.basenexus.radar.siren_on"),
                b -> PacketDistributor.sendToServer(new NexusPackets.RadarActionPayload(menu.getRadarPos(), 2)),
                NexusUiKit.AMBER));
        addRenderableWidget(NexusUiKit.button(rx, topPos + 158, 94, 18,
                Component.translatable("gui.basenexus.radar.highlight"),
                b -> PacketDistributor.sendToServer(new NexusPackets.RadarActionPayload(menu.getRadarPos(), 3)),
                NexusUiKit.CYAN));
        addRenderableWidget(NexusUiKit.button(rx + 98, topPos + 158, 94, 18,
                Component.translatable("gui.basenexus.radar.ping_poi"),
                b -> PacketDistributor.sendToServer(new NexusPackets.RadarActionPayload(menu.getRadarPos(), 4)),
                NexusUiKit.AMBER));
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        if (filterBtn != null) {
            String key = switch (menu.getFilterMode()) {
                case 1 -> "gui.basenexus.radar.filter.players";
                case 2 -> "gui.basenexus.radar.filter.hostiles";
                default -> "gui.basenexus.radar.filter.all";
            };
            filterBtn.setMessage(Component.translatable(key));
        }
        if (sirenBtn != null) {
            boolean on = menu.isSirenEnabled();
            sirenBtn.setSelected(on);
            sirenBtn.setAccent(on ? NexusUiKit.OK : NexusUiKit.ALERT);
            sirenBtn.setMessage(Component.translatable(on
                    ? "gui.basenexus.radar.siren_on" : "gui.basenexus.radar.siren_off"));
        }
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        int x = leftPos;
        int y = topPos;
        NexusUiKit.drawPanel(g, x, y, imageWidth, imageHeight, NexusUiKit.CYAN);
        NexusUiKit.drawHeaderBar(g, x, y, imageWidth, 21, NexusUiKit.CYAN);

        // Tactical terrain-aware radar scope
        int cx = x + 78;
        int cy = y + 104;
        int scopeR = 60;
        g.fill(cx - scopeR, cy - scopeR, cx + scopeR, cy + scopeR, 0xFF060E15);

        Minecraft mc = Minecraft.getInstance();
        BlockPos rp = menu.getRadarPos();
        int scanR = menu.getScanRadius();

        if (mc.level != null) {
            int cell = 4;
            int gridSize = (scopeR * 2) / cell;
            ResourceLocation dim = mc.level.dimension().location();
            long now = System.currentTimeMillis();
            if (cachedTerrainColors == null
                    || !rp.equals(cachedRadarPos)
                    || scanR != cachedScanRadius
                    || !dim.equals(cachedDim)
                    || now - lastTerrainScanTime > 5000L) {
                cachedTerrainColors = new int[gridSize * gridSize];
                cachedRadarPos = rp.immutable();
                cachedScanRadius = scanR;
                cachedDim = dim;
                lastTerrainScanTime = now;

                int baseY = rp.getY();
                BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
                int idx = 0;
                for (int dy = -scopeR; dy < scopeR; dy += cell) {
                    for (int dx = -scopeR; dx < scopeR; dx += cell) {
                        int col = 0;
                        if (dx * dx + dy * dy <= scopeR * scopeR) {
                            int wx = rp.getX() + Math.round((float) dx / scopeR * scanR);
                            int wz = rp.getZ() + Math.round((float) dy / scopeR * scanR);
                            col = 0x330B2230;
                            mp.set(wx, baseY, wz);
                            if (mc.level.isLoaded(mp)) {
                                int surfY = mc.level.getHeight(Heightmap.Types.WORLD_SURFACE, wx, wz);
                                int diff = surfY - baseY;
                                if (surfY <= mc.level.getSeaLevel()) {
                                    col = 0x550C3866;
                                } else if (diff > 6) {
                                    col = 0x552E5B4E;
                                } else if (diff < -4) {
                                    col = 0x55122A28;
                                } else {
                                    col = 0x441B4238;
                                }
                            }
                        }
                        if (idx < cachedTerrainColors.length) {
                            cachedTerrainColors[idx++] = col;
                        }
                    }
                }
            }

            int idx = 0;
            for (int dy = -scopeR; dy < scopeR; dy += cell) {
                for (int dx = -scopeR; dx < scopeR; dx += cell) {
                    int col = (idx < cachedTerrainColors.length) ? cachedTerrainColors[idx++] : 0;
                    if (col != 0) {
                        g.fill(cx + dx, cy + dy, cx + dx + cell, cy + dy + cell, col);
                    }
                }
            }
        }

        g.renderOutline(cx - scopeR, cy - scopeR, scopeR * 2, scopeR * 2, NexusUiKit.BORDER_STEEL);
        g.renderOutline(cx - scopeR / 2, cy - scopeR / 2, scopeR, scopeR, NexusUiKit.withAlpha(NexusUiKit.CYAN, 65));
        g.hLine(cx - scopeR, cx + scopeR, cy, NexusUiKit.withAlpha(NexusUiKit.CYAN, 60));
        g.vLine(cx, cy - scopeR, cy + scopeR, NexusUiKit.withAlpha(NexusUiKit.CYAN, 60));
        NexusUiKit.drawCornerBrackets(g, cx - scopeR, cy - scopeR, scopeR * 2, scopeR * 2, 7, NexusUiKit.CYAN);

        // Sweep beam
        double angle = (System.currentTimeMillis() % 2800L) / 2800.0D * Math.PI * 2.0D;
        for (int step = 6; step <= scopeR - 2; step += 4) {
            int sx = cx + (int) Math.round(Math.cos(angle) * step);
            int sy = cy + (int) Math.round(Math.sin(angle) * step);
            g.fill(sx - 1, sy - 1, sx + 1, sy + 1, NexusUiKit.withAlpha(NexusUiKit.OK, 150));
        }

        // Right-side target list panel
        NexusUiKit.drawSubPanelWithBrackets(g, x + 154, y + 28, 194, 102, NexusUiKit.BORDER_STEEL, NexusUiKit.CYAN);

        if (mc.level != null && scanR > 0) {
            refreshBlipCache(mc, rp, scanR, menu.getFilterMode());
            for (RadarBlip b : cachedBlips) {
                double dx = (b.x() - (rp.getX() + 0.5)) / scanR;
                double dz = (b.z() - (rp.getZ() + 0.5)) / scanR;
                if (dx * dx + dz * dz > 1.0) continue;
                int bx = cx + (int) Math.round(dx * (scopeR - 4));
                int by = cy + (int) Math.round(dz * (scopeR - 4));
                int col = b.isPlayer() ? NexusUiKit.CYAN : NexusUiKit.ALERT;
                g.fill(bx - 2, by - 2, bx + 2, by + 2, col);
            }
        }

        // POI directional edge marker
        if (menu.getPoiType() > 0) {
            double pdx = menu.getPoiX() - rp.getX();
            double pdz = menu.getPoiZ() - rp.getZ();
            double pLen = Math.hypot(pdx, pdz);
            if (pLen > 1.0) {
                int px = cx + (int) Math.round((pdx / pLen) * (scopeR - 5));
                int py = cy + (int) Math.round((pdz / pLen) * (scopeR - 5));
                g.fill(px - 2, py - 2, px + 3, py + 3, NexusUiKit.AMBER);
            }
        }

        g.fill(cx - 2, cy - 2, cx + 2, cy + 2, 0xFFFFFFFF);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        renderTooltip(g, mouseX, mouseY);
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        g.drawString(font, title, 12, 7, NexusUiKit.CYAN, false);
        Component linkComp = Component.translatable(menu.isCoreLinked()
                ? "gui.basenexus.radar.core_linked" : "gui.basenexus.radar.core_unlinked");
        g.drawString(font, linkComp, imageWidth - font.width(linkComp) - 10, 7,
                menu.isCoreLinked() ? NexusUiKit.OK : NexusUiKit.ALERT, false);

        Component waveComp;
        if (menu.getWaveDirIndex() >= 0 && menu.getWaveDirIndex() < 8) {
            waveComp = Component.translatable("gui.basenexus.radar.wave_incoming",
                    Component.translatable(COMPASS_KEYS[menu.getWaveDirIndex()]),
                    menu.getWaveEtaSec(), menu.getSporeCount());
        } else {
            waveComp = Component.translatable("gui.basenexus.radar.wave_none");
        }
        g.drawString(font, Component.translatable("gui.basenexus.radar.radius_line", menu.getScanRadius(), waveComp),
                12, 26, NexusUiKit.TEXT_SECONDARY, false);

        g.drawString(font, Component.translatable("gui.basenexus.radar.targets_header"), 160, 33, NexusUiKit.CYAN, false);
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null) {
            refreshBlipCache(mc, menu.getRadarPos(), menu.getScanRadius(), menu.getFilterMode());
            int rowY = 47;
            for (int i = 0; i < Math.min(6, cachedBlips.size()); i++) {
                RadarBlip b = cachedBlips.get(i);
                int dist = (int) Math.round(Math.sqrt(b.distSq()));
                int col = b.isPlayer() ? NexusUiKit.CYAN : NexusUiKit.ALERT;
                g.drawString(font, b.name() + " [" + b.blockX() + "," + b.blockZ() + "] " + dist + "m", 160, rowY, col, false);
                rowY += 13;
            }
            if (cachedBlips.isEmpty()) {
                g.drawString(font, Component.translatable("gui.basenexus.radar.sector_clear"), 160, 56, NexusUiKit.OK, false);
            }
        }

        g.drawString(font, Component.translatable("gui.basenexus.radar.stats",
                menu.getHostileCount(), menu.getNearestHostileDist(),
                menu.getIntruderPlayers(), menu.getAllyCount()), 12, 184, NexusUiKit.TEXT_PRIMARY, false);

        if (menu.getPoiType() > 0) {
            Component poiLabel = Component.translatable(menu.getPoiType() == 1
                    ? "gui.basenexus.radar.poi_stash" : "gui.basenexus.radar.poi_relic");
            int poiDist = (int) Math.round(Math.hypot(menu.getPoiX() - menu.getRadarPos().getX(), menu.getPoiZ() - menu.getRadarPos().getZ()));
            g.drawString(font, Component.translatable("gui.basenexus.radar.poi_found",
                    poiLabel, menu.getPoiX(), menu.getPoiZ(), poiDist), 12, 199, NexusUiKit.AMBER, false);
        } else {
            g.drawString(font, Component.translatable("gui.basenexus.radar.poi_hint"), 12, 199, NexusUiKit.TEXT_DIM, false);
        }
        g.drawString(font, Component.translatable("gui.basenexus.radar.autodrone_hint"), 12, 213, NexusUiKit.TEXT_SECONDARY, false);
    }
}
