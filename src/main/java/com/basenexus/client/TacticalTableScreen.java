package com.basenexus.client;

import com.basenexus.block.*;
import com.basenexus.compat.ModIntegrations;
import com.basenexus.menu.TacticalTableMenu;
import com.basenexus.network.NexusPackets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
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
    private Button btnGridMap;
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
        addRenderableWidget(Button.builder(Component.literal("Сфера"),
                b -> sendAction(1)).bounds(lx, topPos + 64, 68, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Куб"),
                b -> sendAction(2)).bounds(lx + 72, topPos + 64, 68, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Контур"),
                b -> sendAction(3)).bounds(lx + 144, topPos + 64, 68, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Стелс"),
                b -> sendAction(4)).bounds(lx + 216, topPos + 64, 66, 20).build());

        // Row 2: Gate fleet control
        addRenderableWidget(Button.builder(Component.literal("§aОткрыть шлюзы"),
                b -> sendAction(5)).bounds(lx, topPos + 106, 92, 20).build());
        addRenderableWidget(Button.builder(Component.literal("§eЗакрыть шлюзы"),
                b -> sendAction(6)).bounds(lx + 96, topPos + 106, 92, 20).build());
        addRenderableWidget(Button.builder(Component.literal("§cБлокировать"),
                b -> sendAction(7)).bounds(lx + 192, topPos + 106, 90, 20).build());

        // Row 3: Perimeter abilities
        addRenderableWidget(Button.builder(Component.literal("§6Овердрайв"),
                b -> sendAction(8)).bounds(lx, topPos + 148, 92, 20).build());
        addRenderableWidget(Button.builder(Component.literal("§bАварийный купол"),
                b -> sendAction(9)).bounds(lx + 96, topPos + 148, 92, 20).build());
        addRenderableWidget(Button.builder(Component.literal("§fЩит Вкл/Выкл"),
                b -> sendAction(10)).bounds(lx + 192, topPos + 148, 90, 20).build());

        // Row 4: Overwatch Drone Operator
        addRenderableWidget(Button.builder(Component.translatable("gui.basenexus.tactical.overwatch"),
                b -> sendAction(11)).bounds(lx, topPos + 194, 282, 20).build());

        btnGridMap = addRenderableWidget(Button.builder(Component.translatable("gui.basenexus.grid_map.toggle"),
                b -> {
                    gridMapOpen = !gridMapOpen;
                    if (gridMapOpen) refreshGridData();
                }).bounds(leftPos + imageWidth - 94, topPos + 6, 84, 16).build());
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
        g.fill(x, y, x + imageWidth, y + imageHeight, 0xEE0A131C);
        g.renderOutline(x, y, imageWidth, imageHeight, 0xFF00E5FF);
        g.fill(x + 10, y + 26, x + imageWidth - 10, y + 48, 0xFF071018);

        if (gridMapOpen) {
            int px = Math.min(x + imageWidth + 6, this.width - 158);
            int py = y;
            g.fill(px, py, px + 152, py + 190, 0xEE0A131C);
            g.renderOutline(px, py, 152, 190, 0xFF00E5FF);
            drawThreatGridMap(g, px + 8, py + 22, 136, 136, cachedGrid,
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
        g.drawString(font, title, 14, 10, 0x00E5FF, false);
        if (menu.isCoreLinked()) {
            int pct = Math.round(100.0F * menu.getShieldHp() / menu.getMaxShieldHp());
            g.drawString(font, "§a● Ядро T" + menu.getTier() + "  §fЩит: §b" + pct + "%  §fРадиус: §a" + menu.getRadius() + "м  §e" + menu.getEnergy() + " FE", 14, 33, 0xFFFFFF, false);
        } else {
            g.drawString(font, "§c● Ядро не найдено в радиусе действия", 14, 33, 0xFF5555, false);
        }

        String shapeName = switch (menu.getShapeMode()) {
            case 1 -> "Куб";
            case 2 -> "Контур";
            default -> "Сфера";
        };
        g.drawString(font, "§7Режим купола: §b" + shapeName + (menu.isStealth() ? " §7(Стелс)" : ""), 14, 52, 0xAACCFF, false);
        g.drawString(font, "§7Управление шлюзами периметра (найдено: §e" + menu.getGateCount() + "§7):", 14, 94, 0xAACCFF, false);
        g.drawString(font, "§7Тактические протоколы защиты:", 14, 136, 0xAACCFF, false);
        g.drawString(font, "§7Щит: " + (menu.isShieldActive() ? "§aАКТИВЕН" : "§cВЫКЛ")
                + "   §7Авар. купол: " + (menu.isMiniDomeActive() ? "§6АКТИВЕН" : "§8ВЫКЛ"), 14, 182, 0xFFFFFF, false);

        if (gridMapOpen) {
            int rx = Math.min(leftPos + imageWidth + 6, this.width - 158) - leftPos;
            g.drawString(font, Component.translatable("gui.basenexus.grid_map.title"), rx + 8, 8, 0x00E5FF, false);
            g.drawString(font, "§a■§7Сеть §c■§7Откл §d■§7Миц", rx + 8, 163, 0xCCCCCC, false);
            g.drawString(font, "§e■§7Аванп §4■§7Орда/Враг", rx + 8, 174, 0xCCCCCC, false);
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
                                ? 0xFFFF33FF
                                : (cable.getEnergyStorage().getEnergyStored() > 0
                                || PowerPylonBlockEntity.findReachableCore(level, pos) != null
                                ? 0xFF00E5AA : 0xFFFF4444);
                        nodes.add(new GridPoint(dx, dz, col));
                    } else if (be instanceof OutpostNodeBlockEntity node) {
                        nodes.add(new GridPoint(dx, dz, node.isActive() ? 0xFFFFDD33 : 0xFFFF4444));
                    } else if (be instanceof ShieldGateBlockEntity gate) {
                        boolean linked = center.equals(gate.getCorePos());
                        nodes.add(new GridPoint(dx, dz, linked ? 0xFF33FF88 : 0xFFFF4444));
                    } else if (isGridStructure(be)) {
                        boolean powered = getStructureEnergy(be) > 0
                                || PowerPylonBlockEntity.findReachableCore(level, pos) != null;
                        nodes.add(new GridPoint(dx, dz, powered ? 0xFF33FF88 : 0xFFFF4444));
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
        g.fill(rx, ry, rx + rw, ry + rh, 0xFF07111A);
        g.renderOutline(rx, ry, rw, rh, 0xFF206888);

        int cx = rx + rw / 2;
        int cy = ry + rh / 2;
        g.fill(cx, ry + 2, cx + 1, ry + rh - 2, 0x332080A0);
        g.fill(rx + 2, cy, rx + rw - 2, cy + 1, 0x332080A0);

        int maxRange = Math.max(24, grid.range());
        float scale = (rw * 0.46F) / maxRange;

        if (coreLinked && coreRadius > 0) {
            int shieldPx = Math.max(6, Math.min(rw / 2 - 3, Math.round(coreRadius * scale)));
            int domeCol = shieldActive ? 0x9900E5FF : 0x55FF4444;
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
            int col = tc.bio() ? 0xFFFF55CC : 0xFFFF3333;
            if (tc.count() >= 3) {
                g.renderOutline(bx - 2, by - 2, 5, 5, tc.bio() ? 0xCCFF6622 : 0xCCFF3333);
            }
            g.fill(bx - 1, by - 1, bx + 2, by + 2, col);
        }

        for (NexusPackets.RadarBlip b : serverBlips) {
            if (b.kind() == 2 || b.kind() == 3) {
                int bx = Math.max(rx + 3, Math.min(rx + rw - 4, cx + Math.round(b.dx() * scale)));
                int by = Math.max(ry + 3, Math.min(ry + rh - 4, cy + Math.round(b.dz() * scale)));
                g.fill(bx - 1, by - 1, bx + 2, by + 2, b.kind() == 3 ? 0xFFFF44FF : 0xFFFF4444);
            }
        }

        // Core center marker
        g.fill(cx - 2, cy - 2, cx + 3, cy + 3, 0xFF00FFFF);
    }
}
