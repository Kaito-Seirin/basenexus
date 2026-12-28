package com.basenexus.client;

import com.basenexus.client.ui.NexusUiKit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Sector-01 Co-op Ready Lobby Screen (NexusUiKit dark tactical style, zero hardcoded text).
 * Includes host START SOLO / SKIP WAIT button so nobody can ever softlock in e4mc co-op!
 */
public class PrologueLobbyScreen extends Screen {
    public static final int ACTION_READY = 0;
    public static final int ACTION_START_SOLO_SKIP = 1;

    public record LobbyPlayerEntry(UUID uuid, String name, boolean ready, boolean host) {}

    private static Consumer<Integer> actionHandler = id -> {};
    private static String syncedState = "LOBBY";
    private static float syncedGenProgress = 0.0F;
    private static List<LobbyPlayerEntry> syncedPlayers = new ArrayList<>();
    private static boolean syncedIsHost = false;

    private static final int PANEL_W = 308;
    private static final int PANEL_H = 224;

    private int left;
    private int top;
    private NexusUiKit.TacticalButton readyBtn;
    private NexusUiKit.TacticalButton startSoloBtn;
    private boolean renderingBody = false;

    public PrologueLobbyScreen() {
        super(Component.translatable("screen.basenexus.prologue.title"));
    }

    public static void setActionHandler(Consumer<Integer> handler) {
        actionHandler = handler != null ? handler : id -> {};
    }

    public static void updateLobbyData(String state, float genProgress, List<LobbyPlayerEntry> players,
                                       boolean isHost, boolean autoOpen) {
        syncedState = state != null ? state : "IDLE";
        syncedGenProgress = Math.max(0.0F, Math.min(1.0F, genProgress));
        syncedPlayers = players != null ? new ArrayList<>(players) : new ArrayList<>();
        syncedIsHost = isHost;

        Minecraft mc = Minecraft.getInstance();
        boolean activePrologue = !"IDLE".equals(syncedState) && !"ESCAPED".equals(syncedState);
        SeedZeroHeartbeatClient.setPrologueActive(activePrologue);

        // V17: GENERATING always shows opaque dark PrologueLoadingScreen (ZERO lobby buttons in Solo!)
        if ("GENERATING".equals(syncedState)) {
            boolean coop = syncedPlayers.size() > 1;
            PrologueLoadingScreen.updateProgress("GENERATING", syncedGenProgress, coop);
            return;
        }
        PrologueLoadingScreen.updateProgress(syncedState, syncedGenProgress, false);

        if ("LOBBY".equals(syncedState)) {
            if (autoOpen && !(mc.screen instanceof PrologueLobbyScreen)) {
                mc.setScreen(new PrologueLobbyScreen());
            } else if (mc.screen instanceof PrologueLobbyScreen screen) {
                screen.refreshButtons();
            }
        } else if (mc.screen instanceof PrologueLobbyScreen) {
            mc.setScreen(null);
        }
    }

    @Override
    protected void init() {
        this.left = (this.width - PANEL_W) / 2;
        this.top = (this.height - PANEL_H) / 2;

        readyBtn = this.addRenderableWidget(NexusUiKit.button(
                left + 16, top + PANEL_H - 42, 128, 22,
                Component.translatable("screen.basenexus.prologue.btn_ready"),
                b -> actionHandler.accept(ACTION_READY),
                NexusUiKit.CYAN));

        startSoloBtn = this.addRenderableWidget(NexusUiKit.button(
                left + 152, top + PANEL_H - 42, 140, 22,
                Component.translatable("screen.basenexus.prologue.btn_start_solo"),
                b -> actionHandler.accept(ACTION_START_SOLO_SKIP),
                NexusUiKit.AMBER));

        refreshButtons();
    }

