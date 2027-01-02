package com.basenexus.client;

import com.basenexus.block.BaseCoreBlockEntity;
import com.basenexus.block.PowerCircuit;
import com.basenexus.client.ui.NexusUiKit;
import com.basenexus.client.ui.NexusUiKit.TacticalButton;
import com.basenexus.item.BaseModuleItem.ModuleType;
import com.basenexus.menu.ControlTerminalMenu;
import com.basenexus.network.NexusPackets;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;

/**
 * Overhauled Control Terminal screen using NexusUiKit ("Nexus Tactical Dark").
 * 4 clean tabs: Overview/Shield, Power Grid & Breakers, Modules/Cooling, Allies/IFF.
 * Preserves exact AbstractContainerMenu slot coordinates (modules 340+c*19,26+r*19; inv 188+c*18,138+r*18; hotbar 188+c*18,196).
 */
public class ControlTerminalScreen extends AbstractContainerScreen<ControlTerminalMenu> {
    private static final int TAB_OVERVIEW = 0;
    private static final int TAB_GRID = 1;
    private static final int TAB_COOLING = 2;
    private static final int TAB_ALLIES = 3;

    private static final float FADE_IN_MS = 140.0F;
    private final long openTimestampMs;

    private int activeTab = TAB_OVERVIEW;
    private boolean gridMapMode = false;
    private boolean expandedRadarOpen = false;
    private TacticalTableScreen.ThreatGridData cachedGrid =
            new TacticalTableScreen.ThreatGridData(BlockPos.ZERO, 64, List.of(), List.of());
    private int gridScanCooldown = 0;

    private List<NexusPackets.AllyEntry> allies = new ArrayList<>();
    private List<NexusPackets.AllyEntry> candidates = new ArrayList<>();
    private List<NexusPackets.RadarBlip> radarBlips = new ArrayList<>();

    private final TacticalButton[] tabButtons = new TacticalButton[4];
    private final List<Button> overviewWidgets = new ArrayList<>();
    private final List<Button> gridWidgets = new ArrayList<>();
    private final List<Button> coolingWidgets = new ArrayList<>();
    private final List<Button> allyWidgets = new ArrayList<>();
    private final TacticalButton[] moduleToggleButtons = new TacticalButton[ModuleType.values().length];
    private final TacticalButton[] circuitButtons = new TacticalButton[PowerCircuit.values().length];

    private TacticalButton btnGridToggle;
    private TacticalButton btnExpandRadar;
    private TacticalButton btnBreakerA;
    private TacticalButton btnBreakerB;
    private TacticalButton btnSarcophagus;
    private TacticalButton btnSilentRunning;
    private TacticalButton btnSiege;
    private TacticalButton btnShieldToggle;
    private TacticalButton btnStrictWall;
    private TacticalButton btnCloseExpanded;
    private TacticalButton[] shapeButtons = new TacticalButton[3];

    public ControlTerminalScreen(ControlTerminalMenu menu, Inventory inv, Component title) {
        super(menu, inv, title);
        this.imageWidth = 510;
        this.imageHeight = 224;
        this.inventoryLabelX = 188;
        this.inventoryLabelY = 126;
        this.openTimestampMs = System.currentTimeMillis();
    }

    public void updateSyncData(BlockPos corePos, List<NexusPackets.AllyEntry> allies,
                               List<NexusPackets.AllyEntry> candidates, List<NexusPackets.RadarBlip> blips) {
        this.allies = new ArrayList<>(allies);
        this.candidates = new ArrayList<>(candidates);
        this.radarBlips = new ArrayList<>(blips);
        if (activeTab == TAB_ALLIES) {
            rebuildAllyWidgets();
        }
    }

