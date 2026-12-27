package com.basenexus.client;

import com.basenexus.block.*;
import com.basenexus.client.ui.NexusUiKit;
import com.basenexus.client.ui.NexusUiKit.TacticalButton;
import com.basenexus.compat.ModIntegrations;
import com.basenexus.menu.TacticalTableMenu;
import com.basenexus.network.NexusPackets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class TacticalTableScreen extends AbstractContainerScreen<TacticalTableMenu> {
    private boolean gridMapOpen = false;
    private TacticalButton btnGridMap;
    private ThreatGridData cachedGrid = new ThreatGridData(BlockPos.ZERO, 64, List.of(), List.of());
    private int gridScanCooldown = 0;

    public TacticalTableScreen(TacticalTableMenu menu, Inventory inv, Component title) {
        super(menu, inv, title);
        this.imageWidth = 310;
        this.imageHeight = 225;
    }

    @Override
    protected void init() {
        super.init();
        int lx = leftPos + 14;
        // Row 1: Shield shape modes
        addRenderableWidget(NexusUiKit.button(lx, topPos + 64, 68, 20,
                Component.translatable("gui.basenexus.tactical.shape_sphere"), b -> sendAction(1), NexusUiKit.CYAN));
        addRenderableWidget(NexusUiKit.button(lx + 72, topPos + 64, 68, 20,
                Component.translatable("gui.basenexus.tactical.shape_cube"), b -> sendAction(2), NexusUiKit.CYAN));
        addRenderableWidget(NexusUiKit.button(lx + 144, topPos + 64, 68, 20,
                Component.translatable("gui.basenexus.tactical.shape_contour"), b -> sendAction(3), NexusUiKit.CYAN));
        addRenderableWidget(NexusUiKit.button(lx + 216, topPos + 64, 66, 20,
                Component.translatable("gui.basenexus.tactical.stealth"), b -> sendAction(4), NexusUiKit.OK));

        // Row 2: Gate fleet control
        addRenderableWidget(NexusUiKit.button(lx, topPos + 106, 92, 20,
                Component.translatable("gui.basenexus.tactical.gates_open"), b -> sendAction(5), NexusUiKit.OK));
        addRenderableWidget(NexusUiKit.button(lx + 96, topPos + 106, 92, 20,
                Component.translatable("gui.basenexus.tactical.gates_close"), b -> sendAction(6), NexusUiKit.AMBER));
        addRenderableWidget(NexusUiKit.button(lx + 192, topPos + 106, 90, 20,
                Component.translatable("gui.basenexus.tactical.gates_lock"), b -> sendAction(7), NexusUiKit.ALERT));

        // Row 3: Perimeter abilities
        addRenderableWidget(NexusUiKit.button(lx, topPos + 148, 92, 20,
                Component.translatable("gui.basenexus.tactical.overdrive"), b -> sendAction(8), NexusUiKit.AMBER));
        addRenderableWidget(NexusUiKit.button(lx + 96, topPos + 148, 92, 20,
                Component.translatable("gui.basenexus.tactical.mini_dome"), b -> sendAction(9), NexusUiKit.CYAN));
        addRenderableWidget(NexusUiKit.button(lx + 192, topPos + 148, 90, 20,
                Component.translatable("gui.basenexus.tactical.shield_toggle"), b -> sendAction(10), NexusUiKit.CYAN));

        // Row 4: Overwatch Drone Operator + Turret Priority + Proto-Core Recon
        addRenderableWidget(NexusUiKit.button(lx, topPos + 194, 108, 20,
                Component.translatable("gui.basenexus.tactical.overwatch"), b -> sendAction(11), NexusUiKit.CYAN));
        addRenderableWidget(NexusUiKit.button(lx + 112, topPos + 194, 86, 20,
                Component.translatable("gui.basenexus.tactical.turrets"), b -> sendAction(12), NexusUiKit.AMBER));
        addRenderableWidget(NexusUiKit.button(lx + 202, topPos + 194, 80, 20,
                Component.translatable("gui.basenexus.tactical.recon"), b -> sendAction(13), NexusUiKit.BIO));

        btnGridMap = addRenderableWidget(NexusUiKit.button(leftPos + imageWidth - 94, topPos + 5, 84, 16,
                Component.translatable("gui.basenexus.grid_map.toggle"), b -> {
                    gridMapOpen = !gridMapOpen;
                    if (gridMapOpen) refreshGridData();
                    btnGridMap.setSelected(gridMapOpen);
                }, NexusUiKit.CYAN));
        btnGridMap.setSelected(gridMapOpen);
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        if (gridMapOpen) {
            if (gridScanCooldown <= 0) {
                refreshGridData();
                gridScanCooldown = 10;
            } else {
                gridScanCooldown--;
            }
        }
    }

    private void refreshGridData() {
        Level level = Minecraft.getInstance().level;
        if (level == null) return;
        BaseCoreBlockEntity core = BaseCoreRegistry.findNearestCore(level, menu.getTablePos(), 96.0D);
        BlockPos center = core != null ? core.getBlockPos() : menu.getTablePos();
        int range = Math.max(48, Math.max(menu.getRadius() + 24, 72));
        cachedGrid = scanThreatGrid(level, center, range);
    }

    private void sendAction(int id) {
        PacketDistributor.sendToServer(new NexusPackets.TacticalActionPayload(menu.getTablePos(), id));
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        int x = leftPos;
        int y = topPos;
        int accent = menu.isCoreLinked() ? (menu.isShieldActive() ? NexusUiKit.CYAN : NexusUiKit.AMBER) : NexusUiKit.ALERT;
        NexusUiKit.drawPanel(g, x, y, imageWidth, imageHeight, accent);
        NexusUiKit.drawHeaderBar(g, x, y, imageWidth, 22, accent);
        NexusUiKit.drawSubPanel(g, x + 10, y + 27, imageWidth - 20, 21, NexusUiKit.BORDER_STEEL);

        if (menu.isCoreLinked()) {
            // Subtle segmented shield gauge behind status bar
            NexusUiKit.drawSegmentedGauge(g, font, x + 10, y + 27, imageWidth - 20, 21,
                    menu.getShieldHp(), Math.max(1, menu.getMaxShieldHp()), 24,
                    menu.isShieldActive() ? NexusUiKit.withAlpha(NexusUiKit.CYAN, 90) : NexusUiKit.withAlpha(NexusUiKit.ALERT, 70),
                    "", "");
        }

        if (gridMapOpen) {
            int px = Math.min(x + imageWidth + 6, this.width - 158);
            int py = y;
            NexusUiKit.drawPanel(g, px, py, 152, 190, NexusUiKit.CYAN, false);
            NexusUiKit.drawHeaderBar(g, px, py, 152, 18, NexusUiKit.CYAN);
            drawThreatGridMap(g, px + 8, py + 23, 136, 136, cachedGrid,
                    menu.isCoreLinked(), menu.getRadius(), menu.getShapeMode(), menu.isShieldActive(), List.of());
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        renderTooltip(g, mouseX, mouseY);
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        g.drawString(font, title, 14, 8, NexusUiKit.CYAN, false);
        if (menu.isCoreLinked()) {
            int pct = Math.round(100.0F * menu.getShieldHp() / Math.max(1, menu.getMaxShieldHp()));
            g.drawString(font, Component.translatable("gui.basenexus.tactical.core_status",
                    menu.getTier(), pct, menu.getRadius(), menu.getEnergy()), 14, 34, NexusUiKit.TEXT_PRIMARY, false);
        } else {
            g.drawString(font, Component.translatable("gui.basenexus.tactical.no_core"), 14, 34, NexusUiKit.ALERT, false);
        }

        Component shapeName = Component.translatable(switch (menu.getShapeMode()) {
            case 1 -> "gui.basenexus.tactical.shape_cube";
            case 2 -> "gui.basenexus.tactical.shape_contour";
            default -> "gui.basenexus.tactical.shape_sphere";
        });
        Component stealthTag = menu.isStealth()
                ? Component.translatable("gui.basenexus.tactical.stealth_tag")
                : Component.empty();
        g.drawString(font, Component.translatable("gui.basenexus.tactical.dome_mode", shapeName, stealthTag), 14, 52, NexusUiKit.TEXT_SECONDARY, false);
        g.drawString(font, Component.translatable("gui.basenexus.tactical.gates_header", menu.getGateCount()), 14, 94, NexusUiKit.TEXT_SECONDARY, false);
        g.drawString(font, Component.translatable("gui.basenexus.tactical.protocols_header"), 14, 136, NexusUiKit.TEXT_SECONDARY, false);
        Component shieldState = Component.translatable(menu.isShieldActive()
                ? "gui.basenexus.tactical.state_on" : "gui.basenexus.tactical.state_off");
        Component domeState = Component.translatable(menu.isMiniDomeActive()
                ? "gui.basenexus.tactical.state_on_amber" : "gui.basenexus.tactical.state_off_dim");
        g.drawString(font, Component.translatable("gui.basenexus.tactical.status_footer", shieldState, domeState), 14, 181, NexusUiKit.TEXT_PRIMARY, false);

        if (gridMapOpen) {
            int rx = Math.min(leftPos + imageWidth + 6, this.width - 158) - leftPos;
            g.drawString(font, Component.translatable("gui.basenexus.grid_map.title"), rx + 10, 6, NexusUiKit.CYAN, false);
            g.drawString(font, Component.translatable("gui.basenexus.grid_map.legend1"), rx + 8, 163, NexusUiKit.TEXT_SECONDARY, false);
            g.drawString(font, Component.translatable("gui.basenexus.grid_map.legend2"), rx + 8, 174, NexusUiKit.TEXT_SECONDARY, false);
        }
    }

    public record GridPoint(int dx, int dz, int color) {}

    public record ThreatCluster(int dx, int dz, int count, boolean bio) {}

    public record ThreatGridData(BlockPos center, int range, List<GridPoint> nodes, List<ThreatCluster> threats) {}

    public static ThreatGridData scanThreatGrid(Level level, BlockPos center, int range) {
        List<GridPoint> nodes = new ArrayList<>();
        int minCx = (center.getX() - range) >> 4;
        int maxCx = (center.getX() + range) >> 4;
        int minCz = (center.getZ() - range) >> 4;
        int maxCz = (center.getZ() + range) >> 4;
        long rangeSq = (long) range * range;

        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    BlockPos pos = be.getBlockPos();
                    if (pos.equals(center) || pos.distSqr(center) > rangeSq) continue;
                    int dx = pos.getX() - center.getX();
                    int dz = pos.getZ() - center.getZ();

                    if (be instanceof EnergyCableBlockEntity cable) {
                        int col = cable.isMyceliumInfected()
                                ? NexusUiKit.BIO
                                : (cable.getEnergyStorage().getEnergyStored() > 0
                                || PowerPylonBlockEntity.findReachableCore(level, pos) != null
                                ? NexusUiKit.OK : NexusUiKit.ALERT);
                        nodes.add(new GridPoint(dx, dz, col));
                    } else if (be instanceof OutpostNodeBlockEntity node) {
                        nodes.add(new GridPoint(dx, dz, node.isActive() ? NexusUiKit.AMBER : NexusUiKit.ALERT));
                    } else if (be instanceof ShieldGateBlockEntity gate) {
                        boolean linked = center.equals(gate.getCorePos());
                        nodes.add(new GridPoint(dx, dz, linked ? NexusUiKit.OK : NexusUiKit.ALERT));
                    } else if (isGridStructure(be)) {
                        boolean powered = getStructureEnergy(be) > 0
                                || PowerPylonBlockEntity.findReachableCore(level, pos) != null;
                        nodes.add(new GridPoint(dx, dz, powered ? NexusUiKit.OK : NexusUiKit.ALERT));
                    }
                }
            }
        }

        // Hostile / Spore / Horde clustering (8x8 block cells)
        Map<Long, int[]> cellCounts = new HashMap<>();
        List<Mob> mobs = level.getEntitiesOfClass(Mob.class, new AABB(center).inflate(range), ModIntegrations::isHostileThreat);
        for (Mob m : mobs) {
            int dx = (int) Math.round(m.getX() - (center.getX() + 0.5D));
            int dz = (int) Math.round(m.getZ() - (center.getZ() + 0.5D));
            int cellX = Math.floorDiv(dx, 8);
            int cellZ = Math.floorDiv(dz, 8);
            long key = (((long) cellX) << 32) | (cellZ & 0xFFFFFFFFL);
            int[] acc = cellCounts.computeIfAbsent(key, k -> new int[4]);
            acc[0] += dx;
            acc[1] += dz;
            acc[2] += 1;
            if (ModIntegrations.isSporeEntity(m) || ModIntegrations.isHordeEntity(m)) {
                acc[3] = 1;
            }
        }
        List<ThreatCluster> threats = new ArrayList<>(cellCounts.size());
        for (int[] acc : cellCounts.values()) {
            int cnt = acc[2];
            threats.add(new ThreatCluster(acc[0] / cnt, acc[1] / cnt, cnt, acc[3] != 0));
        }
        return new ThreatGridData(center, range, nodes, threats);
    }

    private static boolean isGridStructure(BlockEntity be) {
        return be instanceof PowerPylonBlockEntity
                || be instanceof PowerRelayPoleBlockEntity
                || be instanceof EnergyCollectorBlockEntity
                || be instanceof NexusCapacitorBlockEntity
                || be instanceof RelicGeneratorBlockEntity
                || be instanceof DroneHangarBlockEntity
                || be instanceof SensorRadarBlockEntity
                || be instanceof HoloTacticalTableBlockEntity
                || be instanceof ControlTerminalBlockEntity
                || be instanceof DecontaminationChamberBlockEntity
                || be instanceof SporeVivariumBlockEntity
                || be instanceof CoreCoolingUnitBlockEntity
                || be instanceof DieselAtsControllerBlockEntity
                || be instanceof PrototypeAssemblyBenchBlockEntity
                || be instanceof SkyGateControllerBlockEntity
                || be instanceof SupplyDepotBlockEntity
                || be instanceof TelemetryMonitorBlockEntity
                || be instanceof DecoyBeaconBlockEntity;
    }

    private static int getStructureEnergy(BlockEntity be) {
        if (be instanceof PowerPylonBlockEntity p) return p.getEnergyStorage().getEnergyStored();
        if (be instanceof PowerRelayPoleBlockEntity p) return p.getEnergyStorage().getEnergyStored();
        if (be instanceof EnergyCollectorBlockEntity p) return p.getEnergyStorage().getEnergyStored();
        if (be instanceof NexusCapacitorBlockEntity p) return p.getEnergyStorage().getEnergyStored();
        if (be instanceof RelicGeneratorBlockEntity p) return p.getEnergyStorage().getEnergyStored();
        if (be instanceof DroneHangarBlockEntity p) return p.getEnergyStorage().getEnergyStored();
        if (be instanceof SensorRadarBlockEntity p) return p.getEnergyStorage().getEnergyStored();
        if (be instanceof DecontaminationChamberBlockEntity p) return p.getEnergyStorage().getEnergyStored();
        if (be instanceof SporeVivariumBlockEntity p) return p.getEnergyStorage().getEnergyStored();
        if (be instanceof PrototypeAssemblyBenchBlockEntity p) return p.getEnergyStorage().getEnergyStored();
        if (be instanceof SupplyDepotBlockEntity p) return p.getEnergyStorage().getEnergyStored();
        if (be instanceof TelemetryMonitorBlockEntity p) return p.getEnergyStorage().getEnergyStored();
        if (be instanceof DecoyBeaconBlockEntity p) return p.getEnergyStorage().getEnergyStored();
        return 0;
    }

    public static void drawThreatGridMap(GuiGraphics g, int rx, int ry, int rw, int rh,
                                         ThreatGridData grid, boolean coreLinked, int coreRadius,
                                         int shapeMode, boolean shieldActive,
                                         List<NexusPackets.RadarBlip> serverBlips) {
        g.fill(rx, ry, rx + rw, ry + rh, 0xFF060E16);
        g.renderOutline(rx, ry, rw, rh, NexusUiKit.BORDER_STEEL);

        int cx = rx + rw / 2;
        int cy = ry + rh / 2;
        g.fill(cx, ry + 2, cx + 1, ry + rh - 2, NexusUiKit.withAlpha(NexusUiKit.CYAN, 40));
        g.fill(rx + 2, cy, rx + rw - 2, cy + 1, NexusUiKit.withAlpha(NexusUiKit.CYAN, 40));

        int maxRange = Math.max(24, grid.range());
        float scale = (Math.min(rw, rh) * 0.46F) / maxRange;

        if (coreLinked && coreRadius > 0) {
            int shieldPx = Math.max(6, Math.min(Math.min(rw, rh) / 2 - 3, Math.round(coreRadius * scale)));
            int domeCol = shieldActive ? NexusUiKit.withAlpha(NexusUiKit.CYAN, 170) : NexusUiKit.withAlpha(NexusUiKit.ALERT, 120);
            if (shapeMode == 1) {
                g.renderOutline(cx - shieldPx, cy - shieldPx, shieldPx * 2, shieldPx * 2, domeCol);
            } else {
                for (int deg = 0; deg < 360; deg += 8) {
                    double rad = Math.toRadians(deg);
                    int px = cx + (int) Math.round(Math.cos(rad) * shieldPx);
                    int py = cy + (int) Math.round(Math.sin(rad) * shieldPx);
                    g.fill(px, py, px + 1, py + 1, domeCol);
                }
            }
        }

        for (GridPoint pt : grid.nodes()) {
            int bx = Math.max(rx + 2, Math.min(rx + rw - 3, cx + Math.round(pt.dx() * scale)));
            int by = Math.max(ry + 2, Math.min(ry + rh - 3, cy + Math.round(pt.dz() * scale)));
            g.fill(bx, by, bx + 2, by + 2, pt.color());
        }

        for (ThreatCluster tc : grid.threats()) {
            int bx = Math.max(rx + 3, Math.min(rx + rw - 4, cx + Math.round(tc.dx() * scale)));
            int by = Math.max(ry + 3, Math.min(ry + rh - 4, cy + Math.round(tc.dz() * scale)));
            int col = tc.bio() ? NexusUiKit.BIO : NexusUiKit.ALERT;
            if (tc.count() >= 3) {
                g.renderOutline(bx - 2, by - 2, 5, 5, NexusUiKit.withAlpha(col, 210));
            }
            g.fill(bx - 1, by - 1, bx + 2, by + 2, col);
        }

        for (NexusPackets.RadarBlip b : serverBlips) {
            if (b.kind() == 2 || b.kind() == 3) {
                int bx = Math.max(rx + 3, Math.min(rx + rw - 4, cx + Math.round(b.dx() * scale)));
                int by = Math.max(ry + 3, Math.min(ry + rh - 4, cy + Math.round(b.dz() * scale)));
                g.fill(bx - 1, by - 1, bx + 2, by + 2, b.kind() == 3 ? NexusUiKit.BIO : NexusUiKit.ALERT);
            }
        }

        // Core center marker
        g.fill(cx - 2, cy - 2, cx + 3, cy + 3, NexusUiKit.CYAN);
        NexusUiKit.drawCornerBrackets(g, rx, ry, rw, rh, 5, NexusUiKit.CYAN);
    }
}
