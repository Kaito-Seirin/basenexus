package com.basenexus.client;

import com.basenexus.block.BaseCoreBlockEntity;
import com.basenexus.block.BaseCoreRegistry;
import com.basenexus.block.InfectedCoreRegistry;
import com.basenexus.block.OutpostNodeBlockEntity;
import com.basenexus.client.ui.NexusUiKit;
import com.basenexus.client.ui.NexusUiKit.TacticalButton;
import com.basenexus.item.LoreDataPadItem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Handheld Nexus Commander PDA Hub ("Nexus Tactical Dark", zero background blur):
 * - Remote Core status (live telemetry when loaded or synced snapshot)
 * - Outpost Crystal list + Teleport trigger hook
 * - Quick RTS launch button
 * - Tactical Ping buttons (DANGER / RESOURCES / DEFENSE / RALLY)
 * - Readable Lore journal reader without blur
 */
public class NexusPdaScreen extends Screen {
    public enum Tab {
        COMMAND,
        OUTPOSTS,
        LORE
    }

    public record OutpostEntry(BlockPos pos, String name, boolean active, boolean corrupted, int feStored) {}

    public static final int PING_DANGER = 0;
    public static final int PING_RESOURCES = 1;
    public static final int PING_DEFENSE = 2;
    public static final int PING_RALLY = 3;

    private static final int PANEL_W = 368;
    private static final int PANEL_H = 228;

    private static final List<OutpostEntry> SYNCED_OUTPOSTS = new ArrayList<>();
    private static boolean dormantMode = false;
    @Nullable
    private static Consumer<BlockPos> teleportHandler = null;
    @Nullable
    private static BiConsumer<BlockPos, Integer> pingHandler = null;

    public static void setDormantMode(boolean dormant) {
        dormantMode = dormant;
    }

    public static boolean isDormantMode() {
        return dormantMode;
    }

    public static void setOutpostEntries(List<OutpostEntry> entries) {
        SYNCED_OUTPOSTS.clear();
        SYNCED_OUTPOSTS.addAll(entries);
    }

    public static void setTeleportHandler(@Nullable Consumer<BlockPos> handler) {
        teleportHandler = handler;
    }

    public static void setPingHandler(@Nullable BiConsumer<BlockPos, Integer> handler) {
        pingHandler = handler;
    }

    public static void open(@Nullable BlockPos boundCorePos) {
        Minecraft.getInstance().setScreen(new NexusPdaScreen(boundCorePos));
    }

    @Nullable
    private final BlockPos boundCorePos;
    private Tab activeTab = Tab.COMMAND;
    private int loreIndex = 0;
    private int outpostScroll = 0;

    private int px;
    private int py;

    public NexusPdaScreen(@Nullable BlockPos boundCorePos) {
        super(Component.translatable("gui.basenexus.pda.title"));
        this.boundCorePos = boundCorePos;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /**
     * Explicitly render crisp translucent dark backdrop WITHOUT vanilla Gaussian blur.
     */
    private boolean renderingBody = false;

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        if (renderingBody) return; // Prevent MC 1.21.1 super.render() from painting over panel/text
        g.fill(0, 0, this.width, this.height, NexusUiKit.BG_BACKDROP);
    }

    @Override
    protected void init() {
        px = (this.width - PANEL_W) / 2;
        py = (this.height - PANEL_H) / 2;
        rebuildWidgets();
    }

    @Override
    protected void rebuildWidgets() {
        clearWidgets();

        // Top close button
        addRenderableWidget(NexusUiKit.button(px + PANEL_W - 22, py + 4, 17, 15,
                Component.literal("×"), b -> onClose(), NexusUiKit.ALERT));

        // 3 Navigation Tabs
        if (dormantMode) {
            return;
        }
        int tabY = py + 23;
        int tabW = 114;
        Tab[] tabs = Tab.values();
        String[] tabKeys = {
                "gui.basenexus.pda.tab.command",
                "gui.basenexus.pda.tab.outposts",
                "gui.basenexus.pda.tab.lore"
        };
        int[] tabColors = {NexusUiKit.CYAN, NexusUiKit.AMBER, NexusUiKit.OK};
        for (int i = 0; i < tabs.length; i++) {
            final Tab t = tabs[i];
            TacticalButton tb = NexusUiKit.button(px + 8 + i * (tabW + 5), tabY, tabW, 18,
                    Component.translatable(tabKeys[i]), b -> {
                        activeTab = t;
                        rebuildWidgets();
                    }, tabColors[i]);
            tb.setTabStyle(true);
            tb.setSelected(activeTab == t);
            addRenderableWidget(tb);
        }

        if (activeTab == Tab.COMMAND) {
            buildCommandTabWidgets();
        } else if (activeTab == Tab.OUTPOSTS) {
            buildOutpostTabWidgets();
        } else {
            buildLoreTabWidgets();
        }
    }

