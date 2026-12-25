package com.basenexus.client;

import com.basenexus.compat.ModIntegrations;
import com.basenexus.menu.RadarMenu;
import com.basenexus.network.NexusPackets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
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
    private static final String[] COMPASS = {"С", "С-В", "В", "Ю-В", "Ю", "Ю-З", "З", "С-З"};
    private Button filterBtn;
    private Button sirenBtn;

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
        filterBtn = addRenderableWidget(Button.builder(Component.literal("Фильтр: Все"),
                b -> PacketDistributor.sendToServer(new NexusPackets.RadarActionPayload(menu.getRadarPos(), 1)))
                .bounds(rx, topPos + 136, 94, 18).build());
        sirenBtn = addRenderableWidget(Button.builder(Component.literal("Сирена: ВКЛ"),
                b -> PacketDistributor.sendToServer(new NexusPackets.RadarActionPayload(menu.getRadarPos(), 2)))
                .bounds(rx + 98, topPos + 136, 94, 18).build());
        addRenderableWidget(Button.builder(Component.literal("§bПодсвет (500)"),
                b -> PacketDistributor.sendToServer(new NexusPackets.RadarActionPayload(menu.getRadarPos(), 3)))
                .bounds(rx, topPos + 158, 94, 18).build());
        addRenderableWidget(Button.builder(Component.literal("§eСигнал (300)"),
                b -> PacketDistributor.sendToServer(new NexusPackets.RadarActionPayload(menu.getRadarPos(), 4)))
                .bounds(rx + 98, topPos + 158, 94, 18).build());
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        if (filterBtn != null) {
            String mode = switch (menu.getFilterMode()) {
                case 1 -> "Игроки";
                case 2 -> "Враги";
                default -> "Все";
            };
            filterBtn.setMessage(Component.literal("Фильтр: " + mode));
        }
        if (sirenBtn != null) {
            sirenBtn.setMessage(Component.literal(menu.isSirenEnabled() ? "Сирена: §aВКЛ" : "Сирена: §cВЫКЛ"));
        }
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        int x = leftPos;
        int y = topPos;
        g.fill(x, y, x + imageWidth, y + imageHeight, 0xEE0A1219);
        g.renderOutline(x, y, imageWidth, imageHeight, 0xFF00E5FF);

        // Tactical terrain-aware radar scope
        int cx = x + 78;
        int cy = y + 102;
        int scopeR = 60;
        g.fill(cx - scopeR, cy - scopeR, cx + scopeR, cy + scopeR, 0xFF060E15);

        Minecraft mc = Minecraft.getInstance();
        BlockPos rp = menu.getRadarPos();
        int scanR = menu.getScanRadius();

        // Sample terrain height & water for live topographic radar map (4x4 px cells, cached)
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
                                    col = 0x550C3866; // Water
                                } else if (diff > 6) {
                                    col = 0x552E5B4E; // High ridge
                                } else if (diff < -4) {
                                    col = 0x55122A28; // Valley
                                } else {
                                    col = 0x441B4238; // Plains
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

        g.renderOutline(cx - scopeR, cy - scopeR, scopeR * 2, scopeR * 2, 0xFF1F6677);
        g.renderOutline(cx - scopeR / 2, cy - scopeR / 2, scopeR, scopeR, 0x551F6677);
        g.hLine(cx - scopeR, cx + scopeR, cy, 0x4400E5FF);
        g.vLine(cx, cy - scopeR, cy + scopeR, 0x4400E5FF);

        // Sweep beam
        double angle = (System.currentTimeMillis() % 2800L) / 2800.0D * Math.PI * 2.0D;
        for (int step = 6; step <= scopeR - 2; step += 4) {
            int sx = cx + (int) Math.round(Math.cos(angle) * step);
            int sy = cy + (int) Math.round(Math.sin(angle) * step);
            g.fill(sx - 1, sy - 1, sx + 1, sy + 1, 0x9900FFAA);
        }

        // Right-side target list panel
        g.fill(x + 154, y + 28, x + 348, y + 130, 0xFF071018);
        g.renderOutline(x + 154, y + 28, 194, 102, 0xFF1A4B5C);

        if (mc.level != null && scanR > 0) {
            refreshBlipCache(mc, rp, scanR, menu.getFilterMode());
            for (RadarBlip b : cachedBlips) {
                double dx = (b.x() - (rp.getX() + 0.5)) / scanR;
                double dz = (b.z() - (rp.getZ() + 0.5)) / scanR;
                if (dx * dx + dz * dz > 1.0) continue;
                int bx = cx + (int) Math.round(dx * (scopeR - 4));
                int by = cy + (int) Math.round(dz * (scopeR - 4));
                int col = b.isPlayer() ? 0xFF00E5FF : 0xFFFF3344;
                g.fill(bx - 2, by - 2, bx + 2, by + 2, col);
            }
        }

        // POI directional edge marker on radar scope
        if (menu.getPoiType() > 0) {
            double pdx = menu.getPoiX() - rp.getX();
            double pdz = menu.getPoiZ() - rp.getZ();
            double pLen = Math.hypot(pdx, pdz);
            if (pLen > 1.0) {
                int px = cx + (int) Math.round((pdx / pLen) * (scopeR - 5));
                int py = cy + (int) Math.round((pdz / pLen) * (scopeR - 5));
                g.fill(px - 2, py - 2, px + 3, py + 3, 0xFFFFCC22);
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
        g.drawString(font, title, 12, 10, 0x00E5FF, false);
        String waveText;
        if (menu.getWaveDirIndex() >= 0 && menu.getWaveDirIndex() < 8) {
            int eta = menu.getWaveEtaSec();
            waveText = "§eВолна: " + COMPASS[menu.getWaveDirIndex()]
                    + (eta > 0 ? " §7(ETA: §c" + eta + "с§7)" : "")
                    + (menu.getSporeCount() > 0 ? " §dSpore:" + menu.getSporeCount() : "");
        } else {
            waveText = "§aВолн нет";
        }
        g.drawString(font, "§7Радиус: §a" + menu.getScanRadius() + "м  " + waveText, 12, 24, 0x88CCDD, false);
        g.drawString(font, menu.isCoreLinked() ? "§a● Ядро подключено" : "§c● Ядро вне радиуса", 226, 10, 0xFFFFFF, false);

        g.drawString(font, "§bБлижайшие цели:", 160, 32, 0x00E5FF, false);
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null) {
            refreshBlipCache(mc, menu.getRadarPos(), menu.getScanRadius(), menu.getFilterMode());
            int rowY = 46;
            for (int i = 0; i < Math.min(6, cachedBlips.size()); i++) {
                RadarBlip b = cachedBlips.get(i);
                int dist = (int) Math.round(Math.sqrt(b.distSq()));
                String prefix = b.isPlayer() ? "§b" : "§c";
                g.drawString(font, prefix + b.name() + " §7[" + b.blockX() + "," + b.blockZ() + "] §e" + dist + "м", 160, rowY, 0xFFFFFF, false);
                rowY += 13;
            }
            if (cachedBlips.isEmpty()) {
                g.drawString(font, "§aСектор чист", 160, 52, 0x66FF99, false);
            }
        }

        g.drawString(font, "Враги: §c" + menu.getHostileCount()
                + (menu.getNearestHostileDist() > 0 ? " §7(ближ. " + menu.getNearestHostileDist() + "м)" : "")
                + "  §fНаруш.: §e" + menu.getIntruderPlayers()
                + "  §fСоюзн.: §b" + menu.getAllyCount(), 12, 184, 0xFFFFFF, false);

        if (menu.getPoiType() > 0) {
            String poiLabel = menu.getPoiType() == 1 ? "§eСхрон с чертежами" : "§dРедкие детали";
            int poiDist = (int) Math.round(Math.hypot(menu.getPoiX() - menu.getRadarPos().getX(), menu.getPoiZ() - menu.getRadarPos().getZ()));
            g.drawString(font, "§7Сигнал: " + poiLabel + " §f[" + menu.getPoiX() + ", " + menu.getPoiZ() + "] §7(" + poiDist + "м)", 12, 200, 0xFFFFFF, false);
        } else {
            g.drawString(font, "§7Сигнал POI (500-1500м): нажмите «Сигнал»", 12, 200, 0x8899AA, false);
        }
        g.drawString(font, "§7Авто-дроны активны при HP < 30%", 12, 214, 0x66BBCC, false);
    }
}
