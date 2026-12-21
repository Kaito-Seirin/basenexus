package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.AutoCableRouter;
import com.basenexus.block.BaseCoreBlockEntity;
import com.basenexus.block.RtsBlueprints;
import com.basenexus.block.ShieldGateBlock;
import com.basenexus.block.ShieldShapeHelper;
import com.basenexus.compat.ModIntegrations;
import com.basenexus.network.NexusPackets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

import javax.annotation.Nullable;
import java.util.*;

/**
 * Тактический экран RTS-строителя BaseNexus v9.0 (отдельный Screen без JEI):
 * - Пресеты материалов (Дерево, Камень, Сланец, Железо, Броня) — НИКОГДА не берёт случайные блоки/Creative Motor из хотбара!
 * - 22 модульных чертежа по 5 категориям + ручной режим.
 * - Автопрокладка физических кабелей/столбов ЛЭП дронами (Подземный / Столбы / Выкл).
 * - Режим Upgrade-in-Place + живой чеклист ресурсов (Есть / Нужно) со Склада снабжения.
 */
public class RtsBuilderScreen extends Screen {
    public enum ManualTool {
        SINGLE("1 Блок"),
        WALL("Стена (drag)"),
        FLOOR("Пол (drag)");

        public final String label;
        ManualTool(String label) { this.label = label; }
        public boolean isDrag() { return this == WALL || this == FLOOR; }
    }

    private record DeviceSlot(Block block, ItemStack icon) {}

    private static final int TOP_BAR_H = 32;
    private static final int DOCK_H = 92;
    private static final int MAX_BATCH = 128;

    private static int cachedHaveWall = -1;
    private static int cachedNeedWall = 0;
    private static int cachedTotalNeed = 0;

    private static final List<ResourceLocation> cachedTurretIds = new ArrayList<>();
    private static final List<NexusPackets.TurretGunNetEntry> cachedGuns = new ArrayList<>();

    public static void updateMaterialStatus(NexusPackets.RtsMaterialStatusPayload payload) {
        cachedHaveWall = payload.haveWall();
        cachedNeedWall = payload.needWall();
        cachedTotalNeed = payload.totalNeed();
    }

    public static void updateTurretCatalog(NexusPackets.RtsTurretCatalogSyncPayload payload) {
        cachedTurretIds.clear();
        cachedTurretIds.addAll(payload.turretIds());
        cachedGuns.clear();
        cachedGuns.addAll(payload.guns());
        if (Minecraft.getInstance().screen instanceof RtsBuilderScreen s && s.activeTab == 6) {
            s.rebuildDockWidgets();
        }
    }

    @Nullable
    private final BlockPos corePos;
    private int activeTab = 1; // Default directly to Fortifications (blueprint mode!)
    private ManualTool manualTool = ManualTool.SINGLE;
    private int selectedBlueprintId = 0;
    private int selectedPresetIdx = RtsBlueprints.MaterialPreset.DEEPSLATE.ordinal();
    private int cableRouteMode = 0; // 0 = АВТО (AutoCableRouter.chooseSmartMode)
    private boolean upgradeInPlace = false;
    private int blueprintRot = 0;

    private final List<DeviceSlot> manualDevices = new ArrayList<>();
    private final List<DeviceSlot> nearCoreDevices = new ArrayList<>();
    private int selectedDeviceIdx = 0;
    private int selectedNearCoreIdx = 0;
    private boolean lastNearCoreTabVisible = false;
    private int selectedTurretIdx = 0;
    private int selectedGunIdx = 0;

    @Nullable
    private BlockPos hoverPos = null;
    @Nullable
    private BlockPos dragStartPos = null;
    private boolean dragging = false;
    private final List<BlockPos> previewBlocks = new ArrayList<>();
    private final List<RtsBlueprints.BlockEntry> previewEntries = new ArrayList<>();

    private int dockX, dockY, dockW, devStartX, devY;

    public RtsBuilderScreen(@Nullable BlockPos corePos) {
        super(Component.literal("BaseNexus RTS Builder"));
        this.corePos = corePos;
    }

    @Override
    public boolean isPauseScreen() { return false; }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {}

    @Override
    public void onClose() {
        RtsBuilderCameraHandler.exitRts();
        super.onClose();
    }

    @Override
    protected void init() {
        super.init();
        initManualDevices();
        rebuildDockWidgets();
        requestMaterialCheck();
    }