    @Override
    protected void init() {
        super.init();
        overviewWidgets.clear();
        gridWidgets.clear();
        coolingWidgets.clear();
        allyWidgets.clear();

        int x = leftPos;
        int y = topPos;

        // Left Radar header buttons
        btnGridToggle = addRenderableWidget(NexusUiKit.button(x + 82, y + 6, 19, 14,
                Component.literal("⊞"),
                b -> {
                    gridMapMode = !gridMapMode;
                    if (gridMapMode) refreshGridData();
                    btnGridToggle.setSelected(gridMapMode);
                }, NexusUiKit.CYAN, Component.translatable("gui.basenexus.grid_map.toggle")));
        btnGridToggle.setSelected(gridMapMode);

        btnExpandRadar = addRenderableWidget(NexusUiKit.button(x + 103, y + 6, 19, 14,
                Component.literal("⤢"),
                b -> {
                    expandedRadarOpen = !expandedRadarOpen;
                    if (expandedRadarOpen) refreshGridData();
                    refreshTabVisibility();
                }, NexusUiKit.CYAN, Component.translatable("gui.basenexus.terminal.radar_expand")));

        addRenderableWidget(NexusUiKit.button(x + 8, y + 142, 55, 16,
                Component.translatable("gui.basenexus.terminal.scan"),
                b -> sendAction(12), NexusUiKit.CYAN,
                Component.translatable("gui.basenexus.terminal.scan.tooltip")));
        addRenderableWidget(NexusUiKit.button(x + 67, y + 142, 55, 16,
                Component.translatable("gui.basenexus.terminal.eject"),
                b -> sendAction(11), NexusUiKit.AMBER,
                Component.translatable("gui.basenexus.terminal.eject.tooltip")));

        // 4 Clean Tabs across center header
        String[] tabKeys = {
                "gui.basenexus.terminal.tab.overview",
                "gui.basenexus.terminal.tab.grid",
                "gui.basenexus.terminal.tab.cooling",
                "gui.basenexus.terminal.tab.allies"
        };
        int[] tabAccents = {NexusUiKit.CYAN, NexusUiKit.AMBER, NexusUiKit.CYAN, NexusUiKit.OK};
        int tabX = x + 132;
        int tabW = 49;
        for (int i = 0; i < 4; i++) {
            final int ti = i;
            TacticalButton tb = NexusUiKit.button(tabX + i * (tabW + 2), y + 21, tabW, 15,
                    Component.translatable(tabKeys[i]), b -> switchTab(ti), tabAccents[i]);
            tb.setTabStyle(true);
            tabButtons[i] = addRenderableWidget(tb);
        }

        // === TAB 0: OVERVIEW / SHIELD ===
        shapeButtons[0] = track(overviewWidgets, NexusUiKit.button(x + 132, y + 84, 41, 15,
                Component.translatable("gui.basenexus.tactical.shape_sphere"), b -> sendAction(1), NexusUiKit.CYAN));
        shapeButtons[1] = track(overviewWidgets, NexusUiKit.button(x + 175, y + 84, 31, 15,
                Component.translatable("gui.basenexus.tactical.shape_cube"), b -> sendAction(2), NexusUiKit.CYAN));
        shapeButtons[2] = track(overviewWidgets, NexusUiKit.button(x + 208, y + 84, 45, 15,
                Component.translatable("gui.basenexus.tactical.shape_contour"), b -> sendAction(3), NexusUiKit.CYAN));
        btnStrictWall = track(overviewWidgets, NexusUiKit.button(x + 255, y + 84, 79, 15,
                Component.translatable("gui.basenexus.terminal.wall_strict"), b -> sendAction(8), NexusUiKit.AMBER));

        track(overviewWidgets, NexusUiKit.button(x + 132, y + 101, 45, 15,
                Component.translatable("gui.basenexus.terminal.gates_open"), b -> sendAction(5), NexusUiKit.OK));
        track(overviewWidgets, NexusUiKit.button(x + 179, y + 101, 43, 15,
                Component.translatable("gui.basenexus.terminal.gates_auto"), b -> sendAction(6), NexusUiKit.AMBER));
        track(overviewWidgets, NexusUiKit.button(x + 224, y + 101, 45, 15,
                Component.translatable("gui.basenexus.terminal.gates_lock"), b -> sendAction(7), NexusUiKit.ALERT));
        btnShieldToggle = track(overviewWidgets, NexusUiKit.button(x + 271, y + 101, 63, 15,
                Component.translatable("gui.basenexus.terminal.shield_on"), b -> sendAction(10), NexusUiKit.CYAN));

        btnSiege = track(overviewWidgets, NexusUiKit.button(x + 132, y + 118, 52, 15,
                Component.translatable("gui.basenexus.terminal.siege"), b -> sendAction(16), NexusUiKit.AMBER,
                Component.translatable("gui.basenexus.siege.tooltip")));
        track(overviewWidgets, NexusUiKit.button(x + 186, y + 118, 52, 15,
                Component.translatable("gui.basenexus.terminal.biopulse"), b -> sendAction(17), NexusUiKit.BIO,
                Component.translatable("gui.basenexus.terminal.biopulse.tooltip")));
        track(overviewWidgets, NexusUiKit.button(x + 240, y + 118, 48, 15,
                Component.translatable("gui.basenexus.terminal.self_destruct"), b -> sendAction(40), NexusUiKit.ALERT,
                Component.translatable("gui.basenexus.terminal.self_destruct.tooltip")));
        track(overviewWidgets, NexusUiKit.button(x + 290, y + 118, 44, 15,
                Component.translatable("gui.basenexus.terminal.abort"), b -> sendAction(41), NexusUiKit.OK,
                Component.translatable("gui.basenexus.terminal.abort.tooltip")));

        btnSarcophagus = track(overviewWidgets, NexusUiKit.button(x + 408, y + 102, 94, 18,
                Component.translatable("gui.basenexus.terminal.sarcophagus"), b -> sendAction(19), NexusUiKit.ALERT,
                Component.translatable("gui.basenexus.terminal.sarcophagus.tooltip")));
        btnSilentRunning = track(overviewWidgets, NexusUiKit.button(x + 408, y + 123, 94, 18,
                Component.translatable("gui.basenexus.terminal.silent"), b -> sendAction(56), NexusUiKit.CYAN,
                Component.translatable("gui.basenexus.terminal.silent.tooltip")));

        // === TAB 1: POWER GRID & BREAKERS ===
        PowerCircuit[] circuits = PowerCircuit.values();
        String[] circuitKeys = {
                "gui.basenexus.terminal.circuit.shield",
                "gui.basenexus.terminal.circuit.defense",
                "gui.basenexus.terminal.circuit.climate",
                "gui.basenexus.terminal.circuit.industry"
        };
        for (int i = 0; i < circuits.length; i++) {
            final int actId = 50 + i;
            int col = i % 2;
            int row = i / 2;
            circuitButtons[i] = track(gridWidgets, NexusUiKit.button(
                    x + 132 + col * 102, y + 86 + row * 21, 99, 18,
                    Component.translatable(circuitKeys[i]), b -> sendAction(actId), NexusUiKit.AMBER,
                    Component.translatable("gui.basenexus.terminal.circuit.tooltip")));
        }

        btnBreakerA = track(gridWidgets, NexusUiKit.button(x + 408, y + 48, 94, 20,
                Component.translatable("gui.basenexus.terminal.breaker_a"), b -> sendAction(54), NexusUiKit.AMBER,
                Component.translatable("gui.basenexus.terminal.breaker_a.tooltip")));
        btnBreakerB = track(gridWidgets, NexusUiKit.button(x + 408, y + 72, 94, 20,
                Component.translatable("gui.basenexus.terminal.breaker_b"), b -> sendAction(55), NexusUiKit.AMBER,
                Component.translatable("gui.basenexus.terminal.breaker_b.tooltip")));

        // === TAB 2: MODULES / COOLING ===
        ModuleType[] types = ModuleType.values();
        for (int i = 0; i < types.length; i++) {
            final int actionId = 20 + i;
            ModuleType type = types[i];
            TacticalButton btn = NexusUiKit.button(x + 408, y + 36 + i * 17, 94, 16,
                    getModuleLabel(type), b -> sendAction(actionId), NexusUiKit.CYAN,
                    Component.translatable("gui.basenexus.module." + type.name().toLowerCase() + ".desc"));
            moduleToggleButtons[i] = track(coolingWidgets, btn);
        }

        // Expanded radar close button (centered overlay)
        int rx = x + (imageWidth - 216) / 2;
        int ry = y + 8;
        btnCloseExpanded = addRenderableWidget(NexusUiKit.button(rx + 194, ry + 3, 18, 13,
                Component.literal("×"), b -> {
                    expandedRadarOpen = false;
                    refreshTabVisibility();
                }, NexusUiKit.ALERT));
        btnCloseExpanded.visible = false;

        rebuildAllyWidgets();
        refreshDynamicStates();
        refreshTabVisibility();
    }

