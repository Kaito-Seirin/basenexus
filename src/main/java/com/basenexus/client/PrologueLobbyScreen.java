package com.basenexus.client;

import com.basenexus.client.ui.HoloVoidBackdrop;
import com.basenexus.client.ui.NexusUiKit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.ShareToLanScreen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * V28.1 Sector-01 Holographic Co-op Lobby (100% opaque {@link HoloVoidBackdrop}, zero hardcoded text).
 * Features per-player AI callsign toggles (Kaito / Nikita / Specialist), host E4MC/LAN Share-to-LAN
 * launcher + one-click Copy Link catcher, Ready sync, and Host Start Solo escape hatch.
 */
public class PrologueLobbyScreen extends Screen {
    public static final int ACTION_READY = 0;
    public static final int ACTION_START_SOLO_SKIP = 1;
    public static final int ACTION_CALLSIGN_KAITO = 10;
    public static final int ACTION_CALLSIGN_NIKITA = 11;
    public static final int ACTION_CALLSIGN_SPECIALIST = 12;

    public record LobbyPlayerEntry(UUID uuid, String name, String callsign, boolean ready, boolean host) {
        /** Backwards-compatible 4-arg delegating ctor until {@code BaseNexusClient:122} passes {@code p.callsign()}. */
        public LobbyPlayerEntry(UUID uuid, String name, boolean ready, boolean host) {
            this(uuid, name, "specialist", ready, host);
        }
    }

    private static Consumer<Integer> actionHandler = id -> {};
    private static String syncedState = "LOBBY";
    private static float syncedGenProgress = 0.0F;
    private static List<LobbyPlayerEntry> syncedPlayers = new ArrayList<>();
    private static boolean syncedIsHost = false;
    private static String localOptimisticCallsign = "";

    private static final int PANEL_W = 356;
    private static final int PANEL_H = 266;

    private int left;
    private int top;
    private long copiedFlashUntilMs = 0L;
    private NexusUiKit.TacticalButton csKaitoBtn;
    private NexusUiKit.TacticalButton csNikitaBtn;
    private NexusUiKit.TacticalButton csSpecBtn;
    private NexusUiKit.TacticalButton openLanBtn;
    private NexusUiKit.TacticalButton copyLinkBtn;
    private NexusUiKit.TacticalButton readyBtn;
    private NexusUiKit.TacticalButton startSoloBtn;
    private boolean renderingBody = false;

    public PrologueLobbyScreen() {
        super(Component.translatable("screen.basenexus.prologue.title"));
    }

    public static void setActionHandler(Consumer<Integer> handler) {
        actionHandler = handler != null ? handler : id -> {};
    }

    public static boolean isLobbyActive() {
        return "LOBBY".equals(syncedState);
    }

    public static void resetClientState() {
        syncedState = "IDLE";
        syncedGenProgress = 0.0F;
        syncedPlayers = new ArrayList<>();
        syncedIsHost = false;
        localOptimisticCallsign = "";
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

        // GENERATING always displays opaque PrologueLoadingScreen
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

        // Per-player AI Callsign bar (visible to EVERY player — Host & Co-op partner!)
        csKaitoBtn = this.addRenderableWidget(NexusUiKit.button(
                left + 16, top + 72, 104, 20,
                Component.translatable("screen.basenexus.lobby.callsign_kaito"),
                b -> selectCallsign("kaito", ACTION_CALLSIGN_KAITO),
                NexusUiKit.CYAN));
        csNikitaBtn = this.addRenderableWidget(NexusUiKit.button(
                left + 126, top + 72, 104, 20,
                Component.translatable("screen.basenexus.lobby.callsign_nikita"),
                b -> selectCallsign("nikita", ACTION_CALLSIGN_NIKITA),
                NexusUiKit.CYAN));
        csSpecBtn = this.addRenderableWidget(NexusUiKit.button(
                left + 236, top + 72, 104, 20,
                Component.translatable("screen.basenexus.lobby.callsign_specialist"),
                b -> selectCallsign("specialist", ACTION_CALLSIGN_SPECIALIST),
                NexusUiKit.CYAN));

        // Host E4MC / LAN toolbar
        openLanBtn = this.addRenderableWidget(NexusUiKit.button(
                left + 16, top + 188, 158, 20,
                Component.translatable("screen.basenexus.lobby.btn_open_lan"),
                b -> {
                    if (minecraft != null) {
                        minecraft.setScreen(new ShareToLanScreen(this));
                    }
                },
                NexusUiKit.CYAN));
        copyLinkBtn = this.addRenderableWidget(NexusUiKit.button(
                left + 182, top + 188, 158, 20,
                Component.translatable("screen.basenexus.lobby.btn_copy_link"),
                b -> copyCapturedLink(),
                NexusUiKit.OK));

        // Bottom Ready & Start Solo controls
        readyBtn = this.addRenderableWidget(NexusUiKit.button(
                left + 16, top + 230, 158, 22,
                Component.translatable("screen.basenexus.prologue.btn_ready"),
                b -> actionHandler.accept(ACTION_READY),
                NexusUiKit.CYAN));

        startSoloBtn = this.addRenderableWidget(NexusUiKit.button(
                left + 182, top + 230, 158, 22,
                Component.translatable("screen.basenexus.prologue.btn_start_solo"),
                b -> actionHandler.accept(ACTION_START_SOLO_SKIP),
                NexusUiKit.AMBER));

        refreshButtons();
    }

