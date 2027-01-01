package com.basenexus.client;

import com.basenexus.client.ui.NexusUiKit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * OP-only Admin Diagnostic Console using NexusUiKit ("Nexus Tactical Dark").
 * Dispatches /basenexus admin subcommands cleanly.
 */
public class AdminDiagScreen extends Screen {
    private static final int PANEL_W = 340;
    private static final int PANEL_H = 220;

    private int px;
    private int py;
    private Component lastFeedback = Component.empty();
    private int lastFeedbackColor = NexusUiKit.TEXT_SECONDARY;

    public static void open() {
        Minecraft.getInstance().setScreen(new AdminDiagScreen());
    }

    public AdminDiagScreen() {
        super(Component.translatable("gui.basenexus.admin.title"));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private boolean renderingBody = false;

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        if (renderingBody) return; // Prevent MC 1.21.1 super.render() from painting over panel/text
        g.fill(0, 0, this.width, this.height, NexusUiKit.BG_BACKDROP);
    }

    private boolean isOp() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player != null && mc.player.hasPermissions(2);
    }

    @Override
    protected void init() {
        px = (this.width - PANEL_W) / 2;
        py = (this.height - PANEL_H) / 2;
        clearWidgets();

        addRenderableWidget(NexusUiKit.button(px + PANEL_W - 22, py + 4, 17, 15,
                Component.literal("×"), b -> onClose(), NexusUiKit.ALERT));

        boolean op = isOp();

        // Section 1: Spawn Core Tiers T0 - T5
        int tierY = py + 44;
        int tierW = 50;
        for (int t = 0; t <= 5; t++) {
            final int tier = t;
            var btn = NexusUiKit.button(px + 14 + t * (tierW + 3), tierY, tierW, 20,
                    Component.literal("T" + t), b -> dispatchAdmin("core spawn " + tier),
                    t >= 4 ? NexusUiKit.AMBER : NexusUiKit.CYAN,
                    Component.translatable("gui.basenexus.admin.spawn_core.tooltip", t));
            btn.active = op;
            btn.setLocked(!op);
            addRenderableWidget(btn);
        }

        // Section 2: Event Triggers (Siege / Breach / Blackout / Wave)
        int evY = py + 88;
        int evW = 76;
        String[][] events = {
                {"gui.basenexus.admin.evt.siege",    "trigger siege"},
                {"gui.basenexus.admin.evt.breach",   "trigger breach"},
                {"gui.basenexus.admin.evt.blackout", "trigger blackout"},
                {"gui.basenexus.admin.evt.wave",     "trigger wave"}
        };
        int[] evColors = {NexusUiKit.AMBER, NexusUiKit.ALERT, NexusUiKit.ALERT, NexusUiKit.BIO};
        for (int i = 0; i < events.length; i++) {
            final String cmd = events[i][1];
            var btn = NexusUiKit.button(px + 14 + i * (evW + 3), evY, evW, 20,
                    Component.translatable(events[i][0]), b -> dispatchAdmin(cmd), evColors[i]);
            btn.active = op;
            btn.setLocked(!op);
            addRenderableWidget(btn);
        }

        // Section 3: Diagnostics & Cleanup
        int diagY = py + 132;
        int diagW = 100;
        var inspectBtn = NexusUiKit.button(px + 14, diagY, diagW, 22,
                Component.translatable("gui.basenexus.admin.inspect_ports"),
                b -> dispatchAdmin("ports 5"), NexusUiKit.CYAN,
                Component.translatable("gui.basenexus.admin.inspect_ports.tooltip"));
        inspectBtn.active = op;
        inspectBtn.setLocked(!op);
        addRenderableWidget(inspectBtn);

        var swarmBtn = NexusUiKit.button(px + 120, diagY, diagW, 22,
                Component.translatable("gui.basenexus.admin.swarm"),
                b -> dispatchAdmin("swarm"), NexusUiKit.OK,
                Component.translatable("gui.basenexus.admin.swarm.tooltip"));
        swarmBtn.active = op;
        swarmBtn.setLocked(!op);
        addRenderableWidget(swarmBtn);

        var clearBtn = NexusUiKit.button(px + 226, diagY, diagW, 22,
                Component.translatable("gui.basenexus.admin.clear_zone"),
                b -> dispatchAdmin("clearzone 16"), NexusUiKit.ALERT,
                Component.translatable("gui.basenexus.admin.clear_zone.tooltip"));
        clearBtn.active = op;
        clearBtn.setLocked(!op);
        addRenderableWidget(clearBtn);

        // Quick return button
        addRenderableWidget(NexusUiKit.button(px + PANEL_W / 2 - 48, py + PANEL_H - 28, 96, 18,
                Component.translatable("gui.basenexus.admin.close"), b -> onClose(), NexusUiKit.TEXT_SECONDARY));
    }

    private void dispatchAdmin(String subcommand) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) return;
        if (!mc.player.hasPermissions(2)) {
            lastFeedback = Component.translatable("gui.basenexus.admin.op_required");
            lastFeedbackColor = NexusUiKit.ALERT;
            return;
        }
        String full = "basenexus admin " + subcommand;
        mc.player.connection.sendCommand(full);
        lastFeedback = Component.translatable("gui.basenexus.admin.dispatched", "/" + full);
        lastFeedbackColor = NexusUiKit.OK;
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(g, mouseX, mouseY, partialTick);

        boolean op = isOp();
        int accent = op ? NexusUiKit.AMBER : NexusUiKit.ALERT;
        NexusUiKit.drawPanel(g, px, py, PANEL_W, PANEL_H, accent);
        NexusUiKit.drawHeaderBar(g, font, px, py, PANEL_W, 20,
                Component.translatable("gui.basenexus.admin.title"), accent);

        g.drawString(font, Component.translatable("gui.basenexus.admin.sec.cores"),
                px + 14, py + 31, NexusUiKit.CYAN, false);
        g.drawString(font, Component.translatable("gui.basenexus.admin.sec.events"),
                px + 14, py + 75, NexusUiKit.AMBER, false);
        g.drawString(font, Component.translatable("gui.basenexus.admin.sec.diag"),
                px + 14, py + 119, NexusUiKit.TEXT_SECONDARY, false);

        NexusUiKit.drawSubPanel(g, px + 14, py + 162, PANEL_W - 28, 22, op ? NexusUiKit.BORDER_STEEL : NexusUiKit.ALERT);
        if (!op) {
            g.drawCenteredString(font, Component.translatable("gui.basenexus.admin.op_required"),
                    px + PANEL_W / 2, py + 169, NexusUiKit.ALERT);
        } else if (!lastFeedback.getString().isEmpty()) {
            g.drawString(font, lastFeedback, px + 20, py + 169, lastFeedbackColor, false);
        } else {
            g.drawString(font, Component.translatable("gui.basenexus.admin.ready"),
                    px + 20, py + 169, NexusUiKit.TEXT_DIM, false);
        }

        renderingBody = true;
        try {
            super.render(g, mouseX, mouseY, partialTick);
        } finally {
            renderingBody = false;
        }
    }
}