    private void initManualDevices() {
        manualDevices.clear();
        Item[] items = {
                BaseNexusMod.SHIELD_GATE_ITEM.get(),
                BaseNexusMod.KINETIC_TURRET_PEDESTAL_ITEM.get(),
                BaseNexusMod.UNDERGROUND_CABLE_ITEM.get(),
                BaseNexusMod.POWER_RELAY_POLE_ITEM.get(),
                BaseNexusMod.ENERGY_CABLE_ITEM.get(),
                BaseNexusMod.DRONE_HANGAR_ITEM.get(),
                BaseNexusMod.SUPPLY_DEPOT_ITEM.get(),
                BaseNexusMod.SENSOR_RADAR_ITEM.get(),
                BaseNexusMod.TELEMETRY_MONITOR_ITEM.get()
        };
        for (Item item : items) {
            if (item instanceof BlockItem bi) {
                manualDevices.add(new DeviceSlot(bi.getBlock(), new ItemStack(item)));
            }
        }
        nearCoreDevices.clear();
        BuiltInRegistries.BLOCK.getOptional(ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "core_cooling_unit"))
                .ifPresent(b -> {
                    Item it = b.asItem();
                    if (it != net.minecraft.world.item.Items.AIR) {
                        DeviceSlot slot = new DeviceSlot(b, new ItemStack(it));
                        manualDevices.add(slot);
                        nearCoreDevices.add(slot);
                    }
                });
    }

    private boolean hasUnlockedNearCoreModules() {
        if (nearCoreDevices.isEmpty() || corePos == null) return false;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return false;
        if (!(mc.level.getBlockEntity(corePos) instanceof BaseCoreBlockEntity core)) return false;
        if (core.isInoperable()) return false;
        return core.hasModule(com.basenexus.item.BaseModuleItem.ModuleType.CRYO);
    }

    private void rebuildDockWidgets() {
        clearWidgets();
        dockW = Math.min(this.width - 12, 650);
        dockX = (this.width - dockW) / 2;
        dockY = this.height - DOCK_H - 4;
        int gap = 3;

        boolean hasNearCoreTab = hasUnlockedNearCoreModules();
        lastNearCoreTabVisible = hasNearCoreTab;
        if (!hasNearCoreTab && activeTab == 7) {
            activeTab = 1;
        }

        // Row 1 (y+4): 7 Category Tabs (+ contextual Core Modules tab when unlocked)
        String[] baseTabNames = {"Ручной", "Оборона", "Турели", "Шлюзы", "База", "Коридоры", "TaCZ"};
        int totalTabs = hasNearCoreTab ? baseTabNames.length + 1 : baseTabNames.length;
        int tabW = (dockW - 12 - gap * (totalTabs - 1)) / totalTabs;
        for (int i = 0; i < totalTabs; i++) {
            final int ti = i;
            boolean sel = (activeTab == ti);
            Component label = (ti == 7)
                    ? Component.literal(sel ? "§b▶ " : "§a★ ").append(Component.translatable("basenexus.rts.tab.core_modules"))
                    : Component.literal((sel ? "§b▶ " : "§7") + baseTabNames[ti]);
            addRenderableWidget(Button.builder(label, b -> {
                activeTab = ti;
                dragging = false;
                dragStartPos = null;
                if (activeTab >= 1 && activeTab <= 5) {
                    var list = RtsBlueprints.byCategory(RtsBlueprints.Category.values()[activeTab - 1]);
                    if (!list.isEmpty()) selectedBlueprintId = list.get(0).id();
                } else if (activeTab == 6) {
                    requestTurretCatalog();
                } else if (activeTab == 7) {
                    selectedNearCoreIdx = 0;
                }
                rebuildDockWidgets();
                requestMaterialCheck();
            }).bounds(dockX + 6 + i * (tabW + gap), dockY + 4, tabW, 17).build());
        }

        // Row 2 (y+23): Blueprint, Manual Tool, or TaCZ Turret selector
        if (activeTab == 0) {
            ManualTool[] tools = ManualTool.values();
            int bw = (dockW - 12 - gap * (tools.length - 1)) / tools.length;
            for (int i = 0; i < tools.length; i++) {
                final ManualTool mt = tools[i];
                boolean sel = (manualTool == mt);
                addRenderableWidget(Button.builder(Component.literal((sel ? "§a● " : "§f") + mt.label), b -> {
                    manualTool = mt;
                    dragging = false;
                    dragStartPos = null;
                    rebuildDockWidgets();
                }).bounds(dockX + 6 + i * (bw + gap), dockY + 23, bw, 17).build());
            }
        } else if (activeTab == 6) {
            String tLabel = cachedTurretIds.isEmpty() ? "Нет турелей"
                    : cachedTurretIds.get(Math.floorMod(selectedTurretIdx, cachedTurretIds.size())).getPath();
            String gLabel = cachedGuns.isEmpty() ? "Нет оружия"
                    : cachedGuns.get(Math.floorMod(selectedGunIdx, cachedGuns.size())).displayName();
            if (gLabel.length() > 22) gLabel = gLabel.substring(0, 21) + "…";
            int halfW = (dockW - 92) / 2;
            addRenderableWidget(Button.builder(Component.literal("§bТурель: §f" + tLabel), b -> {
                if (!cachedTurretIds.isEmpty()) {
                    selectedTurretIdx = (selectedTurretIdx + 1) % cachedTurretIds.size();
                    rebuildDockWidgets();
                }
            }).bounds(dockX + 6, dockY + 23, halfW, 17).build());
            addRenderableWidget(Button.builder(Component.literal("§eПушка: §f" + gLabel), b -> {
                if (!cachedGuns.isEmpty()) {
                    selectedGunIdx = (selectedGunIdx + 1) % cachedGuns.size();
                    rebuildDockWidgets();
                }
            }).bounds(dockX + 8 + halfW, dockY + 23, halfW, 17).build());
            addRenderableWidget(Button.builder(Component.literal("§aОбнов."), b -> requestTurretCatalog())
                    .bounds(dockX + dockW - 76, dockY + 23, 70, 17).build());
        } else if (activeTab == 7) {
            int bw = (dockW - 12 - gap * Math.max(0, nearCoreDevices.size() - 1)) / Math.max(1, nearCoreDevices.size());
            for (int i = 0; i < nearCoreDevices.size(); i++) {
                final int idx = i;
                DeviceSlot ds = nearCoreDevices.get(i);
                boolean sel = (selectedNearCoreIdx == idx);
                addRenderableWidget(Button.builder(
                                Component.literal((sel ? "§a● " : "§f") + ds.icon().getHoverName().getString()),
                                b -> {
                                    selectedNearCoreIdx = idx;
                                    rebuildDockWidgets();
                                })
                        .bounds(dockX + 6 + i * (bw + gap), dockY + 23, bw, 17)
                        .tooltip(Tooltip.create(Component.translatable("basenexus.rts.near_core_only")))
                        .build());
            }
        } else {
            var bps = RtsBlueprints.byCategory(RtsBlueprints.Category.values()[activeTab - 1]);
            int bw = (dockW - 12 - gap * Math.max(0, bps.size() - 1)) / Math.max(1, bps.size());
            for (int i = 0; i < bps.size(); i++) {
                final RtsBlueprints.BlueprintDef def = bps.get(i);
                boolean sel = (selectedBlueprintId == def.id());
                addRenderableWidget(Button.builder(Component.literal((sel ? "§a● " : "§f") + def.label()), b -> {
                    selectedBlueprintId = def.id();
                    rebuildDockWidgets();
                    requestMaterialCheck();
                }).bounds(dockX + 6 + i * (bw + gap), dockY + 23, bw, 17)
                        .tooltip(Tooltip.create(Component.literal(def.hint())))
                        .build());
            }
        }

        // Row 3 (y+56): Left = 6 Material Preset buttons (or Nexus Devices in Manual SINGLE mode); Right = Cable + Upgrade + Clear + Drones + Exit
        devStartX = dockX + 6;
        devY = dockY + 62;

        if ((activeTab >= 1 && activeTab <= 5) || (activeTab == 0 && manualTool != ManualTool.SINGLE)) {
            RtsBlueprints.MaterialPreset[] presets = RtsBlueprints.MaterialPreset.values();
            int pBtnW = Math.min(50, (dockW - 320) / presets.length);
            for (int i = 0; i < presets.length; i++) {
                final int pi = i;
                boolean sel = (selectedPresetIdx == pi);
                RtsBlueprints.MaterialPreset p = presets[i];
                addRenderableWidget(Button.builder(Component.literal((sel ? "§b" : "§7") + p.label), b -> {
                    selectedPresetIdx = pi;
                    rebuildDockWidgets();
                    requestMaterialCheck();
                }).bounds(dockX + 6 + i * (pBtnW + 2), dockY + 63, pBtnW, 20)
                        .tooltip(Tooltip.create(Component.literal("Пресет «" + p.label + "» | Прочность постройки: " + Math.round(p.maxHp) + " HP")))
                        .build());
            }
        }

        int rightX = dockX + dockW - 6;
        int exitW = 44;
        int droneW = 48;
        int clearW = 48;
        int upgW = 64;
        int cableW = 86;

        addRenderableWidget(Button.builder(Component.literal("§7Выход"), b -> onClose())
                .bounds(rightX - exitW, dockY + 63, exitW, 20).build());

        addRenderableWidget(Button.builder(Component.literal("§bДроны"), b -> sendQueueAction(2))
                .bounds(rightX - exitW - 2 - droneW, dockY + 63, droneW, 20).build());

        addRenderableWidget(Button.builder(Component.literal("§cОчист."), b -> sendQueueAction(1))
                .bounds(rightX - exitW - 4 - droneW - clearW, dockY + 63, clearW, 20).build());

        addRenderableWidget(Button.builder(Component.literal(upgradeInPlace ? "§eАпгр:ВКЛ" : "§7Апгр:ВЫКЛ"), b -> {
            upgradeInPlace = !upgradeInPlace;
            rebuildDockWidgets();
        }).bounds(rightX - exitW - 6 - droneW - clearW - upgW, dockY + 63, upgW, 20)
                .tooltip(Tooltip.create(Component.literal("Upgrade-in-Place: перестройка стен на выбранный пресет без сноса турелей и сундуков")))
                .build());

        String cableKey = switch (cableRouteMode) {
            case 0 -> "basenexus.rts.cable_mode.auto";
            case AutoCableRouter.ROUTE_UNDERGROUND -> "basenexus.rts.cable_mode.underground";
            case AutoCableRouter.ROUTE_OVERHEAD_POLES -> "basenexus.rts.cable_mode.poles";
            case AutoCableRouter.ROUTE_SURFACE_CABLE -> "basenexus.rts.cable_mode.surface";
            default -> "basenexus.rts.cable_mode.auto";
        };
        addRenderableWidget(Button.builder(Component.translatable(cableKey), b -> {
            cableRouteMode = (cableRouteMode + 1) % 4;
            rebuildDockWidgets();
        }).bounds(rightX - exitW - 8 - droneW - clearW - upgW - cableW, dockY + 63, cableW, 20)
                .tooltip(Tooltip.create(Component.translatable("basenexus.rts.cable_mode.tooltip")))
                .build());
    }

    private void requestMaterialCheck() {
        if (corePos == null || activeTab < 1 || activeTab > 5) {
            cachedHaveWall = -1;
            return;
        }
        PacketDistributor.sendToServer(new NexusPackets.RtsMaterialCheckPayload(corePos, selectedBlueprintId, selectedPresetIdx));
    }

    private void requestTurretCatalog() {
        if (corePos == null) return;
        PacketDistributor.sendToServer(new NexusPackets.RtsTurretCatalogRequestPayload(corePos));
    }

    @Nullable
    public BlockState getSelectedBlockState() {
        if (activeTab == 7 && !nearCoreDevices.isEmpty()) {
            return nearCoreDevices.get(Math.min(selectedNearCoreIdx, nearCoreDevices.size() - 1)).block().defaultBlockState();
        }
        if (activeTab == 0 && manualTool == ManualTool.SINGLE && !manualDevices.isEmpty()) {
            return manualDevices.get(Math.min(selectedDeviceIdx, manualDevices.size() - 1)).block().defaultBlockState();
        }
        return RtsBlueprints.MaterialPreset.byIdx(selectedPresetIdx).wall().defaultBlockState();
    }

    public boolean isNearCoreModuleSelected() {
        if (activeTab == 7 && !nearCoreDevices.isEmpty()) return true;
        if (activeTab != 0 || manualTool != ManualTool.SINGLE || manualDevices.isEmpty()) return false;
        Block b = manualDevices.get(Math.min(selectedDeviceIdx, manualDevices.size() - 1)).block();
        return isNearCoreModule(b);
    }

    public static boolean isNearCoreModule(Block block) {
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(block);
        return BaseNexusMod.MOD_ID.equals(id.getNamespace()) && "core_cooling_unit".equals(id.getPath());
    }

    public static boolean isInNearCoreZone(BaseCoreBlockEntity core, BlockPos pos) {
        int tier = core.getTier();
        int edgeHalf = tier == 0 ? 0 : (tier >= 5 ? 2 : 1);
        int maxDist = edgeHalf + 3;
        BlockPos cp = core.getBlockPos();
        return Math.abs(pos.getX() - cp.getX()) <= maxDist
                && Math.abs(pos.getZ() - cp.getZ()) <= maxDist
                && Math.abs(pos.getY() - cp.getY()) <= 4;
    }

    public List<BlockPos> getPreviewBlocks() {
        return Collections.unmodifiableList(previewBlocks);
    }

    public List<RtsBlueprints.BlockEntry> getPreviewEntries() {
        return Collections.unmodifiableList(previewEntries);
    }

    private static boolean isBaseNexusBlock(Block block) {
        ResourceLocation key = BuiltInRegistries.BLOCK.getKey(block);
        return BaseNexusMod.MOD_ID.equals(key.getNamespace());
    }

    public boolean hasOverlapWithNexus() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return false;
        for (BlockPos bp : previewBlocks) {
            BlockState st = mc.level.getBlockState(bp);
            if (!st.canBeReplaced() && (isBaseNexusBlock(st.getBlock())
                    || mc.level.getBlockEntity(bp) instanceof com.basenexus.block.NexusDummyBlockEntity
                    || mc.level.getBlockEntity(bp) instanceof com.basenexus.block.IMultiblockMaster)) {
                return true;
            }
        }
        return false;
    }

    public boolean isValidPlacement(BlockPos pos) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || corePos == null) return false;
        if (!(mc.level.getBlockEntity(corePos) instanceof BaseCoreBlockEntity core)) return false;
        if (core.isInoperable()) return false;
        double maxR = core.getShieldRadius() + 10.0D;
        if (pos.distSqr(corePos) > maxR * maxR) return false;
        if (isNearCoreModuleSelected() && !isInNearCoreZone(core, pos)) return false;
        BlockState st = mc.level.getBlockState(pos);
        if (!st.canBeReplaced() && (isBaseNexusBlock(st.getBlock())
                || mc.level.getBlockEntity(pos) instanceof com.basenexus.block.NexusDummyBlockEntity
                || mc.level.getBlockEntity(pos) instanceof com.basenexus.block.IMultiblockMaster)) {
            return false;
        }
        if (upgradeInPlace && activeTab >= 1 && activeTab <= 5) {
            return mc.level.getBlockEntity(pos) == null;
        }
        return st.canBeReplaced();
    }

    private void sendQueueAction(int actionId) {
        if (corePos == null) return;
        PacketDistributor.sendToServer(new NexusPackets.RtsQueueActionPayload(corePos, actionId));
    }

    private boolean isOverHud(double mx, double my) {
        if (my <= TOP_BAR_H + 2) return true;
        return my >= dockY - 2 && mx >= dockX - 2 && mx <= dockX + dockW + 2;
    }

    private void updateRaycastAndPreview(double mouseX, double mouseY) {
        if (isOverHud(mouseX, mouseY)) {
            if (!dragging) {
                hoverPos = null;
                previewBlocks.clear();
            }
            return;
        }
        BlockHitResult hit = RtsBuilderCameraHandler.raycastFromScreen(mouseX, mouseY);
        if (hit.getType() == HitResult.Type.BLOCK) {
            hoverPos = (upgradeInPlace && activeTab >= 1 && activeTab <= 5) ? hit.getBlockPos() : hit.getBlockPos().relative(hit.getDirection());
        } else {
            hoverPos = null;
        }
        rebuildPreview();
    }

    private void rebuildPreview() {
        previewBlocks.clear();
        previewEntries.clear();
        if (hoverPos == null) return;

        if (activeTab == 0) {
            BlockState sel = getSelectedBlockState();
            if (sel != null && sel.getBlock() instanceof ShieldGateBlock) {
                BlockPos snapped = trySnapGatePreview(hoverPos);
                previewBlocks.add(snapped);
                previewEntries.add(new RtsBlueprints.BlockEntry(snapped, sel, false));
                return;
            }
            switch (manualTool) {
                case SINGLE -> previewBlocks.add(hoverPos);
                case WALL -> buildWallDrag(dragging && dragStartPos != null ? dragStartPos : hoverPos, hoverPos, 3);
                case FLOOR -> buildFloorDrag(dragging && dragStartPos != null ? dragStartPos : hoverPos, hoverPos);
            }
            if (sel != null) {
                for (BlockPos bp : previewBlocks) {
                    previewEntries.add(new RtsBlueprints.BlockEntry(bp, sel, false));
                }
            }
        } else if (activeTab == 6) {
            previewBlocks.add(hoverPos);
        } else if (activeTab == 7) {
            BlockState sel = getSelectedBlockState();
            if (sel != null) {
                previewBlocks.add(hoverPos);
                previewEntries.add(new RtsBlueprints.BlockEntry(hoverPos, sel, false));
            }
        } else {
            var preset = RtsBlueprints.MaterialPreset.byIdx(selectedPresetIdx);
            var entries = RtsBlueprints.build(selectedBlueprintId, hoverPos, blueprintRot, preset);
            for (var e : entries) {
                BlockPos bp = e.pos();
                BlockState st = e.state();
                if (e.block() instanceof ShieldGateBlock) bp = trySnapGatePreview(bp);
                previewBlocks.add(bp);
                previewEntries.add(new RtsBlueprints.BlockEntry(bp, st, e.structural()));
            }
        }
    }

    private BlockPos trySnapGatePreview(BlockPos candidate) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null && corePos != null && mc.level.getBlockEntity(corePos) instanceof BaseCoreBlockEntity core) {
            if (!core.isInoperable() && core.isShieldActive()) {
                Vec3 ref = Vec3.atCenterOf(candidate);
                if (ShieldShapeHelper.distanceToBoundary(core, ref) <= 14.0D) {
                    return ShieldShapeHelper.snapBlockToBoundary(core, ref);
                }
            }
        }
        return candidate;
    }

    private void buildWallDrag(BlockPos a, BlockPos b, int height) {
        int x0 = a.getX(), y0 = a.getY(), z0 = a.getZ(), x1 = b.getX(), z1 = b.getZ();
        int dx = Math.abs(x1 - x0), dz = Math.abs(z1 - z0);
        int sx = x0 < x1 ? 1 : -1, sz = z0 < z1 ? 1 : -1;
        int err = dx - dz, cx = x0, cz = z0, steps = 0;
        while (steps < 64 && previewBlocks.size() < MAX_BATCH) {
            for (int dy = 0; dy < height && previewBlocks.size() < MAX_BATCH; dy++) {
                previewBlocks.add(new BlockPos(cx, y0 + dy, cz));
            }
            if (cx == x1 && cz == z1) break;
            int e2 = 2 * err;
            if (e2 > -dz) { err -= dz; cx += sx; }
            if (e2 < dx) { err += dx; cz += sz; }
            steps++;
        }
    }

    private void buildFloorDrag(BlockPos a, BlockPos b) {
        int y = a.getY();
        for (int x = Math.min(a.getX(), b.getX()); x <= Math.max(a.getX(), b.getX()) && previewBlocks.size() < MAX_BATCH; x++) {
            for (int z = Math.min(a.getZ(), b.getZ()); z <= Math.max(a.getZ(), b.getZ()) && previewBlocks.size() < MAX_BATCH; z++) {
                previewBlocks.add(new BlockPos(x, y, z));
            }
        }
    }

    private void submitCurrentPreview() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || hoverPos == null) return;
        if (corePos == null) {
            mc.player.displayClientMessage(Component.literal("§c[RTS] Нет привязанного Ядра (Shift+ПКМ по Ядру)!"), true);
            return;
        }
        if (activeTab == 6) {
            if (!ModIntegrations.hasDefenseTurrets() || cachedTurretIds.isEmpty()) {
                mc.player.displayClientMessage(Component.literal("§c[RTS] Мод tacz_turrets не найден или турели отсутствуют!"), true);
                return;
            }
            if (cachedGuns.isEmpty()) {
                mc.player.displayClientMessage(Component.literal("§e[RTS] На Складе снабжения нет оружия TaCZ!"), true);
                return;
            }
            ResourceLocation turretId = cachedTurretIds.get(Math.floorMod(selectedTurretIdx, cachedTurretIds.size()));
            var gun = cachedGuns.get(Math.floorMod(selectedGunIdx, cachedGuns.size()));
            PacketDistributor.sendToServer(new NexusPackets.RtsPlaceTurretPayload(
                    corePos, hoverPos.immutable(), turretId, gun.itemId(), gun.gunId()));
            return;
        }
        if (activeTab >= 1 && activeTab <= 5) {
            if (hasOverlapWithNexus()) {
                mc.player.displayClientMessage(Component.literal("§c[RTS] Область перекрывает существующую постройку/мультиблок BaseNexus!"), true);
                return;
            }
            PacketDistributor.sendToServer(new NexusPackets.RtsBlueprintBuildPayload(
                    corePos, hoverPos.immutable(), selectedBlueprintId, blueprintRot,
                    selectedPresetIdx, cableRouteMode, upgradeInPlace));
            requestMaterialCheck();
            return;
        }
        BlockState state = getSelectedBlockState();
        if (state == null || previewBlocks.isEmpty()) return;
        List<BlockPos> validList = new ArrayList<>();
        for (BlockPos bp : previewBlocks) {
            if (validList.size() >= MAX_BATCH) break;
            if (isValidPlacement(bp)) validList.add(bp.immutable());
        }
        if (validList.isEmpty()) {
            mc.player.displayClientMessage(Component.literal("§e[RTS] Выбранная область занята или вне радиуса Ядра!"), true);
            return;
        }
        PacketDistributor.sendToServer(new NexusPackets.RtsBuildBatchPayload(
                corePos, validList, BuiltInRegistries.BLOCK.getKey(state.getBlock())));
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) return true;

        if (activeTab == 0 && manualTool == ManualTool.SINGLE) {
            for (int i = 0; i < manualDevices.size(); i++) {
                int sx = devStartX + i * 24;
                if (mouseX >= sx && mouseX < sx + 22 && mouseY >= devY && mouseY < devY + 22) {
                    selectedDeviceIdx = i;
                    return true;
                }
            }
        }

        if (isOverHud(mouseX, mouseY)) return true;

        if (button == 1) {
            dragging = false;
            dragStartPos = null;
            rebuildPreview();
            return true;
        }
        if (button == 0) {
            updateRaycastAndPreview(mouseX, mouseY);
            if (hoverPos != null) {
                if (activeTab == 0 && manualTool.isDrag()) {
                    dragStartPos = hoverPos;
                    dragging = true;
                    rebuildPreview();
                } else {
                    submitCurrentPreview();
                }
            }
            return true;
        }
        return false;
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (button == 0 && dragging) {
            updateRaycastAndPreview(mouseX, mouseY);
            submitCurrentPreview();
            dragging = false;
            dragStartPos = null;
            rebuildPreview();
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        RtsBuilderCameraHandler.adjustZoom(scrollY);
        return true;
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_R) {
            blueprintRot = (blueprintRot + 1) % 4;
            rebuildPreview();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void tick() {
        super.tick();
        if (lastNearCoreTabVisible != hasUnlockedNearCoreModules()) {
            rebuildDockWidgets();
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.player != null && mc.player.tickCount % 30 == 0 && activeTab >= 1 && activeTab <= 5) {
            requestMaterialCheck();
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        updateRaycastAndPreview(mouseX, mouseY);

        // 1. Top Tactical Bar
        g.fill(0, 0, this.width, TOP_BAR_H, 0xDD08101A);
        g.fill(0, TOP_BAR_H - 1, this.width, TOP_BAR_H, 0xFF00D8FF);
        Minecraft mc = Minecraft.getInstance();
        g.drawString(this.font, buildCoreStatusLine(mc), 10, 5, 0xE6F8FF, true);
        String rotText = "Поворот: " + (blueprintRot * 90) + "° | Зум: " + Math.round(RtsBuilderCameraHandler.getZoom()) + "м";
        g.drawString(this.font, rotText, this.width - this.font.width(rotText) - 10, 5, 0x77DDFF, true);
        g.drawCenteredString(this.font, "WASD: Камера | Q/E: Поворот | Скролл: Зум | R: Поворот | ЛКМ: Строить | ПКМ: Отмена | ESC: Выход", this.width / 2, 19, 0x99BBCC);

        // 2. Bottom Nexus Command Dock
        g.fill(dockX, dockY, dockX + dockW, dockY + DOCK_H, 0xE609121C);
        g.renderOutline(dockX, dockY, dockW, DOCK_H, 0xFF00D8FF);
        g.renderOutline(dockX + 2, dockY + 2, dockW - 4, DOCK_H - 4, 0xFF1F3B52);

        // Info strip (Have / Need + Preset HP)
        if (activeTab == 6) {
            String info = ModIntegrations.hasDefenseTurrets()
                    ? ("§bТурели TaCZ §7| Турелей: §e" + cachedTurretIds.size() + " §7| Оружия: §a" + cachedGuns.size() + " §8| ЛКМ: дрон поставит турель и зарядит")
                    : "§cМод tacz_turrets не загружен";
            g.drawString(this.font, info, dockX + 8, dockY + 45, 0xDDEEFF, true);
        } else if (activeTab == 7) {
            g.drawString(this.font, Component.translatable("basenexus.rts.near_core_only"), dockX + 8, dockY + 45, 0x66FF99, true);
        } else if (activeTab > 0) {
            var def = RtsBlueprints.byId(selectedBlueprintId);
            var preset = RtsBlueprints.MaterialPreset.byIdx(selectedPresetIdx);
            String matInfo;
            if (cachedHaveWall >= 0) {
                String col = cachedHaveWall >= cachedNeedWall ? "§a" : "§e";
                matInfo = "§b" + def.label() + " §7[" + preset.label + " | HP " + Math.round(preset.maxHp) + "] Ресурсы: "
                        + col + cachedHaveWall + "/" + cachedNeedWall + " §8| " + def.hint();
            } else {
                matInfo = "§b" + def.label() + " §7[" + preset.label + " | HP " + Math.round(preset.maxHp) + "] — " + def.hint();
            }
            g.drawString(this.font, matInfo, dockX + 8, dockY + 45, 0xDDEEFF, true);
        } else if (manualTool == ManualTool.SINGLE) {
            g.drawString(this.font, "§bУстройства Нексуса (1 Блок) — выберите модуль ниже:", dockX + 8, dockY + 45, 0xAADDFF, true);
        } else {
            var preset = RtsBlueprints.MaterialPreset.byIdx(selectedPresetIdx);
            g.drawString(this.font, "§bРучная заливка пресетом: §f" + preset.label, dockX + 8, dockY + 45, 0xAADDFF, true);
        }

        super.render(g, mouseX, mouseY, partialTick);

        // Manual Nexus Device icon strip (only in Ручной -> 1 Блок)
        DeviceSlot hoveredDev = null;
        if (activeTab == 0 && manualTool == ManualTool.SINGLE) {
            for (int i = 0; i < manualDevices.size(); i++) {
                DeviceSlot ds = manualDevices.get(i);
                int sx = devStartX + i * 24;
                boolean sel = (i == selectedDeviceIdx);
                boolean hov = mouseX >= sx && mouseX < sx + 22 && mouseY >= devY && mouseY < devY + 22;
                g.fill(sx, devY, sx + 22, devY + 22, sel ? 0xFF163448 : 0xFF101924);
                g.renderOutline(sx, devY, 22, 22, sel ? 0xFF00F0FF : (hov ? 0xFF66CCEE : 0xFF2B4358));
                g.renderItem(ds.icon(), sx + 3, devY + 3);
                if (hov) hoveredDev = ds;
            }
        }

        if (!isOverHud(mouseX, mouseY) && !previewBlocks.isEmpty()) {
            int validCnt = 0;
            for (BlockPos bp : previewBlocks) {
                if (isValidPlacement(bp)) validCnt++;
            }
            String modeLbl = activeTab == 0 ? manualTool.label
                    : (activeTab == 6 ? "Турель TaCZ"
                    : (activeTab == 7 && !nearCoreDevices.isEmpty()
                    ? nearCoreDevices.get(Math.min(selectedNearCoreIdx, nearCoreDevices.size() - 1)).icon().getHoverName().getString()
                    : RtsBlueprints.byId(selectedBlueprintId).label()));
            boolean overlap = activeTab >= 1 && activeTab <= 5 && hasOverlapWithNexus();
            String prefix = overlap ? "§c[ПЕРЕКРЫТИЕ] " : (validCnt > 0 ? "§b" : "§c");
            g.drawString(this.font, prefix + modeLbl + ": " + validCnt + "/" + previewBlocks.size(), mouseX + 12, mouseY + 12, 0xFFFFFF, true);
        }
        if (hoveredDev != null) {
            g.renderTooltip(this.font, hoveredDev.icon().getHoverName(), mouseX, mouseY);
        }
    }

    private String buildCoreStatusLine(Minecraft mc) {
        int queueCount = RtsBuilderCameraHandler.getQueuedPositions().size();
        if (corePos == null || mc.level == null) {
            return "§c[RTS] Ядро не привязано (Shift+ПКМ по Ядру) §7| Очередь: " + queueCount;
        }
        if (mc.level.getBlockEntity(corePos) instanceof BaseCoreBlockEntity core) {
            String stateStr = core.isDestroyed() ? "§4УНИЧТОЖЕНО"
                    : (core.isBroken() ? "§cСЛОМАНО" : (core.isSiegeMode() ? "§6ОСАДА" : "§aРАБОТАЕТ"));
            return "§b[RTS] Ядро T" + core.getTier() + " " + stateStr
                    + " §7| §eFE: " + fmtFe(core.getEnergyStored()) + "/" + fmtFe(core.getMaxEnergy())
                    + " §7| §bРадиус: " + core.getShieldRadius() + "м"
                    + " §7| §6Очередь дронов: " + queueCount;
        }
        return "§e[RTS] Ядро (" + corePos.toShortString() + ") вне прогрузки §7| Очередь: " + queueCount;
    }

    private static String fmtFe(int fe) {
        if (fe >= 1_000_000) return String.format("%.1fM", fe / 1_000_000.0F);
        if (fe >= 1_000) return String.format("%.1fk", fe / 1_000.0F);
        return String.valueOf(fe);
    }
}