    private void selectCallsign(String key, int actionId) {
        localOptimisticCallsign = key;
        actionHandler.accept(actionId);
        refreshButtons();
    }

    private void copyCapturedLink() {
        if (!E4mcLinkCatcherClient.hasAddress() || minecraft == null) return;
        minecraft.keyboardHandler.setClipboard(E4mcLinkCatcherClient.getCapturedAddress());
        copiedFlashUntilMs = System.currentTimeMillis() + 3000L;
        refreshButtons();
    }

    private boolean isLocalHost() {
        if (syncedIsHost) return true;
        Minecraft mc = Minecraft.getInstance();
        return mc != null && mc.hasSingleplayerServer();
    }

    private String resolveLocalCallsign() {
        UUID self = minecraft != null && minecraft.player != null ? minecraft.player.getUUID() : null;
        if (self != null) {
            for (LobbyPlayerEntry p : syncedPlayers) {
                if (self.equals(p.uuid()) && p.callsign() != null && !p.callsign().isBlank()) {
                    return p.callsign().trim().toLowerCase(Locale.ROOT);
                }
            }
        }
        if (!localOptimisticCallsign.isEmpty()) return localOptimisticCallsign;
        if (minecraft != null && minecraft.player != null) {
            String low = minecraft.player.getGameProfile().getName().toLowerCase(Locale.ROOT);
            if (low.contains("kaito") || low.contains("\u043a\u0430\u0439\u0442\u043e")) return "kaito";
            if (low.contains("nikita") || low.contains("\u043d\u0438\u043a\u0438\u0442")) return "nikita";
        }
        return "specialist";
    }

    private static Component callsignBadge(String raw) {
        String low = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        if (low.contains("kaito")) return Component.translatable("screen.basenexus.lobby.callsign_kaito");
        if (low.contains("nikita")) return Component.translatable("screen.basenexus.lobby.callsign_nikita");
        return Component.translatable("screen.basenexus.lobby.callsign_specialist");
    }