    private void buildCommandTabWidgets() {
        int cy = py + 132;
        // V19: RTS/Build Mode moved exclusively to the Holo Tactical Table
        TacticalButton rtsHintBtn = NexusUiKit.button(px + 12, cy, 166, 22,
                Component.translatable("block.basenexus.holo_tactical_table"),
                b -> {}, NexusUiKit.CYAN, Component.translatable("tooltip.basenexus.nexus_pda.rts_moved"));
        rtsHintBtn.active = false;
        rtsHintBtn.setLocked(true);
        addRenderableWidget(rtsHintBtn);

        // Admin Diag shortcut (OP only)
        Minecraft mc = Minecraft.getInstance();
        boolean isOp = mc.player != null && mc.player.hasPermissions(2);
        TacticalButton diagBtn = NexusUiKit.button(px + 188, cy, 168, 22,
                Component.translatable("gui.basenexus.pda.open_admin"),
                b -> AdminDiagScreen.open(), NexusUiKit.AMBER,
                Component.translatable("gui.basenexus.pda.open_admin.tooltip"));
        diagBtn.active = isOp;
        diagBtn.setLocked(!isOp);
        addRenderableWidget(diagBtn);

        // 4 Tactical Ping buttons
        int pingY = py + 178;
        int pingW = 82;
        String[] pingKeys = {
                "gui.basenexus.pda.ping.danger",
                "gui.basenexus.pda.ping.resources",
                "gui.basenexus.pda.ping.defense",
                "gui.basenexus.pda.ping.rally"
        };
        int[] pingCols = {NexusUiKit.ALERT, NexusUiKit.AMBER, NexusUiKit.CYAN, NexusUiKit.OK};
        for (int i = 0; i < 4; i++) {
            final int pingType = i;
            addRenderableWidget(NexusUiKit.button(px + 12 + i * (pingW + 5), pingY, pingW, 20,
                    Component.translatable(pingKeys[i]), b -> sendTacticalPing(pingType), pingCols[i],
                    Component.translatable("gui.basenexus.pda.ping.tooltip")));
        }
    }

    private void buildOutpostTabWidgets() {
        List<OutpostEntry> list = collectOutpostEntries();
        int maxRows = 5;
        int maxScroll = Math.max(0, list.size() - maxRows);
        outpostScroll = Math.max(0, Math.min(outpostScroll, maxScroll));

        if (list.size() > maxRows) {
            addRenderableWidget(NexusUiKit.button(px + PANEL_W - 44, py + 48, 16, 14,
                    Component.literal("▲"), b -> {
                        if (outpostScroll > 0) {
                            outpostScroll--;
                            rebuildWidgets();
                        }
                    }, NexusUiKit.CYAN));
            addRenderableWidget(NexusUiKit.button(px + PANEL_W - 26, py + 48, 16, 14,
                    Component.literal("▼"), b -> {
                        if (outpostScroll < maxScroll) {
                            outpostScroll++;
                            rebuildWidgets();
                        }
                    }, NexusUiKit.CYAN));
        }

        for (int row = 0; row < maxRows; row++) {
            int idx = outpostScroll + row;
            if (idx >= list.size()) break;
            OutpostEntry entry = list.get(idx);
            int ry = py + 66 + row * 28;
            TacticalButton tpBtn = NexusUiKit.button(px + PANEL_W - 90, ry + 4, 74, 18,
                    Component.translatable("gui.basenexus.pda.outpost.teleport"),
                    b -> triggerOutpostTeleport(entry),
                    entry.corrupted() ? NexusUiKit.BIO : NexusUiKit.CYAN,
                    Component.translatable("gui.basenexus.pda.outpost.teleport.tooltip"));
            tpBtn.active = entry.active() && !entry.corrupted();
            addRenderableWidget(tpBtn);
        }
    }