    private void refreshButtons() {
        if (readyBtn == null || startSoloBtn == null) return;
        UUID self = Minecraft.getInstance().player != null ? Minecraft.getInstance().player.getUUID() : null;
        boolean selfReady = self != null && syncedPlayers.stream().anyMatch(p -> self.equals(p.uuid()) && p.ready());
        readyBtn.setMessage(Component.translatable(selfReady
                ? "screen.basenexus.prologue.btn_unready"
                : "screen.basenexus.prologue.btn_ready"));
        startSoloBtn.visible = syncedIsHost;
        startSoloBtn.active = syncedIsHost;
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        if (renderingBody) return; // Prevent MC 1.21.1 super.render() from painting over panel/text!
        g.fill(0, 0, this.width, this.height, 0xCC050910);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        this.left = (this.width - PANEL_W) / 2;
        this.top = (this.height - PANEL_H) / 2;

        g.fill(0, 0, this.width, this.height, 0xD8050910);
        NexusUiKit.drawPanel(g, left, top, PANEL_W, PANEL_H, NexusUiKit.CYAN, true);
        NexusUiKit.drawHeaderBar(g, this.font, left + 2, top + 2, PANEL_W - 4, 24,
                Component.translatable("screen.basenexus.prologue.title"), NexusUiKit.CYAN);

        // Sector-01 bunker generation progress bar
        int genPct = Math.round(syncedGenProgress * 100.0F);
        g.drawString(this.font, Component.translatable("screen.basenexus.prologue.gen_label"),
                left + 16, top + 34, NexusUiKit.TEXT_SECONDARY, false);
        NexusUiKit.drawSegmentedGauge(g, this.font, left + 16, top + 46, PANEL_W - 32, 14,
                genPct, 100, 20, genPct >= 100 ? NexusUiKit.OK : NexusUiKit.CYAN,
                "", genPct + "%");

        // Player slots subpanel
        int listX = left + 16;
        int listY = top + 72;
        int listW = PANEL_W - 32;
        int listH = 92;
        NexusUiKit.drawSubPanelWithBrackets(g, listX, listY, listW, listH, NexusUiKit.BORDER_STEEL, NexusUiKit.CYAN);
        g.drawString(this.font, Component.translatable("screen.basenexus.prologue.players_header"),
                listX + 8, listY + 6, NexusUiKit.TEXT_PRIMARY, false);

        int rowY = listY + 20;
        if (syncedPlayers.isEmpty()) {
            g.drawString(this.font, Component.translatable("screen.basenexus.prologue.waiting_players"),
                    listX + 10, rowY + 6, NexusUiKit.TEXT_DIM, false);
        } else {
            for (int i = 0; i < Math.min(4, syncedPlayers.size()); i++) {
                LobbyPlayerEntry p = syncedPlayers.get(i);
                int accent = p.ready() ? NexusUiKit.OK : NexusUiKit.AMBER;
                g.fill(listX + 8, rowY, listX + listW - 8, rowY + 15, NexusUiKit.BG_SLOT);
                g.fill(listX + 8, rowY, listX + 11, rowY + 15, accent);
                String name = p.host() ? p.name() + " *" : p.name();
                g.drawString(this.font, name, listX + 16, rowY + 4, NexusUiKit.TEXT_PRIMARY, false);
                Component badge = Component.translatable(p.ready()
                        ? "screen.basenexus.prologue.status_ready"
                        : "screen.basenexus.prologue.status_wait");
                g.drawString(this.font, badge, listX + listW - 14 - this.font.width(badge), rowY + 4, accent, false);
                rowY += 17;
            }
        }

        // e4mc hint line
        Component hint = Component.translatable("screen.basenexus.prologue.e4mc_hint");
        g.drawCenteredString(this.font, hint, left + PANEL_W / 2, top + PANEL_H - 16, NexusUiKit.TEXT_DIM);

        renderingBody = true;
        try {
            super.render(g, mouseX, mouseY, partialTick);
        } finally {
            renderingBody = false;
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