    private <T extends Button> T track(List<Button> group, T widget) {
        group.add(widget);
        return addRenderableWidget(widget);
    }

    private void switchTab(int tab) {
        this.activeTab = tab;
        if (tab == TAB_ALLIES) {
            rebuildAllyWidgets();
        }
        refreshDynamicStates();
        refreshTabVisibility();
    }

    private void refreshTabVisibility() {
        for (int i = 0; i < 4; i++) {
            if (tabButtons[i] != null) {
                tabButtons[i].setSelected(activeTab == i);
                tabButtons[i].visible = !expandedRadarOpen;
            }
        }
        for (Button b : overviewWidgets) b.visible = !expandedRadarOpen && activeTab == TAB_OVERVIEW;
        for (Button b : gridWidgets) b.visible = !expandedRadarOpen && activeTab == TAB_GRID;
        for (Button b : coolingWidgets) {
            b.visible = false; // managed per installed status below
        }
        for (Button b : allyWidgets) b.visible = !expandedRadarOpen && activeTab == TAB_ALLIES;

        if (!expandedRadarOpen && activeTab == TAB_COOLING) {
            refreshModuleButtons();
        }
        if (btnCloseExpanded != null) {
            btnCloseExpanded.visible = expandedRadarOpen;
        }
        if (btnExpandRadar != null) {
            btnExpandRadar.setSelected(expandedRadarOpen);
        }
    }

    private static Component getModuleLabel(ModuleType type) {
        return Component.translatable("gui.basenexus.terminal.mod." + type.name().toLowerCase());
    }

    private void refreshModuleButtons() {
        ModuleType[] types = ModuleType.values();
        int visibleRow = 0;
        for (int i = 0; i < types.length; i++) {
            TacticalButton btn = moduleToggleButtons[i];
            if (btn == null) continue;
            ModuleType type = types[i];
            boolean installed = menu.isCoreLinked() && menu.isModuleInstalled(type);
            boolean show = !expandedRadarOpen && activeTab == TAB_COOLING && installed && visibleRow < 10;
            btn.visible = show;
            btn.active = installed;
            if (show) {
                btn.setY(topPos + 34 + visibleRow * 17);
                boolean enabled = menu.isModuleEnabled(type);
                btn.setSelected(enabled);
                btn.setAccent(enabled ? NexusUiKit.OK : NexusUiKit.ALERT);
                Component state = Component.translatable(enabled
                        ? "gui.basenexus.terminal.on" : "gui.basenexus.terminal.off");
                btn.setMessage(Component.empty().append(getModuleLabel(type)).append(": ").append(state));
                visibleRow++;
            }
        }
    }

