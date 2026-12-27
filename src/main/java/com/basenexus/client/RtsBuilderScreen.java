package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.AutoCableRouter;
import com.basenexus.block.BaseCoreBlockEntity;
import com.basenexus.block.RtsBlueprints;
import com.basenexus.block.ShieldGateBlock;
import com.basenexus.block.ShieldShapeHelper;
import com.basenexus.client.ui.NexusUiKit;
import com.basenexus.client.ui.NexusUiKit.TacticalButton;
import com.basenexus.compat.ModIntegrations;
import com.basenexus.network.NexusPackets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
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
import java.util.function.Consumer;

/**
 * Overhauled RTS Builder Screen using NexusUiKit ("Nexus Tactical Dark"):
 * - Filter tabs (Near-Core / Multiblocks / Turrets) + category selector
 * - Default AUTO cable mode with color-coded wire & FE-balance preview
 * - Undo/Redo stack for last placement batches (Ctrl+Z / Ctrl+Y)
 * - Live Supply Depot checklist (green have / red missing + deficit)
 * - Collision warning banner BEFORE confirm
 * - Zero hardcoded Russian strings (all Component.translatable)
 */
public class RtsBuilderScreen extends Screen {
    public enum ManualTool {
        SINGLE("gui.basenexus.rts.tool.single"),
        WALL("gui.basenexus.rts.tool.wall"),
        FLOOR("gui.basenexus.rts.tool.floor");

        public final String langKey;
        ManualTool(String langKey) { this.langKey = langKey; }
        public boolean isDrag() { return this == WALL || this == FLOOR; }
        public Component labelComponent() { return Component.translatable(langKey); }
    }

    /**
     * Filter groups for crisp top-level navigation.
     */
    public enum FilterGroup {
        MULTIBLOCKS("gui.basenexus.rts.filter.multiblocks"),
        TURRETS("gui.basenexus.rts.filter.turrets"),
        NEAR_CORE("gui.basenexus.rts.filter.near_core");

        public final String langKey;
        FilterGroup(String langKey) { this.langKey = langKey; }
    }

    /**
     * Client-side preview payload bridged to AutoCableRouter preview API.
     */
    public record CablePreviewInfo(int routeMode, int plannedBlocks, int feDeltaPerTick, boolean reusedExisting) {}

    @FunctionalInterface
    public interface CablePreviewProvider {
        @Nullable
        CablePreviewInfo compute(BlockPos corePos, BlockPos targetPos, int requestedMode);
    }

    private record DeviceSlot(Block block, ItemStack icon) {}

    private record PlacementBatch(boolean isBlueprint, BlockPos anchorPos, int blueprintId, int rot,
                                  int presetIdx, int cableMode, boolean upgradeInPlace,
                                  @Nullable ResourceLocation blockId, List<BlockPos> positions, String label) {}

    private static final int TOP_BAR_H = 34;
    private static final int DOCK_H = 104;
    private static final int MAX_BATCH = 128;
    private static final int MAX_HISTORY = 16;

    private static int cachedHaveWall = -1;
    private static int cachedNeedWall = 0;
    private static int cachedTotalNeed = 0;

    private static final List<ResourceLocation> cachedTurretIds = new ArrayList<>();
    private static final List<NexusPackets.TurretGunNetEntry> cachedGuns = new ArrayList<>();

    @Nullable
    private static CablePreviewProvider cablePreviewProvider = null;
    @Nullable
    private static Consumer<List<BlockPos>> undoBatchHook = null;

    public static void setCablePreviewProvider(@Nullable CablePreviewProvider provider) {
        cablePreviewProvider = provider;
    }

    public static void setUndoBatchHook(@Nullable Consumer<List<BlockPos>> hook) {
        undoBatchHook = hook;
    }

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
    private FilterGroup activeFilter = FilterGroup.MULTIBLOCKS;
    private int activeTab = 1; // 0=Manual, 1=Fortifications, 2=Turrets, 3=Airlocks, 4=Base, 5=Corridors, 6=TaCZ, 7=Near-Core
    private ManualTool manualTool = ManualTool.SINGLE;
    private int selectedBlueprintId = 0;
    private int selectedPresetIdx = RtsBlueprints.MaterialPreset.DEEPSLATE.ordinal();
    private int cableRouteMode = 0; // 0 = AUTO
    private boolean upgradeInPlace = false;
    private int blueprintRot = 0;

    private final List<DeviceSlot> manualDevices = new ArrayList<>();
    private final List<DeviceSlot> nearCoreDevices = new ArrayList<>();
    private int selectedDeviceIdx = 0;
    private int selectedNearCoreIdx = 0;
    private boolean lastNearCoreTabVisible = false;
    private int selectedTurretIdx = 0;
    private int selectedGunIdx = 0;