    private void buildLoreTabWidgets() {
        int btnY = py + PANEL_H - 28;
        addRenderableWidget(NexusUiKit.button(px + 12, btnY, 78, 18,
                Component.translatable("gui.basenexus.lore.prev"), b -> {
                    loreIndex = (loreIndex - 1 + LoreDataPadItem.MAX_ENTRIES) % LoreDataPadItem.MAX_ENTRIES;
                }, NexusUiKit.CYAN));
        addRenderableWidget(NexusUiKit.button(px + PANEL_W / 2 - 48, btnY, 96, 18,
                Component.translatable("gui.basenexus.lore.open_full"), b -> {
                    Minecraft.getInstance().setScreen(new LoreViewerScreen(loreIndex));
                }, NexusUiKit.OK));
        addRenderableWidget(NexusUiKit.button(px + PANEL_W - 90, btnY, 78, 18,
                Component.translatable("gui.basenexus.lore.next"), b -> {
                    loreIndex = (loreIndex + 1) % LoreDataPadItem.MAX_ENTRIES;
                }, NexusUiKit.CYAN));
    }

    private void sendTacticalPing(int pingType) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        BlockPos pos = mc.player.blockPosition();
        if (mc.hitResult instanceof BlockHitResult bhr && bhr.getType() == HitResult.Type.BLOCK) {
            pos = bhr.getBlockPos();
        }
        if (pingHandler != null) {
            pingHandler.accept(pos.immutable(), pingType);
        } else {
            // Fallback notification until TacticalPing packet hook is registered by coordinator
            String key = switch (pingType) {
                case PING_DANGER -> "gui.basenexus.pda.ping.danger";
                case PING_RESOURCES -> "gui.basenexus.pda.ping.resources";
                case PING_DEFENSE -> "gui.basenexus.pda.ping.defense";
                default -> "gui.basenexus.pda.ping.rally";
            };
            mc.player.displayClientMessage(Component.translatable("gui.basenexus.pda.ping.sent",
                    Component.translatable(key), pos.toShortString()), true);
        }
    }

    private void triggerOutpostTeleport(OutpostEntry entry) {
        Minecraft mc = Minecraft.getInstance();
        if (teleportHandler != null) {
            teleportHandler.accept(entry.pos());
            onClose();
        } else if (mc.player != null) {
            mc.player.displayClientMessage(Component.translatable("gui.basenexus.pda.outpost.tp_pending",
                    entry.pos().toShortString()), true);
        }
    }

    @Nullable
    private BaseCoreBlockEntity resolveCore() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return null;
        if (boundCorePos != null && mc.level.isLoaded(boundCorePos)
                && mc.level.getBlockEntity(boundCorePos) instanceof BaseCoreBlockEntity c && !c.isRemoved()) {
            return c;
        }
        if (mc.player != null) {
            return BaseCoreRegistry.findNearestCore(mc.level, mc.player.blockPosition(), 256.0D);
        }
        return null;
    }

    private List<OutpostEntry> collectOutpostEntries() {
        if (!SYNCED_OUTPOSTS.isEmpty()) return SYNCED_OUTPOSTS;
        List<OutpostEntry> loaded = new ArrayList<>();
        Minecraft mc = Minecraft.getInstance();
        if (mc.level != null) {
            int idx = 1;
            for (OutpostNodeBlockEntity node : InfectedCoreRegistry.getOutpostNodes(mc.level)) {
                loaded.add(new OutpostEntry(node.getBlockPos(),
                        "Crystal #" + idx, node.isActive(), false, 0));
                idx++;
            }
        }
        return loaded;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(g, mouseX, mouseY, partialTick);

        BaseCoreBlockEntity core = resolveCore();
        int accent = (core != null && (core.isBroken() || core.isDestroyed() || core.isBlackoutActive()))
                ? NexusUiKit.ALERT : NexusUiKit.CYAN;

        NexusUiKit.drawPanel(g, px, py, PANEL_W, PANEL_H, dormantMode ? NexusUiKit.AMBER : accent);
        NexusUiKit.drawHeaderBar(g, font, px, py, PANEL_W, 20,
                Component.translatable(dormantMode ? "gui.basenexus.pda.dormant_title" : "gui.basenexus.pda.title"),
                dormantMode ? NexusUiKit.AMBER : accent);

        if (dormantMode) {
            NexusUiKit.drawSubPanelWithBrackets(g, px + 24, py + 58, PANEL_W - 48, 112, NexusUiKit.BORDER_STEEL, NexusUiKit.AMBER);
            g.drawCenteredString(font, Component.translatable("gui.basenexus.pda.dormant_title"),
                    px + PANEL_W / 2, py + 82, NexusUiKit.AMBER);
            g.drawWordWrap(font, Component.translatable("gui.basenexus.pda.dormant_body"),
                    px + 42, py + 106, PANEL_W - 84, NexusUiKit.TEXT_SECONDARY);
            renderingBody = true;
            try {
                super.render(g, mouseX, mouseY, partialTick);
            } finally {
                renderingBody = false;
            }
            return;
        }

        if (activeTab == Tab.COMMAND) {
            renderCommandTab(g, core);
        } else if (activeTab == Tab.OUTPOSTS) {
            renderOutpostsTab(g);
        } else {
            renderLoreTab(g);
        }

        renderingBody = true;
        try {
            super.render(g, mouseX, mouseY, partialTick);
        } finally {
            renderingBody = false;
        }
    }

    private void renderCommandTab(GuiGraphics g, @Nullable BaseCoreBlockEntity core) {
        int sx = px + 10;
        int sy = py + 48;
        int sw = PANEL_W - 20;
        NexusUiKit.drawSubPanelWithBrackets(g, sx, sy, sw, 78, NexusUiKit.BORDER_STEEL, NexusUiKit.CYAN);

        if (core == null) {
            g.drawCenteredString(font, Component.translatable("gui.basenexus.pda.core_offline"),
                    px + PANEL_W / 2, sy + 34, NexusUiKit.ALERT);
        } else {
            Component state = Component.translatable(core.isDestroyed() ? "gui.basenexus.terminal.state.destroyed"
                    : (core.isBroken() ? "gui.basenexus.terminal.state.broken"
                    : (core.isBlackoutActive() ? "gui.basenexus.terminal.blackout_short"
                    : (core.isSiegeMode() ? "gui.basenexus.terminal.state.siege" : "gui.basenexus.rts.status.online"))));
            g.drawString(font, Component.translatable("gui.basenexus.pda.core_header",
                    core.getTier(), core.getBlockPos().toShortString(), state), sx + 8, sy + 6, NexusUiKit.CYAN, false);

            int hp = Math.round(core.getCoreHp());
            int maxHp = Math.max(1, Math.round(core.getMaxCoreHp()));
            int sh = Math.round(core.getShieldHp());
            int maxSh = Math.max(1, Math.round(core.getMaxShieldHp()));
            int heatPct = Math.round(core.getOverheatProgress() * 100.0F);

            NexusUiKit.drawSegmentedGauge(g, font, sx + 8, sy + 20, 162, 12, hp, maxHp, 16,
                    NexusUiKit.colorForRatio(hp / (float) maxHp, false),
                    Component.translatable("gui.basenexus.terminal.bar.hp").getString(), hp + "/" + maxHp);
            NexusUiKit.drawSegmentedGauge(g, font, sx + 178, sy + 20, 162, 12, sh, maxSh, 16,
                    core.isShieldActive() ? NexusUiKit.CYAN : NexusUiKit.TEXT_DIM,
                    Component.translatable("gui.basenexus.terminal.bar.shield").getString(), sh + "/" + maxSh);
            NexusUiKit.drawSegmentedGauge(g, font, sx + 8, sy + 37, 162, 12,
                    core.getEnergyStored(), Math.max(1, core.getMaxEnergy()), 16,
                    NexusUiKit.AMBER,
                    Component.translatable("gui.basenexus.terminal.bar.fe").getString(),
                    NexusUiKit.fmtFe(core.getEnergyStored()) + "/" + NexusUiKit.fmtFe(core.getMaxEnergy()));
            NexusUiKit.drawSegmentedGauge(g, font, sx + 178, sy + 37, 162, 12, heatPct, 100, 16,
                    NexusUiKit.colorForRatio(heatPct / 100.0F, true),
                    Component.translatable("gui.basenexus.terminal.bar.heat").getString(), heatPct + "%");

            g.drawString(font, Component.translatable("gui.basenexus.pda.core_meta",
                    core.getShieldRadius(), core.getLoadPercent()), sx + 8, sy + 57, NexusUiKit.TEXT_SECONDARY, false);
        }

        // Tactical Ping header
        g.drawString(font, Component.translatable("gui.basenexus.pda.pings_header"),
                px + 12, py + 164, NexusUiKit.TEXT_SECONDARY, false);
    }

    private void renderOutpostsTab(GuiGraphics g) {
        g.drawString(font, Component.translatable("gui.basenexus.pda.outpost.header"),
                px + 12, py + 50, NexusUiKit.AMBER, false);

        List<OutpostEntry> list = collectOutpostEntries();
        if (list.isEmpty()) {
            NexusUiKit.drawSubPanel(g, px + 10, py + 66, PANEL_W - 20, 144, NexusUiKit.BORDER_SUBTLE);
            g.drawCenteredString(font, Component.translatable("gui.basenexus.pda.outpost.empty"),
                    px + PANEL_W / 2, py + 132, NexusUiKit.TEXT_DIM);
            return;
        }

        int maxRows = 5;
        for (int row = 0; row < maxRows; row++) {
            int idx = outpostScroll + row;
            if (idx >= list.size()) break;
            OutpostEntry e = list.get(idx);
            int ry = py + 66 + row * 28;
            int col = e.corrupted() ? NexusUiKit.BIO : (e.active() ? NexusUiKit.OK : NexusUiKit.TEXT_DIM);
            NexusUiKit.drawSubPanel(g, px + 10, ry, PANEL_W - 20, 26, NexusUiKit.BORDER_STEEL);
            g.fill(px + 11, ry + 1, px + 14, ry + 25, col);
            g.drawString(font, e.name() + "  [" + e.pos().toShortString() + "]", px + 20, ry + 4, NexusUiKit.TEXT_PRIMARY, false);
            Component status = Component.translatable(e.corrupted()
                    ? "gui.basenexus.pda.outpost.corrupted"
                    : (e.active() ? "gui.basenexus.pda.outpost.online" : "gui.basenexus.pda.outpost.unclaimed"));
            g.drawString(font, status, px + 20, ry + 14, col, false);
        }
    }

    private void renderLoreTab(GuiGraphics g) {
        int lx = px + 10;
        int ly = py + 48;
        int lw = PANEL_W - 20;
        int lh = PANEL_H - 82;
        NexusUiKit.drawSubPanelWithBrackets(g, lx, ly, lw, lh, NexusUiKit.BORDER_STEEL, NexusUiKit.OK);

        Component titleComp = Component.translatable("basenexus.lore." + loreIndex + ".title");
        g.drawString(font, titleComp, lx + 10, ly + 8, NexusUiKit.CYAN, false);
        NexusUiKit.drawDividerH(g, lx + 8, ly + 21, lw - 16);

        Component bodyComp = Component.translatable("basenexus.lore." + loreIndex + ".body");
        List<FormattedCharSequence> lines = font.split(bodyComp, lw - 20);
        int ty = ly + 28;
        for (FormattedCharSequence line : lines) {
            if (ty > ly + lh - 18) break;
            g.drawString(font, line, lx + 10, ty, NexusUiKit.TEXT_PRIMARY, false);
            ty += 11;
        }

        Component footer = Component.translatable("gui.basenexus.lore.counter", loreIndex + 1, LoreDataPadItem.MAX_ENTRIES);
        g.drawString(font, footer, lx + lw - font.width(footer) - 10, ly + lh - 13, NexusUiKit.TEXT_SECONDARY, false);
    }
}
