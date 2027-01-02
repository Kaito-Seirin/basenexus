package com.basenexus.client;

import com.basenexus.client.ui.HoloVoidBackdrop;
import com.basenexus.client.ui.NexusUiKit;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.Locale;

/**
 * First-join modal letting players choose:
 *   - Ordinary Survival (sandbox, full PDA unlocked immediately)
 *   - Start with Prologue (Aegis-Nexus Site-01 16-chunk megacomplex escape!)
 * Includes Callsign EditBox (auto-detects Kaito / Nikita / Specialist voice clips)
 * and Solo vs Co-op (e4mc) toggle.
 *
 * ZERO hardcoded Russian/English UI text — 100% Component.translatable!
 */
public class WorldStartChoiceScreen extends Screen {
    @FunctionalInterface
    public interface ChoiceHandler {
        void onChoose(boolean startPrologue, String callsign, boolean coopMode);
    }

    private static ChoiceHandler choiceHandler = (start, cs, coop) -> {};

    private static final int PANEL_W = 352;
    private static final int PANEL_H = 228;

    private final String defaultCallsign;
    private boolean coopMode = false;
    private boolean renderingBody = false;
    private int left;
    private int top;
    private EditBox callsignBox;
    private NexusUiKit.TacticalButton modeToggleBtn;

    public WorldStartChoiceScreen(String defaultCallsign) {
        super(Component.translatable("screen.basenexus.start.title"));
        this.defaultCallsign = (defaultCallsign == null || defaultCallsign.isBlank()) ? "Specialist" : defaultCallsign;
    }

    public static void setChoiceHandler(ChoiceHandler handler) {
        choiceHandler = handler != null ? handler : (start, cs, coop) -> {};
    }

    public static void open(String defaultCallsign) {
        Minecraft mc = Minecraft.getInstance();
        if (!(mc.screen instanceof WorldStartChoiceScreen)) {
            mc.setScreen(new WorldStartChoiceScreen(defaultCallsign));
        }
    }

    @Override
    protected void init() {
        left = (this.width - PANEL_W) / 2;
        top = (this.height - PANEL_H) / 2;

        callsignBox = new EditBox(this.font, left + 18, top + 64, 210, 18,
                Component.translatable("screen.basenexus.start.callsign_label"));
        callsignBox.setMaxLength(24);
        callsignBox.setValue(defaultCallsign);
        this.addRenderableWidget(callsignBox);

        modeToggleBtn = this.addRenderableWidget(NexusUiKit.button(
                left + 236, top + 63, 98, 20,
                Component.translatable("screen.basenexus.start.mode_solo"),
                b -> {
                    coopMode = !coopMode;
                    modeToggleBtn.setMessage(Component.translatable(coopMode
                            ? "screen.basenexus.start.mode_coop"
                            : "screen.basenexus.start.mode_solo"));
                }, NexusUiKit.CYAN));

        // Left card action: Ordinary Survival
        this.addRenderableWidget(NexusUiKit.button(
                left + 18, top + PANEL_H - 42, 150, 24,
                Component.translatable("screen.basenexus.start.btn_survival"),
                b -> submit(false), NexusUiKit.OK));

        // Right card action: Start with Prologue (Aegis-Nexus Site-01)
        this.addRenderableWidget(NexusUiKit.button(
                left + 184, top + PANEL_H - 42, 150, 24,
                Component.translatable("screen.basenexus.start.btn_prologue"),
                b -> submit(true), NexusUiKit.AMBER));
    }

    private void submit(boolean startPrologue) {
        String cs = callsignBox != null ? callsignBox.getValue().trim() : defaultCallsign;
        if (cs.isEmpty()) cs = defaultCallsign;
        choiceHandler.onChoose(startPrologue, cs, coopMode);
        if (startPrologue) {
            if (coopMode) {
                // V28.1: Open Holographic Co-op Lobby immediately so Host can share E4MC/LAN link before generation!
                if (minecraft != null) {
                    minecraft.setScreen(new PrologueLobbyScreen());
                }
            } else {
                // Solo: open opaque dark loading screen immediately so plain world never flashes
                PrologueLoadingScreen.updateProgress("GENERATING", 0.0F, false);
            }
        } else {
            this.onClose();
        }
    }

    private String detectVoiceBadge(String raw) {
        String low = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        if (low.contains("kaito") || low.contains("\u043a\u0430\u0439\u0442\u043e")) return "KAITO";
        if (low.contains("nikita") || low.contains("\u043d\u0438\u043a\u0438\u0442")) return "NIKITA";
        return "SPECIALIST";
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        if (renderingBody) return; // Prevent MC 1.21.1 super.render() from painting over panel/text.
        HoloVoidBackdrop.render(g, this.width, this.height, partialTick);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        HoloVoidBackdrop.render(g, this.width, this.height, partialTick);
        NexusUiKit.drawPanel(g, left, top, PANEL_W, PANEL_H, NexusUiKit.CYAN);
        NexusUiKit.drawHeaderBar(g, this.font, left + 2, top + 2, PANEL_W - 4, 24,
                Component.translatable("screen.basenexus.start.title"), NexusUiKit.CYAN);

        g.drawString(this.font, Component.translatable("screen.basenexus.start.subtitle"),
                left + 18, top + 34, NexusUiKit.TEXT_SECONDARY, false);

        // Callsign header + detected voice badge
        g.drawString(this.font, Component.translatable("screen.basenexus.start.callsign_label"),
                left + 18, top + 51, NexusUiKit.TEXT_PRIMARY, false);
        String badge = detectVoiceBadge(callsignBox != null ? callsignBox.getValue() : defaultCallsign);
        Component voiceTag = Component.translatable("screen.basenexus.start.voice_tag", badge);
        g.drawString(this.font, voiceTag, left + 18, top + 87, NexusUiKit.CYAN, false);

        // Two visual summary cards
        NexusUiKit.drawSubPanelWithBrackets(g, left + 18, top + 104, 150, 72, NexusUiKit.BORDER_STEEL, NexusUiKit.OK);
        g.drawString(this.font, Component.translatable("screen.basenexus.start.survival_title"),
                left + 26, top + 112, NexusUiKit.OK, false);
        g.drawWordWrap(this.font, Component.translatable("screen.basenexus.start.survival_desc"),
                left + 26, top + 126, 134, NexusUiKit.TEXT_SECONDARY);

        NexusUiKit.drawSubPanelWithBrackets(g, left + 184, top + 104, 150, 72, NexusUiKit.BORDER_STEEL, NexusUiKit.AMBER);
        g.drawString(this.font, Component.translatable("screen.basenexus.start.prologue_title"),
                left + 192, top + 112, NexusUiKit.AMBER, false);
        g.drawWordWrap(this.font, Component.translatable("screen.basenexus.start.prologue_desc"),
                left + 192, top + 126, 134, NexusUiKit.TEXT_SECONDARY);

        renderingBody = true;
        try {
            super.render(g, mouseX, mouseY, partialTick);
        } finally {
            renderingBody = false;
        }
    }

    @Override
    public boolean shouldCloseOnEsc() {
        return false; // Force deliberate start choice (Ordinary Survival or Prologue!)
    }

    @Override
    public boolean isPauseScreen() {
        return true;
    }
}