    // Undo / Redo batch history
    private final Deque<PlacementBatch> undoStack = new ArrayDeque<>();
    private final Deque<PlacementBatch> redoStack = new ArrayDeque<>();
    @Nullable
    private TacticalButton btnUndo;
    @Nullable
    private TacticalButton btnRedo;

    @Nullable
    private BlockPos hoverPos = null;
    @Nullable
    private BlockPos dragStartPos = null;
    private boolean dragging = false;
    private final List<BlockPos> previewBlocks = new ArrayList<>();
    private final List<RtsBlueprints.BlockEntry> previewEntries = new ArrayList<>();
    private int lastOverlapCount = 0;

    private int dockX, dockY, dockW, devStartX, devY;

    public RtsBuilderScreen(@Nullable BlockPos corePos) {
        super(Component.translatable("gui.basenexus.rts.title"));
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

    private void selectFilterGroup(FilterGroup group) {
        activeFilter = group;
        dragging = false;
        dragStartPos = null;
        switch (group) {
            case NEAR_CORE -> {
                if (hasUnlockedNearCoreModules()) {
                    activeTab = 7;
                    selectedNearCoreIdx = 0;
                } else {
                    activeTab = 0;
                }
            }
            case TURRETS -> {
                activeTab = 2;
                var list = RtsBlueprints.byCategory(RtsBlueprints.Category.TURRETS);
                if (!list.isEmpty()) selectedBlueprintId = list.get(0).id();
            }
            case MULTIBLOCKS -> {
                if (activeTab < 1 || activeTab > 5 || activeTab == 2) activeTab = 1;
                var list = RtsBlueprints.byCategory(RtsBlueprints.Category.values()[activeTab - 1]);
                if (!list.isEmpty()) selectedBlueprintId = list.get(0).id();
            }
        }
        rebuildDockWidgets();
        requestMaterialCheck();
    }

    private void rebuildDockWidgets() {
        clearWidgets();
        dockW = Math.min(this.width - 12, 668);
        dockX = (this.width - dockW) / 2;
        dockY = this.height - DOCK_H - 4;
        int gap = 3;

        boolean hasNearCoreTab = hasUnlockedNearCoreModules();
        lastNearCoreTabVisible = hasNearCoreTab;
        if (!hasNearCoreTab && activeTab == 7) {
            activeTab = 1;
        }

        // Top Filter Strip right above Dock: Near-Core / Multiblocks / Turrets + Undo/Redo
        int filterY = dockY - 19;
        FilterGroup[] filters = FilterGroup.values();
        int fW = 86;
        for (int i = 0; i < filters.length; i++) {
            final FilterGroup fg = filters[i];
            int accent = fg == FilterGroup.NEAR_CORE ? NexusUiKit.OK
                    : (fg == FilterGroup.TURRETS ? NexusUiKit.AMBER : NexusUiKit.CYAN);
            TacticalButton fb = NexusUiKit.button(dockX + i * (fW + 3), filterY, fW, 17,
                    Component.translatable(fg.langKey), b -> selectFilterGroup(fg), accent);
            fb.setTabStyle(true);
            fb.setSelected(activeFilter == fg);
            if (fg == FilterGroup.NEAR_CORE && !hasNearCoreTab) {
                fb.setTooltip(Tooltip.create(Component.translatable("gui.basenexus.rts.near_core_locked")));
            }
            addRenderableWidget(fb);
        }

        // Undo / Redo buttons on right side of filter strip
        btnRedo = addRenderableWidget(NexusUiKit.button(dockX + dockW - 58, filterY, 58, 17,
                Component.translatable("gui.basenexus.rts.redo"), b -> redoLastBatch(), NexusUiKit.CYAN,
                Component.translatable("gui.basenexus.rts.redo.tooltip")));
        btnUndo = addRenderableWidget(NexusUiKit.button(dockX + dockW - 119, filterY, 58, 17,
                Component.translatable("gui.basenexus.rts.undo"), b -> undoLastBatch(), NexusUiKit.AMBER,
                Component.translatable("gui.basenexus.rts.undo.tooltip")));
        refreshUndoRedoButtons();

        // Row 1 (y+5): Category Tabs
        String[] baseTabKeys = {
                "gui.basenexus.rts.tab.manual",
                "gui.basenexus.rts.tab.defense",
                "gui.basenexus.rts.tab.turrets",
                "gui.basenexus.rts.tab.airlocks",
                "gui.basenexus.rts.tab.base",
                "gui.basenexus.rts.tab.corridors",
                "gui.basenexus.rts.tab.tacz"
        };
        int totalTabs = hasNearCoreTab ? baseTabKeys.length + 1 : baseTabKeys.length;
        int tabW = (dockW - 12 - gap * (totalTabs - 1)) / totalTabs;
        for (int i = 0; i < totalTabs; i++) {
            final int ti = i;
            boolean sel = (activeTab == ti);
            Component label = (ti == 7)
                    ? Component.translatable("basenexus.rts.tab.core_modules")
                    : Component.translatable(baseTabKeys[ti]);
            int accent = ti == 7 ? NexusUiKit.OK : (ti == 2 || ti == 6 ? NexusUiKit.AMBER : NexusUiKit.CYAN);
            TacticalButton tb = NexusUiKit.button(dockX + 6 + i * (tabW + gap), dockY + 5, tabW, 17, label, b -> {
                activeTab = ti;
                activeFilter = (ti == 7) ? FilterGroup.NEAR_CORE : ((ti == 2 || ti == 6) ? FilterGroup.TURRETS : FilterGroup.MULTIBLOCKS);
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
            }, accent);
            tb.setTabStyle(true);
            tb.setSelected(sel);
            addRenderableWidget(tb);
        }

        // Row 2 (y+25): Blueprint, Manual Tool, or TaCZ Turret selector
        if (activeTab == 0) {
            ManualTool[] tools = ManualTool.values();
            int bw = (dockW - 12 - gap * (tools.length - 1)) / tools.length;
            for (int i = 0; i < tools.length; i++) {
                final ManualTool mt = tools[i];
                TacticalButton btn = NexusUiKit.button(dockX + 6 + i * (bw + gap), dockY + 25, bw, 17,
                        mt.labelComponent(), b -> {
                            manualTool = mt;
                            dragging = false;
                            dragStartPos = null;
                            rebuildDockWidgets();
                        }, NexusUiKit.CYAN);
                btn.setSelected(manualTool == mt);
                addRenderableWidget(btn);
            }
        } else if (activeTab == 6) {
            Component tLabel = cachedTurretIds.isEmpty()
                    ? Component.translatable("gui.basenexus.rts.no_turrets")
                    : Component.literal(cachedTurretIds.get(Math.floorMod(selectedTurretIdx, cachedTurretIds.size())).getPath());
            Component gLabel = cachedGuns.isEmpty()
                    ? Component.translatable("gui.basenexus.rts.no_guns")
                    : Component.literal(trimText(cachedGuns.get(Math.floorMod(selectedGunIdx, cachedGuns.size())).displayName(), 22));
            int halfW = (dockW - 92) / 2;
            addRenderableWidget(NexusUiKit.button(dockX + 6, dockY + 25, halfW, 17,
                    Component.translatable("gui.basenexus.rts.turret_select", tLabel), b -> {
                        if (!cachedTurretIds.isEmpty()) {
                            selectedTurretIdx = (selectedTurretIdx + 1) % cachedTurretIds.size();
                            rebuildDockWidgets();
                        }
                    }, NexusUiKit.CYAN));
            addRenderableWidget(NexusUiKit.button(dockX + 8 + halfW, dockY + 25, halfW, 17,
                    Component.translatable("gui.basenexus.rts.gun_select", gLabel), b -> {
                        if (!cachedGuns.isEmpty()) {
                            selectedGunIdx = (selectedGunIdx + 1) % cachedGuns.size();
                            rebuildDockWidgets();
                        }
                    }, NexusUiKit.AMBER));
            addRenderableWidget(NexusUiKit.button(dockX + dockW - 76, dockY + 25, 70, 17,
                    Component.translatable("gui.basenexus.rts.refresh"), b -> requestTurretCatalog(), NexusUiKit.OK));
        } else if (activeTab == 7) {
            int bw = (dockW - 12 - gap * Math.max(0, nearCoreDevices.size() - 1)) / Math.max(1, nearCoreDevices.size());
            for (int i = 0; i < nearCoreDevices.size(); i++) {
                final int idx = i;
                DeviceSlot ds = nearCoreDevices.get(i);
                TacticalButton btn = NexusUiKit.button(dockX + 6 + i * (bw + gap), dockY + 25, bw, 17,
                        ds.icon().getHoverName(), b -> {
                            selectedNearCoreIdx = idx;
                            rebuildDockWidgets();
                        }, NexusUiKit.OK, Component.translatable("basenexus.rts.near_core_only"));
                btn.setSelected(selectedNearCoreIdx == idx);
                addRenderableWidget(btn);
            }
        } else {
            var bps = RtsBlueprints.byCategory(RtsBlueprints.Category.values()[activeTab - 1]);
            int bw = (dockW - 12 - gap * Math.max(0, bps.size() - 1)) / Math.max(1, bps.size());
            for (int i = 0; i < bps.size(); i++) {
                final RtsBlueprints.BlueprintDef def = bps.get(i);
                TacticalButton btn = NexusUiKit.button(dockX + 6 + i * (bw + gap), dockY + 25, bw, 17,
                        def.displayName(), b -> {
                            selectedBlueprintId = def.id();
                            rebuildDockWidgets();
                            requestMaterialCheck();
                        }, def.needsPower() ? NexusUiKit.CYAN : NexusUiKit.OK,
                        def.displayHint());
                btn.setSelected(selectedBlueprintId == def.id());
                addRenderableWidget(btn);
            }
        }

        // Row 3 (y+75): Presets on left, action controls on right
        devStartX = dockX + 6;
        devY = dockY + 74;

        if ((activeTab >= 1 && activeTab <= 5) || (activeTab == 0 && manualTool != ManualTool.SINGLE)) {
            RtsBlueprints.MaterialPreset[] presets = RtsBlueprints.MaterialPreset.values();
            int pBtnW = Math.min(50, (dockW - 350) / presets.length);
            for (int i = 0; i < presets.length; i++) {
                final int pi = i;
                RtsBlueprints.MaterialPreset p = presets[i];
                TacticalButton pb = NexusUiKit.button(dockX + 6 + i * (pBtnW + 2), dockY + 76, pBtnW, 20,
                        p.displayName(), b -> {
                            selectedPresetIdx = pi;
                            rebuildDockWidgets();
                            requestMaterialCheck();
                        }, NexusUiKit.CYAN,
                        Component.translatable("gui.basenexus.rts.preset.tooltip", p.displayName(), Math.round(p.maxHp)));
                pb.setSelected(selectedPresetIdx == pi);
                addRenderableWidget(pb);
            }
        }

        int rightX = dockX + dockW - 6;
        int exitW = 46;
        int droneW = 50;
        int clearW = 48;
        int upgW = 66;
        int cableW = 92;

        addRenderableWidget(NexusUiKit.button(rightX - exitW, dockY + 76, exitW, 20,
                Component.translatable("gui.basenexus.rts.exit"), b -> onClose(), NexusUiKit.TEXT_SECONDARY));

        addRenderableWidget(NexusUiKit.button(rightX - exitW - 2 - droneW, dockY + 76, droneW, 20,
                Component.translatable("gui.basenexus.rts.drones"), b -> sendQueueAction(2), NexusUiKit.CYAN));

        addRenderableWidget(NexusUiKit.button(rightX - exitW - 4 - droneW - clearW, dockY + 76, clearW, 20,
                Component.translatable("gui.basenexus.rts.clear"), b -> sendQueueAction(1), NexusUiKit.ALERT));

        TacticalButton upgBtn = NexusUiKit.button(rightX - exitW - 6 - droneW - clearW - upgW, dockY + 76, upgW, 20,
                Component.translatable(upgradeInPlace ? "gui.basenexus.rts.upgrade_on" : "gui.basenexus.rts.upgrade_off"),
                b -> {
                    upgradeInPlace = !upgradeInPlace;
                    rebuildDockWidgets();
                }, NexusUiKit.AMBER, Component.translatable("gui.basenexus.rts.upgrade.tooltip"));
        upgBtn.setSelected(upgradeInPlace);
        addRenderableWidget(upgBtn);

        String cableKey = switch (cableRouteMode) {
            case AutoCableRouter.ROUTE_AUTO -> "basenexus.rts.cable_mode.auto";
            case AutoCableRouter.ROUTE_UNDERGROUND -> "basenexus.rts.cable_mode.underground";
            case AutoCableRouter.ROUTE_OVERHEAD_POLES -> "basenexus.rts.cable_mode.poles";
            case AutoCableRouter.ROUTE_SURFACE_CABLE -> "basenexus.rts.cable_mode.surface";
            case AutoCableRouter.ROUTE_HYBRID -> "basenexus.rts.cable_mode.hybrid";
            default -> "basenexus.rts.cable_mode.auto";
        };
        int cableAccent = switch (cableRouteMode) {
            case AutoCableRouter.ROUTE_AUTO -> NexusUiKit.OK;
            case AutoCableRouter.ROUTE_UNDERGROUND -> NexusUiKit.CYAN;
            case AutoCableRouter.ROUTE_HYBRID -> NexusUiKit.BIO;
            default -> NexusUiKit.AMBER;
        };
        addRenderableWidget(NexusUiKit.button(rightX - exitW - 8 - droneW - clearW - upgW - cableW, dockY + 76, cableW, 20,
                Component.translatable(cableKey), b -> {
                    cableRouteMode = (cableRouteMode + 1) % 5;
                    rebuildDockWidgets();
                }, cableAccent, Component.translatable("basenexus.rts.cable_mode.tooltip")));
    }

    private void refreshUndoRedoButtons() {
        if (btnUndo != null) {
            btnUndo.active = !undoStack.isEmpty();
            btnUndo.setMessage(Component.translatable("gui.basenexus.rts.undo_count", undoStack.size()));
        }
        if (btnRedo != null) {
            btnRedo.active = !redoStack.isEmpty();
            btnRedo.setMessage(Component.translatable("gui.basenexus.rts.redo_count", redoStack.size()));
        }
    }

    private void pushUndoBatch(PlacementBatch batch) {
        undoStack.push(batch);
        while (undoStack.size() > MAX_HISTORY) {
            undoStack.removeLast();
        }
        redoStack.clear();
        refreshUndoRedoButtons();
    }

    private void undoLastBatch() {
        Minecraft mc = Minecraft.getInstance();
        if (undoStack.isEmpty() || mc.player == null) return;
        PlacementBatch batch = undoStack.pop();
        redoStack.push(batch);
        if (undoBatchHook != null && !batch.positions().isEmpty()) {
            undoBatchHook.accept(batch.positions());
        } else if (corePos != null) {
            sendQueueAction(1); // Fallback: clear active queue & notify player
        }
        mc.player.displayClientMessage(Component.translatable("gui.basenexus.rts.msg.undone", batch.label()), true);
        refreshUndoRedoButtons();
    }

    private void redoLastBatch() {
        Minecraft mc = Minecraft.getInstance();
        if (redoStack.isEmpty() || mc.player == null || corePos == null) return;
        PlacementBatch batch = redoStack.pop();
        undoStack.push(batch);
        if (batch.isBlueprint()) {
            PacketDistributor.sendToServer(new NexusPackets.RtsBlueprintBuildPayload(
                    corePos, batch.anchorPos(), batch.blueprintId(), batch.rot(),
                    batch.presetIdx(), batch.cableMode(), batch.upgradeInPlace()));
        } else if (batch.blockId() != null && !batch.positions().isEmpty()) {
            PacketDistributor.sendToServer(new NexusPackets.RtsBuildBatchPayload(
                    corePos, batch.positions(), batch.blockId()));
        }
        mc.player.displayClientMessage(Component.translatable("gui.basenexus.rts.msg.redone", batch.label()), true);
        refreshUndoRedoButtons();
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

    public int countOverlapsWithNexus() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return 0;
        int overlaps = 0;
        for (BlockPos bp : previewBlocks) {
            BlockState st = mc.level.getBlockState(bp);
            if (!st.canBeReplaced() && (isBaseNexusBlock(st.getBlock())
                    || mc.level.getBlockEntity(bp) instanceof com.basenexus.block.NexusDummyBlockEntity
                    || mc.level.getBlockEntity(bp) instanceof com.basenexus.block.IMultiblockMaster)) {
                overlaps++;
            }
        }
        return overlaps;
    }

    public boolean hasOverlapWithNexus() {
        return countOverlapsWithNexus() > 0;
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

    private CablePreviewInfo computeCablePreview(BlockPos targetPos) {
        Minecraft mc = Minecraft.getInstance();
        if (corePos == null) return new CablePreviewInfo(cableRouteMode, 0, 0, false);
        if (cablePreviewProvider != null) {
            CablePreviewInfo provided = cablePreviewProvider.compute(corePos, targetPos, cableRouteMode);
            if (provided != null) return provided;
        }
        if (mc.level != null) {
            boolean creative = mc.player != null && mc.player.isCreative();
            boolean needsPower = activeTab >= 1 && activeTab <= 5 && RtsBlueprints.byId(selectedBlueprintId).needsPower();
            int shieldR = 32;
            if (mc.level.getBlockEntity(corePos) instanceof BaseCoreBlockEntity core) {
                shieldR = core.getShieldRadius();
            }
            AutoCableRouter.RoutePreview preview = AutoCableRouter.previewRoute(
                    mc.level, corePos, targetPos, cableRouteMode, creative, shieldR, needsPower ? 40 : 0);
            return new CablePreviewInfo(
                    preview.chosenMode(),
                    preview.totalBlocks(),
                    preview.estimatedFeDeltaPerTick(),
                    preview.existingNodesReused() > 0 || preview.alreadyConnected());
        }
        return new CablePreviewInfo(cableRouteMode, 0, 0, false);
    }

    private void sendQueueAction(int actionId) {
        if (corePos == null) return;
        PacketDistributor.sendToServer(new NexusPackets.RtsQueueActionPayload(corePos, actionId));
    }

    private boolean isOverHud(double mx, double my) {
        if (my <= TOP_BAR_H + 2) return true;
        return my >= dockY - 22 && mx >= dockX - 2 && mx <= dockX + dockW + 2;
    }

    private void updateRaycastAndPreview(double mouseX, double mouseY) {
        if (isOverHud(mouseX, mouseY)) {
            if (!dragging) {
                hoverPos = null;
                previewBlocks.clear();
                previewEntries.clear();
                lastOverlapCount = 0;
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
        lastOverlapCount = 0;
        if (hoverPos == null) return;

        if (activeTab == 0) {
            BlockState sel = getSelectedBlockState();
            if (sel != null && sel.getBlock() instanceof ShieldGateBlock) {
                BlockPos snapped = trySnapGatePreview(hoverPos);
                previewBlocks.add(snapped);
                previewEntries.add(new RtsBlueprints.BlockEntry(snapped, sel, false));
                lastOverlapCount = countOverlapsWithNexus();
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
        lastOverlapCount = countOverlapsWithNexus();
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
            mc.player.displayClientMessage(Component.translatable("gui.basenexus.rts.msg.no_core"), true);
            return;
        }
        if (activeTab == 6) {
            if (!ModIntegrations.hasDefenseTurrets() || cachedTurretIds.isEmpty()) {
                mc.player.displayClientMessage(Component.translatable("gui.basenexus.rts.msg.no_tacz_mod"), true);
                return;
            }
            if (cachedGuns.isEmpty()) {
                mc.player.displayClientMessage(Component.translatable("gui.basenexus.rts.msg.no_tacz_gun"), true);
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
                mc.player.displayClientMessage(Component.translatable("gui.basenexus.rts.msg.collision", lastOverlapCount), true);
                return;
            }
            BlockPos anchor = hoverPos.immutable();
            PacketDistributor.sendToServer(new NexusPackets.RtsBlueprintBuildPayload(
                    corePos, anchor, selectedBlueprintId, blueprintRot,
                    selectedPresetIdx, cableRouteMode, upgradeInPlace));
            var def = RtsBlueprints.byId(selectedBlueprintId);
            pushUndoBatch(new PlacementBatch(true, anchor, selectedBlueprintId, blueprintRot,
                    selectedPresetIdx, cableRouteMode, upgradeInPlace, null,
                    new ArrayList<>(previewBlocks), def.label()));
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
            mc.player.displayClientMessage(Component.translatable("gui.basenexus.rts.msg.blocked"), true);
            return;
        }
        ResourceLocation blockId = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        PacketDistributor.sendToServer(new NexusPackets.RtsBuildBatchPayload(corePos, validList, blockId));
        pushUndoBatch(new PlacementBatch(false, validList.get(0), -1, 0, selectedPresetIdx,
                cableRouteMode, false, blockId, validList, state.getBlock().getName().getString()));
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
        if (keyCode == GLFW.GLFW_KEY_Z && (modifiers & GLFW.GLFW_MOD_CONTROL) != 0) {
            undoLastBatch();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_Y && (modifiers & GLFW.GLFW_MOD_CONTROL) != 0) {
            redoLastBatch();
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

        // 1. Top Tactical Status Bar
        g.fill(0, 0, this.width, TOP_BAR_H, NexusUiKit.BG_PANEL);
        g.fill(0, TOP_BAR_H - 1, this.width, TOP_BAR_H, NexusUiKit.CYAN);
        g.fill(0, TOP_BAR_H - 2, this.width, TOP_BAR_H - 1, NexusUiKit.withAlpha(NexusUiKit.CYAN, 70));

        Minecraft mc = Minecraft.getInstance();
        g.drawString(this.font, buildCoreStatusLine(mc), 10, 6, NexusUiKit.TEXT_PRIMARY, true);
        Component rotText = Component.translatable("gui.basenexus.rts.rot_zoom",
                blueprintRot * 90, Math.round(RtsBuilderCameraHandler.getZoom()));
        g.drawString(this.font, rotText, this.width - this.font.width(rotText) - 10, 6, NexusUiKit.CYAN, true);
        g.drawCenteredString(this.font, Component.translatable("gui.basenexus.rts.controls_hint"),
                this.width / 2, 20, NexusUiKit.TEXT_SECONDARY);

        // 2. Collision warning banner BEFORE confirm (top-center)
        if (!isOverHud(mouseX, mouseY) && lastOverlapCount > 0) {
            Component warn = Component.translatable("gui.basenexus.rts.collision_banner", lastOverlapCount);
            int bw = this.font.width(warn) + 24;
            int bx = (this.width - bw) / 2;
            int by = TOP_BAR_H + 8;
            NexusUiKit.drawSubPanelWithBrackets(g, bx, by, bw, 20, NexusUiKit.ALERT, NexusUiKit.ALERT);
            g.fill(bx + 1, by + 1, bx + bw - 1, by + 19, NexusUiKit.withAlpha(NexusUiKit.ALERT, 48));
            g.drawCenteredString(this.font, warn, this.width / 2, by + 6, NexusUiKit.ALERT);
        }

        // 3. Bottom Nexus Command Dock
        NexusUiKit.drawPanel(g, dockX, dockY, dockW, DOCK_H, NexusUiKit.CYAN);

        // Crisp Blueprint Info Card + Live Supply Depot Checklist strip (y+46..y+71)
        NexusUiKit.drawSubPanel(g, dockX + 6, dockY + 46, dockW - 12, 25, NexusUiKit.BORDER_SUBTLE);
        renderInfoCard(g);

        // 4. Right-side floating Wire & FE-balance preview card when hovering world
        if (hoverPos != null && !isOverHud(mouseX, mouseY) && activeTab >= 1 && activeTab <= 5) {
            renderCableAndFePreviewCard(g, hoverPos);
        }

        super.render(g, mouseX, mouseY, partialTick);

        // Manual Nexus Device icon strip (Manual -> SINGLE)
        DeviceSlot hoveredDev = null;
        if (activeTab == 0 && manualTool == ManualTool.SINGLE) {
            for (int i = 0; i < manualDevices.size(); i++) {
                DeviceSlot ds = manualDevices.get(i);
                int sx = devStartX + i * 24;
                boolean sel = (i == selectedDeviceIdx);
                boolean hov = mouseX >= sx && mouseX < sx + 22 && mouseY >= devY && mouseY < devY + 22;
                g.fill(sx, devY, sx + 22, devY + 22, sel ? 0xFF143448 : NexusUiKit.BG_SLOT);
                g.renderOutline(sx, devY, 22, 22, sel ? NexusUiKit.CYAN : (hov ? NexusUiKit.BORDER_HOVER : NexusUiKit.BORDER_STEEL));
                g.renderItem(ds.icon(), sx + 3, devY + 3);
                if (hov) hoveredDev = ds;
            }
        }

        // Cursor summary badge
        if (!isOverHud(mouseX, mouseY) && !previewBlocks.isEmpty()) {
            int validCnt = 0;
            for (BlockPos bp : previewBlocks) {
                if (isValidPlacement(bp)) validCnt++;
            }
            Component modeLbl = activeTab == 0 ? manualTool.labelComponent()
                    : (activeTab == 6 ? Component.translatable("gui.basenexus.rts.tab.tacz")
                    : (activeTab == 7 && !nearCoreDevices.isEmpty()
                    ? nearCoreDevices.get(Math.min(selectedNearCoreIdx, nearCoreDevices.size() - 1)).icon().getHoverName()
                    : RtsBlueprints.byId(selectedBlueprintId).displayName()));
            int badgeCol = lastOverlapCount > 0 ? NexusUiKit.ALERT : (validCnt > 0 ? NexusUiKit.CYAN : NexusUiKit.ALERT);
            Component badge = lastOverlapCount > 0
                    ? Component.translatable("gui.basenexus.rts.cursor_overlap", modeLbl, lastOverlapCount)
                    : Component.translatable("gui.basenexus.rts.cursor_count", modeLbl, validCnt, previewBlocks.size());
            g.drawString(this.font, badge, mouseX + 12, mouseY + 12, badgeCol, true);
        }
        if (hoveredDev != null) {
            g.renderTooltip(this.font, hoveredDev.icon().getHoverName(), mouseX, mouseY);
        }
    }

    private void renderInfoCard(GuiGraphics g) {
        int ix = dockX + 10;
        int iy = dockY + 49;
        if (activeTab == 6) {
            Component info = ModIntegrations.hasDefenseTurrets()
                    ? Component.translatable("gui.basenexus.rts.info.tacz", cachedTurretIds.size(), cachedGuns.size())
                    : Component.translatable("gui.basenexus.rts.info.no_tacz");
            g.drawString(this.font, info, ix, iy + 4,
                    ModIntegrations.hasDefenseTurrets() ? NexusUiKit.CYAN : NexusUiKit.ALERT, false);
        } else if (activeTab == 7) {
            g.drawString(this.font, Component.translatable("basenexus.rts.near_core_only"), ix, iy + 4, NexusUiKit.OK, false);
        } else if (activeTab > 0) {
            var def = RtsBlueprints.byId(selectedBlueprintId);
            var preset = RtsBlueprints.MaterialPreset.byIdx(selectedPresetIdx);
            g.drawString(this.font, Component.translatable("gui.basenexus.rts.info.blueprint",
                    def.displayName(), preset.displayName(), Math.round(preset.maxHp)), ix, iy, NexusUiKit.CYAN, false);
            g.drawString(this.font, def.displayHint(), ix, iy + 10, NexusUiKit.TEXT_SECONDARY, false);

            // Live Supply Depot checklist badge (right side of info strip)
            if (cachedHaveWall >= 0) {
                int deficit = Math.max(0, cachedNeedWall - cachedHaveWall);
                boolean ok = deficit == 0;
                Component matTxt = ok
                        ? Component.translatable("gui.basenexus.rts.depot.ok", cachedHaveWall, cachedNeedWall)
                        : Component.translatable("gui.basenexus.rts.depot.missing", cachedHaveWall, cachedNeedWall, deficit);
                int mw = this.font.width(matTxt);
                int mx = dockX + dockW - 12 - mw;
                g.fill(mx - 4, iy - 1, mx + mw + 2, iy + 10,
                        NexusUiKit.withAlpha(ok ? NexusUiKit.OK : NexusUiKit.ALERT, 36));
                g.renderOutline(mx - 4, iy - 1, mw + 6, 11,
                        NexusUiKit.withAlpha(ok ? NexusUiKit.OK : NexusUiKit.ALERT, 175));
                g.drawString(this.font, matTxt, mx, iy + 1, ok ? NexusUiKit.OK : NexusUiKit.ALERT, false);
                if (cachedTotalNeed > cachedNeedWall) {
                    Component totTxt = Component.translatable("gui.basenexus.rts.depot.total", cachedTotalNeed);
                    g.drawString(this.font, totTxt, dockX + dockW - 12 - this.font.width(totTxt), iy + 11,
                            NexusUiKit.TEXT_SECONDARY, false);
                }
            }
        } else if (manualTool == ManualTool.SINGLE) {
            g.drawString(this.font, Component.translatable("gui.basenexus.rts.info.manual_single"), ix, iy + 4, NexusUiKit.CYAN, false);
        } else {
            var preset = RtsBlueprints.MaterialPreset.byIdx(selectedPresetIdx);
            g.drawString(this.font, Component.translatable("gui.basenexus.rts.info.manual_preset", preset.displayName()),
                    ix, iy + 4, NexusUiKit.CYAN, false);
        }
    }

    private void renderCableAndFePreviewCard(GuiGraphics g, BlockPos targetPos) {
        CablePreviewInfo info = computeCablePreview(targetPos);
        int cw = 152;
        int ch = 46;
        int cx = this.width - cw - 8;
        int cy = TOP_BAR_H + 8;

        int wireColor = switch (info.routeMode()) {
            case AutoCableRouter.ROUTE_UNDERGROUND -> NexusUiKit.CYAN;
            case AutoCableRouter.ROUTE_OVERHEAD_POLES -> NexusUiKit.AMBER;
            case AutoCableRouter.ROUTE_SURFACE_CABLE -> NexusUiKit.OK;
            case AutoCableRouter.ROUTE_HYBRID -> NexusUiKit.BIO;
            default -> NexusUiKit.TEXT_SECONDARY;
        };
        String modeKey = switch (info.routeMode()) {
            case AutoCableRouter.ROUTE_UNDERGROUND -> "basenexus.rts.cable_mode.underground";
            case AutoCableRouter.ROUTE_OVERHEAD_POLES -> "basenexus.rts.cable_mode.poles";
            case AutoCableRouter.ROUTE_SURFACE_CABLE -> "basenexus.rts.cable_mode.surface";
            case AutoCableRouter.ROUTE_HYBRID -> "basenexus.rts.cable_mode.hybrid";
            default -> "basenexus.rts.cable_mode.auto";
        };

        NexusUiKit.drawSubPanelWithBrackets(g, cx, cy, cw, ch, wireColor, wireColor);
        g.drawString(this.font, Component.translatable("gui.basenexus.rts.preview.header"), cx + 6, cy + 5, wireColor, false);
        g.drawString(this.font, Component.translatable("gui.basenexus.rts.preview.wire",
                Component.translatable(modeKey), info.plannedBlocks()), cx + 6, cy + 16, NexusUiKit.TEXT_PRIMARY, false);
        int feCol = info.feDeltaPerTick() < 0 ? NexusUiKit.AMBER : NexusUiKit.OK;
        String feStr = (info.feDeltaPerTick() >= 0 ? "+" : "") + info.feDeltaPerTick() + " FE/t";
        g.drawString(this.font, Component.translatable("gui.basenexus.rts.preview.fe", feStr), cx + 6, cy + 27, feCol, false);
        if (info.reusedExisting()) {
            g.drawString(this.font, Component.translatable("gui.basenexus.rts.preview.reused"), cx + 6, cy + 36, NexusUiKit.OK, false);
        }
    }

    private Component buildCoreStatusLine(Minecraft mc) {
        int queueCount = RtsBuilderCameraHandler.getQueuedPositions().size();
        if (corePos == null || mc.level == null) {
            return Component.translatable("gui.basenexus.rts.status.no_core", queueCount);
        }
        if (mc.level.getBlockEntity(corePos) instanceof BaseCoreBlockEntity core) {
            Component stateComp = Component.translatable(core.isDestroyed() ? "gui.basenexus.terminal.state.destroyed"
                    : (core.isBroken() ? "gui.basenexus.terminal.state.broken"
                    : (core.isSiegeMode() ? "gui.basenexus.terminal.state.siege" : "gui.basenexus.rts.status.online")));
            return Component.translatable("gui.basenexus.rts.status.core",
                    core.getTier(), stateComp,
                    NexusUiKit.fmtFe(core.getEnergyStored()), NexusUiKit.fmtFe(core.getMaxEnergy()),
                    core.getShieldRadius(), queueCount);
        }
        return Component.translatable("gui.basenexus.rts.status.unloaded", corePos.toShortString(), queueCount);
    }

    private static String trimText(String s, int max) {
        return s.length() > max ? s.substring(0, max - 1) + "…" : s;
    }
}