    private void rebuildAllyWidgets() {
        for (Button b : allyWidgets) {
            removeWidget(b);
        }
        allyWidgets.clear();
        int x = leftPos;
        int y = topPos;

        int slot = 0;
        for (NexusPackets.AllyEntry ally : allies) {
            if (slot >= 10) break;
            int bx;
            int by;
            int bw;
            if (slot < 4) {
                int col = slot % 2;
                int row = slot / 2;
                bx = x + 132 + col * 102;
                by = y + 96 + row * 19;
                bw = 99;
            } else {
                bx = x + 408;
                by = y + 36 + (slot - 4) * 18;
                bw = 94;
            }
            TacticalButton b = NexusUiKit.button(bx, by, bw, 16,
                    Component.literal("[-] " + ally.name()),
                    btn -> PacketDistributor.sendToServer(
                            new NexusPackets.TerminalAllyPayload(menu.getCorePos(), ally.uuid(), false)),
                    NexusUiKit.ALERT,
                    Component.translatable("gui.basenexus.terminal.ally_remove.tooltip"));
            b.visible = !expandedRadarOpen && activeTab == TAB_ALLIES;
            allyWidgets.add(addRenderableWidget(b));
            slot++;
        }
        for (NexusPackets.AllyEntry cand : candidates) {
            if (slot >= 10) break;
            int bx;
            int by;
            int bw;
            if (slot < 4) {
                int col = slot % 2;
                int row = slot / 2;
                bx = x + 132 + col * 102;
                by = y + 96 + row * 19;
                bw = 99;
            } else {
                bx = x + 408;
                by = y + 36 + (slot - 4) * 18;
                bw = 94;
            }
            TacticalButton b = NexusUiKit.button(bx, by, bw, 16,
                    Component.literal("[+] " + cand.name()),
                    btn -> PacketDistributor.sendToServer(
                            new NexusPackets.TerminalAllyPayload(menu.getCorePos(), cand.uuid(), true)),
                    NexusUiKit.OK,
                    Component.translatable("gui.basenexus.terminal.ally_add.tooltip"));
            b.visible = !expandedRadarOpen && activeTab == TAB_ALLIES;
            allyWidgets.add(addRenderableWidget(b));
            slot++;
        }
    }

    private void sendAction(int id) {
        PacketDistributor.sendToServer(new NexusPackets.TerminalActionPayload(menu.getCorePos(), id));
    }

    @Override
    protected void containerTick() {
        super.containerTick();
        refreshDynamicStates();
        if (gridMapMode || expandedRadarOpen) {
            if (gridScanCooldown <= 0) {
                refreshGridData();
                gridScanCooldown = 10;
            } else {
                gridScanCooldown--;
            }
        }
    }

    private void refreshDynamicStates() {
        int shape = menu.getShapeMode();
        for (int i = 0; i < 3; i++) {
            if (shapeButtons[i] != null) shapeButtons[i].setSelected(shape == i);
        }
        if (btnStrictWall != null) {
            btnStrictWall.setSelected(menu.isStrictWall());
            btnStrictWall.setMessage(Component.translatable(menu.isStrictWall()
                    ? "gui.basenexus.terminal.wall_strict" : "gui.basenexus.terminal.wall_allies"));
        }
        if (btnShieldToggle != null) {
            boolean on = menu.isShieldActive();
            btnShieldToggle.setSelected(on);
            btnShieldToggle.setAccent(on ? NexusUiKit.OK : NexusUiKit.ALERT);
            btnShieldToggle.setMessage(Component.translatable(on
                    ? "gui.basenexus.terminal.shield_on" : "gui.basenexus.terminal.shield_off"));
        }
        if (btnSarcophagus != null) {
            boolean on = menu.isSarcophagusActive();
            btnSarcophagus.setSelected(on);
            btnSarcophagus.setMessage(Component.translatable(on
                    ? "gui.basenexus.terminal.sarcophagus_on" : "gui.basenexus.terminal.sarcophagus"));
        }
        if (btnSilentRunning != null) {
            boolean on = menu.isSilentRunningActive();
            btnSilentRunning.setSelected(on);
            btnSilentRunning.setMessage(Component.translatable(on
                    ? "gui.basenexus.terminal.silent_on" : "gui.basenexus.terminal.silent"));
        }
        if (btnSiege != null) {
            boolean od = menu.isOverdriveSiege();
            boolean sg = menu.isSiegeActive();
            btnSiege.setSelected(sg || od);
            btnSiege.setAccent(od ? NexusUiKit.ALERT : NexusUiKit.AMBER);
            btnSiege.setMessage(Component.translatable(od
                    ? "gui.basenexus.terminal.siege_overdrive"
                    : (sg ? "gui.basenexus.terminal.siege_on" : "gui.basenexus.terminal.siege")));
        }

        boolean blackout = menu.isCoreLinked() && menu.isBlackoutActive();
        PowerCircuit[] circuits = PowerCircuit.values();
        String[] circuitKeys = {
                "gui.basenexus.terminal.circuit.shield",
                "gui.basenexus.terminal.circuit.defense",
                "gui.basenexus.terminal.circuit.climate",
                "gui.basenexus.terminal.circuit.industry"
        };
        for (int i = 0; i < circuits.length; i++) {
            TacticalButton btn = circuitButtons[i];
            if (btn == null) continue;
            btn.active = menu.isCoreLinked() && !blackout;
            boolean on = menu.isCoreLinked() && menu.isCircuitEnabled(circuits[i]);
            btn.setSelected(on);
            btn.setAccent(on ? NexusUiKit.OK : NexusUiKit.ALERT);
            btn.setMessage(Component.empty()
                    .append(Component.translatable(circuitKeys[i]))
                    .append(": ")
                    .append(Component.translatable(on ? "gui.basenexus.terminal.on" : "gui.basenexus.terminal.off")));
        }

        if (btnBreakerA != null && btnBreakerB != null) {
            btnBreakerA.active = blackout && !menu.isSoloRestartActive();
            btnBreakerB.active = blackout && menu.isBreaker1Flipped() && !menu.isSoloRestartActive();
            btnBreakerA.setLocked(!blackout);
            btnBreakerB.setLocked(!blackout);
            if (menu.isSoloRestartActive()) {
                btnBreakerA.setMessage(Component.translatable("gui.basenexus.terminal.breaker_wait", menu.getBreakerTimerSec()));
                btnBreakerB.setMessage(Component.translatable("gui.basenexus.terminal.breaker_busy"));
            } else {
                btnBreakerA.setSelected(menu.isBreaker1Flipped());
                btnBreakerA.setMessage(Component.translatable(menu.isBreaker1Flipped()
                        ? "gui.basenexus.terminal.breaker_a_armed" : "gui.basenexus.terminal.breaker_a"));
                btnBreakerB.setMessage(menu.isBreaker1Flipped()
                        ? Component.translatable("gui.basenexus.terminal.breaker_b_timer", menu.getBreakerTimerSec())
                        : Component.translatable("gui.basenexus.terminal.breaker_b"));
            }
        }

        if (activeTab == TAB_COOLING && !expandedRadarOpen) {
            refreshModuleButtons();
        }
    }