    private void refreshButtons() {
        if (readyBtn == null || startSoloBtn == null) return;
        UUID self = minecraft != null && minecraft.player != null ? minecraft.player.getUUID() : null;
        boolean selfReady = self != null && syncedPlayers.stream().anyMatch(p -> self.equals(p.uuid()) && p.ready());
        readyBtn.setMessage(Component.translatable(selfReady
                ? "screen.basenexus.prologue.btn_unready"
                : "screen.basenexus.prologue.btn_ready"));

        boolean host = isLocalHost();
        boolean published = minecraft != null && minecraft.hasSingleplayerServer()
                && minecraft.getSingleplayerServer() != null
                && minecraft.getSingleplayerServer().isPublished();
        startSoloBtn.visible = host;
        startSoloBtn.active = host;
        if (openLanBtn != null) {
            openLanBtn.visible = host;
            openLanBtn.active = host && !published;
        }
        if (copyLinkBtn != null) {
            copyLinkBtn.visible = host;
            copyLinkBtn.active = host && E4mcLinkCatcherClient.hasAddress();
            boolean copied = System.currentTimeMillis() < copiedFlashUntilMs;
            copyLinkBtn.setMessage(Component.translatable(copied
                    ? "screen.basenexus.lobby.btn_copied"
                    : "screen.basenexus.lobby.btn_copy_link"));
        }

        String activeCs = resolveLocalCallsign();
        if (csKaitoBtn != null) csKaitoBtn.setSelected("kaito".equals(activeCs));
        if (csNikitaBtn != null) csNikitaBtn.setSelected("nikita".equals(activeCs));
        if (csSpecBtn != null) csSpecBtn.setSelected("specialist".equals(activeCs));
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        if (renderingBody) return; // Prevent MC 1.21.1 super.render() from painting over panel/text!
        HoloVoidBackdrop.render(g, this.width, this.height, partialTick);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        this.left = (this.width - PANEL_W) / 2;
        this.top = (this.height - PANEL_H) / 2;
        refreshButtons();

        HoloVoidBackdrop.render(g, this.width, this.height, partialTick);
        NexusUiKit.drawPanel(g, left, top, PANEL_W, PANEL_H, NexusUiKit.CYAN, true);
        NexusUiKit.drawHeaderBar(g, this.font, left + 2, top + 2, PANEL_W - 4, 24,
                Component.translatable("screen.basenexus.prologue.title"), NexusUiKit.CYAN);

        // Sector-01 bunker generation progress bar
        int genPct = Math.round(syncedGenProgress * 100.0F);
        g.drawString(this.font, Component.translatable("screen.basenexus.prologue.gen_label"),
                left + 16, top + 31, NexusUiKit.TEXT_SECONDARY, false);
        NexusUiKit.drawSegmentedGauge(g, this.font, left + 16, top + 43, PANEL_W - 32, 12,
                genPct, 100, 20, genPct >= 100 ? NexusUiKit.OK : NexusUiKit.CYAN,
                "", genPct + "%");

        // Per-player AI callsign label
        g.drawString(this.font, Component.translatable("screen.basenexus.lobby.callsign_label"),
                left + 16, top + 60, NexusUiKit.TEXT_PRIMARY, false);

        // Player slots subpanel
        int listX = left + 16;
        int listY = top + 98;
        int listW = PANEL_W - 32;
        int listH = 84;
        NexusUiKit.drawSubPanelWithBrackets(g, listX, listY, listW, listH, NexusUiKit.BORDER_STEEL, NexusUiKit.CYAN);
        g.drawString(this.font, Component.translatable("screen.basenexus.prologue.players_header"),
                listX + 8, listY + 5, NexusUiKit.TEXT_PRIMARY, false);

        int rowY = listY + 18;
        if (syncedPlayers.isEmpty()) {
            g.drawString(this.font, Component.translatable("screen.basenexus.prologue.waiting_players"),
                    listX + 10, rowY + 8, NexusUiKit.TEXT_DIM, false);
        } else {
            for (int i = 0; i < Math.min(4, syncedPlayers.size()); i++) {
                LobbyPlayerEntry p = syncedPlayers.get(i);
                int accent = p.ready() ? NexusUiKit.OK : NexusUiKit.AMBER;
                g.fill(listX + 8, rowY, listX + listW - 8, rowY + 14, NexusUiKit.BG_SLOT);
                g.fill(listX + 8, rowY, listX + 11, rowY + 14, accent);

                Component statusBadge = Component.translatable(p.ready()
                        ? "screen.basenexus.prologue.status_ready"
                        : "screen.basenexus.prologue.status_wait");
                int statusW = this.font.width(statusBadge);
                int statusX = listX + listW - 12 - statusW;
                g.drawString(this.font, statusBadge, statusX, rowY + 3, accent, false);

                String csText = "[" + callsignBadge(p.callsign()).getString() + "]";
                int csW = this.font.width(csText);
                int csX = statusX - 8 - csW;
                g.drawString(this.font, csText, csX, rowY + 3, NexusUiKit.CYAN, false);

                String rawName = p.host() ? p.name() + " *" : p.name();
                int maxNameW = Math.max(40, csX - (listX + 20));
                String name = this.font.width(rawName) > maxNameW
                        ? this.font.plainSubstrByWidth(rawName, Math.max(16, maxNameW - 6)) + "..."
                        : rawName;
                g.drawString(this.font, name, listX + 16, rowY + 3, NexusUiKit.TEXT_PRIMARY, false);
                rowY += 16;
            }
        }

        // Host live E4MC/LAN link line (or guest standby message)
        if (isLocalHost()) {
            boolean hasAddr = E4mcLinkCatcherClient.hasAddress();
            Component addrLine;
            int addrColor;
            if (System.currentTimeMillis() < copiedFlashUntilMs) {
                addrLine = Component.translatable("screen.basenexus.lobby.link_copied",
                        E4mcLinkCatcherClient.getCapturedAddress());
                addrColor = NexusUiKit.OK;
            } else if (hasAddr) {
                addrLine = Component.translatable(
                        E4mcLinkCatcherClient.isE4mc()
                                ? "screen.basenexus.lobby.link_e4mc"
                                : "screen.basenexus.lobby.link_lan",
                        E4mcLinkCatcherClient.getCapturedAddress());
                addrColor = NexusUiKit.CYAN;
            } else {
                addrLine = Component.translatable("screen.basenexus.lobby.link_waiting");
                addrColor = NexusUiKit.TEXT_DIM;
            }
            int maxW = PANEL_W - 32;
            String clipped = this.font.width(addrLine) > maxW
                    ? this.font.plainSubstrByWidth(addrLine.getString(), Math.max(24, maxW - 6)) + "..."
                    : addrLine.getString();
            g.drawCenteredString(this.font, clipped, left + PANEL_W / 2, top + 213, addrColor);
        } else {
            g.drawCenteredString(this.font,
                    Component.translatable("screen.basenexus.prologue.e4mc_hint"),
                    left + PANEL_W / 2, top + 206, NexusUiKit.TEXT_DIM);
        }

        renderingBody = true;
        try {
            super.render(g, mouseX, mouseY, partialTick);
        } finally {
            renderingBody = false;
        }
    }

    @Override
    public void onClose() {
        // ESC opens PauseMenu (Options / Save & Quit); returning to game snaps back into Lobby.
        if (minecraft != null) {
            minecraft.setScreen(new PauseScreen(true));
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