    private void refreshGridData() {
        Level level = Minecraft.getInstance().level;
        if (level == null) return;
        int range = Math.max(48, Math.max(menu.getRadius() + 24, 72));
        cachedGrid = TacticalTableScreen.scanThreatGrid(level, menu.getCorePos(), range);
    }

    private int getCoreAccentColor() {
        if (menu.isDestroyed() || menu.isBroken() || menu.isBlackoutActive()) return NexusUiKit.ALERT;
        if (menu.isOverdriveSiege() || menu.isSiegeActive() || menu.getOverheatPct() >= 75) return NexusUiKit.AMBER;
        if (menu.isSilentRunningActive()) return NexusUiKit.OK;
        return NexusUiKit.CYAN;
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        int x = leftPos;
        int y = topPos;
        int accent = getCoreAccentColor();

        // Main Nexus Tactical Dark chassis
        NexusUiKit.drawPanel(g, x, y, imageWidth, imageHeight, accent);

        // Dividers
        NexusUiKit.drawDividerV(g, x + 127, y + 6, imageHeight - 12);
        NexusUiKit.drawDividerV(g, x + 402, y + 6, imageHeight - 12);

        // Left radar scope
        if (gridMapMode) {
            TacticalTableScreen.drawThreatGridMap(g, x + 8, y + 24, 114, 114, cachedGrid,
                    menu.isCoreLinked(), menu.getRadius(), menu.getShapeMode(), menu.isShieldActive(), radarBlips);
        } else {
            drawTacticalRadar(g, x + 8, y + 24, 114, 114);
        }

        // Bottom-left telemetry summary card
        NexusUiKit.drawSubPanelWithBrackets(g, x + 8, y + 162, 114, 54, NexusUiKit.BORDER_STEEL, NexusUiKit.BORDER_STEEL);

        // Center live segmented gauges (always visible)
        float hpRatio = menu.getMaxCoreHp() > 0 ? menu.getCoreHp() / (float) menu.getMaxCoreHp() : 0.0F;
        NexusUiKit.drawSegmentedGauge(g, font, x + 132, y + 39, 202, 10,
                menu.getCoreHp(), menu.getMaxCoreHp(), 20,
                NexusUiKit.colorForRatio(hpRatio, false),
                Component.translatable("gui.basenexus.terminal.bar.hp").getString(),
                Math.min(menu.getCoreHp(), menu.getMaxCoreHp()) + "/" + menu.getMaxCoreHp());

        NexusUiKit.drawSegmentedGauge(g, font, x + 132, y + 50, 202, 10,
                menu.getShieldHp(), menu.getMaxShieldHp(), 20,
                menu.isShieldActive() ? NexusUiKit.CYAN : NexusUiKit.TEXT_DIM,
                Component.translatable("gui.basenexus.terminal.bar.shield").getString(),
                Math.min(menu.getShieldHp(), menu.getMaxShieldHp()) + "/" + menu.getMaxShieldHp());

        NexusUiKit.drawSegmentedGauge(g, font, x + 132, y + 61, 202, 10,
                menu.getEnergy(), menu.getMaxEnergy(), 20,
                NexusUiKit.AMBER,
                Component.translatable("gui.basenexus.terminal.bar.fe").getString(),
                NexusUiKit.fmtFe(menu.getEnergy()) + "/" + NexusUiKit.fmtFe(menu.getMaxEnergy()));

        float heatRatio = menu.getOverheatPct() / 100.0F;
        NexusUiKit.drawSegmentedGauge(g, font, x + 132, y + 72, 202, 10,
                menu.getOverheatPct(), 100, 20,
                NexusUiKit.colorForRatio(heatRatio, true),
                Component.translatable("gui.basenexus.terminal.bar.heat").getString(),
                menu.getOverheatPct() + "%");

        // Tab content backing panel
        NexusUiKit.drawSubPanel(g, x + 131, y + 83, 204, 51, NexusUiKit.BORDER_SUBTLE);

        // Right column panel
        NexusUiKit.drawSubPanelWithBrackets(g, x + 405, y + 20, 100, 196, NexusUiKit.BORDER_STEEL, accent);

        // Compact circuit status box left of player inventory
        NexusUiKit.drawSubPanel(g, x + 131, y + 137, 52, 77, NexusUiKit.BORDER_STEEL);
        PowerCircuit[] circuits = PowerCircuit.values();
        for (int i = 0; i < circuits.length; i++) {
            boolean on = menu.isCoreLinked() && menu.isCircuitEnabled(circuits[i]);
            int cy = y + 150 + i * 11;
            g.fill(x + 135, cy, x + 141, cy + 7, on ? NexusUiKit.OK : NexusUiKit.ALERT);
            g.renderOutline(x + 135, cy, 6, 7, NexusUiKit.BORDER_STEEL);
        }

        // Exact 3x3 Module slot frames (slots at 340+col*19, 26+row*19)
        int tier = Math.max(0, Math.min(BaseCoreBlockEntity.MAX_TIER, menu.getTier()));
        int unlocked = menu.isCoreLinked() ? BaseCoreBlockEntity.TIER_SLOTS[tier] : 0;
        for (int i = 0; i < 9; i++) {
            int col = i % 3;
            int row = i / 3;
            int sx = x + 339 + col * 19;
            int sy = y + 25 + row * 19;
            NexusUiKit.drawSlotFrame(g, sx, sy, i < unlocked, NexusUiKit.CYAN);
        }

        // Exact Player inventory slot frames (slots at 188+col*18, 138+row*18 and 188+col*18, 196)
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                NexusUiKit.drawSlotFrame(g, x + 187 + col * 18, y + 137 + row * 18, true, NexusUiKit.BORDER_STEEL);
            }
        }
        for (int col = 0; col < 9; col++) {
            NexusUiKit.drawSlotFrame(g, x + 187 + col * 18, y + 195, true, NexusUiKit.CYAN);
        }

        // Right-column thermal/coolant bar in Cooling tab
        if (activeTab == TAB_COOLING && !expandedRadarOpen) {
            NexusUiKit.drawSubPanel(g, x + 133, y + 86, 200, 45, NexusUiKit.BORDER_STEEL);
        }

        // Expanded Threat Radar overlay
        if (expandedRadarOpen) {
            int rx = x + (imageWidth - 216) / 2;
            int ry = y + 8;
            NexusUiKit.drawPanel(g, rx, ry, 216, 208, NexusUiKit.CYAN, false);
            NexusUiKit.drawHeaderBar(g, rx, ry, 216, 17, NexusUiKit.CYAN);
            TacticalTableScreen.drawThreatGridMap(g, rx + 10, ry + 22, 196, 162, cachedGrid,
                    menu.isCoreLinked(), menu.getRadius(), menu.getShapeMode(), menu.isShieldActive(), radarBlips);
        }
    }

    private void drawTacticalRadar(GuiGraphics g, int rx, int ry, int rw, int rh) {
        g.fill(rx, ry, rx + rw, ry + rh, 0xFF060E16);
        g.renderOutline(rx, ry, rw, rh, NexusUiKit.BORDER_STEEL);

        int cx = rx + rw / 2;
        int cy = ry + rh / 2;

        // Crosshair and concentric range ring
        g.fill(cx, ry + 2, cx + 1, ry + rh - 2, NexusUiKit.withAlpha(NexusUiKit.CYAN, 38));
        g.fill(rx + 2, cy, rx + rw - 2, cy + 1, NexusUiKit.withAlpha(NexusUiKit.CYAN, 38));
        for (int deg = 0; deg < 360; deg += 10) {
            double rad = Math.toRadians(deg);
            int px = cx + (int) Math.round(Math.cos(rad) * (rw * 0.25));
            int py = cy + (int) Math.round(Math.sin(rad) * (rh * 0.25));
            g.fill(px, py, px + 1, py + 1, NexusUiKit.withAlpha(NexusUiKit.CYAN, 40));
        }

        int maxRange = Math.max(16, menu.getRadius() + 20);
        int shieldPx = Math.max(8, Math.round((menu.getRadius() / (float) maxRange) * (rw * 0.46F)));
        int domeColor = menu.isShieldActive() ? NexusUiKit.CYAN : NexusUiKit.ALERT;
        if (menu.getShapeMode() == 1) {
            g.renderOutline(cx - shieldPx, cy - shieldPx, shieldPx * 2, shieldPx * 2, NexusUiKit.withAlpha(domeColor, 180));
        } else {
            for (int deg = 0; deg < 360; deg += 6) {
                double rad = Math.toRadians(deg);
                int px = cx + (int) Math.round(Math.cos(rad) * shieldPx);
                int py = cy + (int) Math.round(Math.sin(rad) * shieldPx);
                g.fill(px, py, px + 1, py + 1, NexusUiKit.withAlpha(domeColor, 185));
            }
        }

        // Sweep line
        double sweep = ((System.currentTimeMillis() % 3600L) / 3600.0D) * Math.PI * 2.0D;
        for (int r = 4; r <= rw / 2 - 4; r += 3) {
            int sx = cx + (int) Math.round(Math.cos(sweep) * r);
            int sy = cy + (int) Math.round(Math.sin(sweep) * r);
            g.fill(sx, sy, sx + 1, sy + 1, NexusUiKit.withAlpha(NexusUiKit.OK, 115));
        }

        // Core center beacon
        g.fill(cx - 2, cy - 2, cx + 3, cy + 3, NexusUiKit.CYAN);

        for (NexusPackets.RadarBlip b : radarBlips) {
            int bx = cx + Math.round((b.dx() / (float) maxRange) * (rw * 0.46F));
            int by = cy + Math.round((b.dz() / (float) maxRange) * (rh * 0.46F));
            bx = Math.max(rx + 3, Math.min(rx + rw - 4, bx));
            by = Math.max(ry + 3, Math.min(ry + rh - 4, by));
            int col = switch (b.kind()) {
                case 0 -> NexusUiKit.OK;
                case 1 -> NexusUiKit.AMBER;
                case 2 -> NexusUiKit.ALERT;
                case 3 -> NexusUiKit.BIO;
                default -> NexusUiKit.CYAN;
            };
            g.fill(bx - 1, by - 1, bx + 2, by + 2, col);
        }
        NexusUiKit.drawCornerBrackets(g, rx, ry, rw, rh, 5, NexusUiKit.CYAN);
    }

    private float getFadeProgress() {
        long elapsed = System.currentTimeMillis() - openTimestampMs;
        if (elapsed >= (long) FADE_IN_MS) return 1.0F;
        float t = Math.max(0.0F, Math.min(1.0F, elapsed / FADE_IN_MS));
        return 1.0F - (1.0F - t) * (1.0F - t);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        float fade = getFadeProgress();
        if (fade < 1.0F) {
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, fade);
            super.render(g, mouseX, mouseY, partialTick);
            g.flush();
            NexusUiKit.drawFadeInSweep(g, leftPos, topPos, imageWidth, imageHeight, fade, getCoreAccentColor());
        } else {
            super.render(g, mouseX, mouseY, partialTick);
        }
        renderTooltip(g, mouseX, mouseY);
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        g.drawString(font, gridMapMode
                ? Component.translatable("gui.basenexus.grid_map.short")
                : Component.translatable("gui.basenexus.terminal.radar"), 9, 9, NexusUiKit.CYAN, false);

        Component header = menu.isCoreLinked()
                ? Component.translatable(menu.isRemoteMode()
                        ? "gui.basenexus.terminal.header_remote" : "gui.basenexus.terminal.header_core",
                menu.getTier(), menu.getRadius(), menu.getGateCount())
                : Component.translatable("gui.basenexus.terminal.header_unlinked");
        g.drawString(font, header, 132, 9, getCoreAccentColor(), false);
        g.drawString(font, Component.translatable("gui.basenexus.terminal.modules"), 340, 12, NexusUiKit.TEXT_SECONDARY, false);

        // Threat & Modpack Telemetry (bottom-left)
        int mobs = 0;
        int bio = 0;
        for (NexusPackets.RadarBlip b : radarBlips) {
            if (b.kind() == 2) mobs++;
            else if (b.kind() == 3) bio++;
        }
        g.drawString(font, Component.translatable("gui.basenexus.terminal.threats", mobs + bio), 12, 166,
                (mobs + bio) > 0 ? NexusUiKit.AMBER : NexusUiKit.TEXT_PRIMARY, false);
        g.drawString(font, Component.translatable("gui.basenexus.terminal.bio_count", bio), 12, 178,
                bio > 0 ? NexusUiKit.BIO : NexusUiKit.TEXT_SECONDARY, false);
        boolean climateOn = menu.isModuleInstalled(ModuleType.CLIMATE) && menu.isModuleEnabled(ModuleType.CLIMATE);
        boolean cryoOn = menu.isModuleInstalled(ModuleType.CRYO) && menu.isModuleEnabled(ModuleType.CRYO);
        g.drawString(font, Component.translatable(climateOn
                        ? "gui.basenexus.terminal.climate_on" : "gui.basenexus.terminal.climate_off"),
                12, 190, climateOn ? NexusUiKit.OK : NexusUiKit.TEXT_DIM, false);
        g.drawString(font, Component.translatable(cryoOn
                        ? "gui.basenexus.terminal.cryo_on" : "gui.basenexus.terminal.cryo_off"),
                12, 202, cryoOn ? NexusUiKit.CYAN : NexusUiKit.TEXT_DIM, false);

        // Compact circuit legend next to inventory
        g.drawString(font, Component.translatable("gui.basenexus.terminal.grid_mini"), 135, 140, NexusUiKit.TEXT_SECONDARY, false);
        String[] shortKeys = {"gui.basenexus.terminal.c_shd", "gui.basenexus.terminal.c_def", "gui.basenexus.terminal.c_clm", "gui.basenexus.terminal.c_ind"};
        for (int i = 0; i < 4; i++) {
            g.drawString(font, Component.translatable(shortKeys[i]), 144, 150 + i * 11, NexusUiKit.TEXT_SECONDARY, false);
        }
        if (menu.isBlackoutActive()) {
            g.drawString(font, Component.translatable("gui.basenexus.terminal.blackout_short"), 135, 198, NexusUiKit.ALERT, false);
        } else if (menu.isBackupActive()) {
            g.drawString(font, Component.translatable("gui.basenexus.terminal.backup_short", menu.getBackupSec()), 135, 198, NexusUiKit.CYAN, false);
        } else {
            g.drawString(font, Component.translatable("gui.basenexus.terminal.nominal_short"), 135, 198, NexusUiKit.OK, false);
        }

        // Right column headers & tab-specific info
        if (activeTab == TAB_OVERVIEW) {
            g.drawString(font, Component.translatable("gui.basenexus.terminal.protocols"), 410, 24, NexusUiKit.CYAN, false);
            g.drawString(font, Component.translatable("gui.basenexus.terminal.backup_line",
                    menu.isBackupActive() ? (menu.getBackupSec() + "s") : Component.translatable("gui.basenexus.terminal.ready").getString()),
                    410, 42, NexusUiKit.TEXT_SECONDARY, false);
            g.drawString(font, Component.translatable("gui.basenexus.terminal.allies_count", allies.size()),
                    410, 56, NexusUiKit.TEXT_SECONDARY, false);
            g.drawString(font, Component.translatable("gui.basenexus.terminal.gates_count", menu.getGateCount()),
                    410, 70, NexusUiKit.TEXT_SECONDARY, false);
        } else if (activeTab == TAB_GRID) {
            g.drawString(font, Component.translatable("gui.basenexus.terminal.breakers"), 410, 24, NexusUiKit.AMBER, false);
            g.drawString(font, Component.translatable(menu.isBlackoutActive()
                            ? "gui.basenexus.terminal.blackout_active" : "gui.basenexus.terminal.grid_online"),
                    410, 35, menu.isBlackoutActive() ? NexusUiKit.ALERT : NexusUiKit.OK, false);
            g.drawString(font, Component.translatable("gui.basenexus.terminal.breaker_hint1"), 410, 100, NexusUiKit.TEXT_SECONDARY, false);
            g.drawString(font, Component.translatable("gui.basenexus.terminal.breaker_hint2"), 410, 112, NexusUiKit.TEXT_DIM, false);
        } else if (activeTab == TAB_COOLING) {
            g.drawString(font, Component.translatable("gui.basenexus.terminal.toggles"), 410, 24, NexusUiKit.CYAN, false);
            if (!menu.isCoreLinked() || menu.getInstalledModulesMask() == 0) {
                g.drawString(font, Component.translatable("gui.basenexus.terminal.no_modules"), 410, 42, NexusUiKit.TEXT_DIM, false);
            }
            g.drawString(font, Component.translatable("gui.basenexus.terminal.cooling_status"), 138, 90, NexusUiKit.CYAN, false);
            g.drawString(font, Component.translatable("gui.basenexus.terminal.heat_pct", menu.getOverheatPct()), 138, 103,
                    NexusUiKit.colorForRatio(menu.getOverheatPct() / 100.0F, true), false);
            g.drawString(font, Component.translatable(menu.getOverheatCooldownSec() > 0
                            ? "gui.basenexus.terminal.cooldown_sec" : "gui.basenexus.terminal.thermal_ok",
                    menu.getOverheatCooldownSec()), 138, 116,
                    menu.getOverheatCooldownSec() > 0 ? NexusUiKit.ALERT : NexusUiKit.OK, false);
        } else if (activeTab == TAB_ALLIES) {
            g.drawString(font, Component.translatable("gui.basenexus.terminal.allies_header", allies.size()), 136, 86, NexusUiKit.OK, false);
            g.drawString(font, Component.translatable("gui.basenexus.terminal.iff_roster"), 410, 24, NexusUiKit.OK, false);
            if (allies.isEmpty() && candidates.isEmpty()) {
                g.drawString(font, Component.translatable("gui.basenexus.terminal.no_players"), 136, 102, NexusUiKit.TEXT_DIM, false);
            }
        }

        // Core critical status badge (bottom-right)
        if (menu.isDestroyed()) {
            g.drawString(font, Component.translatable("gui.basenexus.terminal.state.destroyed"), 410, 198, NexusUiKit.ALERT, false);
        } else if (menu.isBroken()) {
            g.drawString(font, Component.translatable("gui.basenexus.terminal.state.broken"), 410, 198, NexusUiKit.ALERT, false);
        } else if (menu.isUpgrading()) {
            int sec = menu.getUpgradeRemainingSec();
            String timeStr = String.format("%02d:%02d", sec / 60, sec % 60);
            g.drawString(font, Component.translatable("gui.basenexus.terminal.state.upgrading",
                    menu.getUpgradingToTier(), menu.getUpgradeProgressPct()), 410, 194, NexusUiKit.CYAN, false);
            g.drawString(font, "[" + timeStr + "]", 410, 205, NexusUiKit.AMBER, false);
        } else if (menu.isEmergencyRepairActive()) {
            g.drawString(font, Component.translatable("gui.basenexus.terminal.state.repair"), 410, 198, NexusUiKit.OK, false);
        } else if (menu.getOverheatCooldownSec() > 0) {
            g.drawString(font, Component.translatable("gui.basenexus.terminal.state.cooling",
                    menu.getOverheatCooldownSec()), 410, 198, NexusUiKit.AMBER, false);
        } else if (menu.isOverdriveSiege()) {
            g.drawString(font, Component.translatable("gui.basenexus.terminal.state.overdrive_siege"), 410, 198, NexusUiKit.ALERT, false);
        } else if (menu.isSiegeActive()) {
            g.drawString(font, Component.translatable("gui.basenexus.terminal.state.siege"), 410, 198, NexusUiKit.AMBER, false);
        } else if (menu.isOverloaded()) {
            g.drawString(font, Component.translatable("gui.basenexus.terminal.state.overload"), 410, 198, NexusUiKit.AMBER, false);
        } else if (menu.isBackupActive()) {
            g.drawString(font, Component.translatable("gui.basenexus.terminal.state.backup", menu.getBackupSec()), 410, 198, NexusUiKit.CYAN, false);
        }

        // Expanded Radar header & legend
        if (expandedRadarOpen) {
            int rx = (imageWidth - 216) / 2;
            int ry = 8;
            g.drawString(font, Component.translatable("gui.basenexus.grid_map.title"), rx + 8, ry + 5, NexusUiKit.CYAN, false);
            g.drawString(font, Component.translatable("gui.basenexus.grid_map.legend1"), rx + 10, ry + 188, NexusUiKit.TEXT_SECONDARY, false);
            g.drawString(font, Component.translatable("gui.basenexus.grid_map.legend2"), rx + 10, ry + 197, NexusUiKit.TEXT_SECONDARY, false);
        }
    }
}
