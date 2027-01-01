package com.basenexus.client;

import com.basenexus.client.ui.NexusUiKit;
import com.basenexus.config.BaseNexusConfig;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.common.ModConfigSpec;

public class BaseNexusConfigScreen extends Screen {
    private final Screen parent;
    private boolean renderingBody = false;

    public BaseNexusConfigScreen(Screen parent) {
        super(Component.translatable("screen.basenexus.config.title"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int cx = width / 2 - 110;
        int y = 34;

        addRenderableWidget(NexusUiKit.button(cx, y, 220, 20,
                label("screen.basenexus.config.shield_dome", BaseNexusConfig.RENDER_SHIELD_DOME.get()), b -> {
                    BaseNexusConfig.RENDER_SHIELD_DOME.set(!BaseNexusConfig.RENDER_SHIELD_DOME.get());
                    b.setMessage(label("screen.basenexus.config.shield_dome", BaseNexusConfig.RENDER_SHIELD_DOME.get()));
                }, NexusUiKit.CYAN));

        addRenderableWidget(NexusUiKit.button(cx, y + 22, 220, 20,
                label("screen.basenexus.config.core_beams", BaseNexusConfig.RENDER_CORE_BEAMS.get()), b -> {
                    BaseNexusConfig.RENDER_CORE_BEAMS.set(!BaseNexusConfig.RENDER_CORE_BEAMS.get());
                    b.setMessage(label("screen.basenexus.config.core_beams", BaseNexusConfig.RENDER_CORE_BEAMS.get()));
                }, NexusUiKit.CYAN));

        addRenderableWidget(NexusUiKit.button(cx, y + 44, 220, 20,
                label("screen.basenexus.config.telemetry_hud", BaseNexusConfig.SHOW_TELEMETRY_HUD.get()), b -> {
                    BaseNexusConfig.SHOW_TELEMETRY_HUD.set(!BaseNexusConfig.SHOW_TELEMETRY_HUD.get());
                    b.setMessage(label("screen.basenexus.config.telemetry_hud", BaseNexusConfig.SHOW_TELEMETRY_HUD.get()));
                }, NexusUiKit.CYAN));

        addRenderableWidget(NexusUiKit.button(cx, y + 68, 220, 20,
                Component.translatable("screen.basenexus.config.shield_mult", BaseNexusConfig.SHIELD_MULT.get()), b -> {
                    double next = BaseNexusConfig.SHIELD_MULT.get() >= 3.0 ? 0.5 : BaseNexusConfig.SHIELD_MULT.get() + 0.5;
                    BaseNexusConfig.SHIELD_MULT.set(next);
                    b.setMessage(Component.translatable("screen.basenexus.config.shield_mult", next));
                }, NexusUiKit.AMBER));

        addRenderableWidget(NexusUiKit.button(cx, y + 90, 220, 20,
                Component.translatable("screen.basenexus.config.energy_mult", BaseNexusConfig.ENERGY_MULT.get()), b -> {
                    double next = BaseNexusConfig.ENERGY_MULT.get() >= 3.0 ? 0.5 : BaseNexusConfig.ENERGY_MULT.get() + 0.5;
                    BaseNexusConfig.ENERGY_MULT.set(next);
                    b.setMessage(Component.translatable("screen.basenexus.config.energy_mult", next));
                }, NexusUiKit.AMBER));

        addVolumeButton(cx, y + 116, "screen.basenexus.config.shield_vol", BaseNexusConfig.SHIELD_HUM_VOLUME);
        addVolumeButton(cx, y + 138, "screen.basenexus.config.gate_vol", BaseNexusConfig.GATE_SOUND_VOLUME);
        addVolumeButton(cx, y + 160, "screen.basenexus.config.sfx_vol", BaseNexusConfig.NEXUS_SFX_VOLUME);

        addRenderableWidget(NexusUiKit.button(cx, y + 182, 220, 20, voiceLabel(), b -> {
            if (!BaseNexusConfig.VOICE_ANNOUNCEMENTS.get()) {
                BaseNexusConfig.VOICE_ANNOUNCEMENTS.set(true);
                BaseNexusConfig.VOICE_LANGUAGE.set("en");
            } else if ("en".equalsIgnoreCase(BaseNexusConfig.VOICE_LANGUAGE.get())) {
                BaseNexusConfig.VOICE_LANGUAGE.set("ru");
            } else {
                BaseNexusConfig.VOICE_ANNOUNCEMENTS.set(false);
            }
            b.setMessage(voiceLabel());
        }, NexusUiKit.CYAN));

        addRenderableWidget(NexusUiKit.button(cx, y + 206, 220, 20,
                Component.translatable("screen.basenexus.config.save_back"), b -> onClose(), NexusUiKit.OK));
    }

    private void addVolumeButton(int x, int y, String titleKey, ModConfigSpec.DoubleValue opt) {
        addRenderableWidget(NexusUiKit.button(x, y, 220, 20, volLabel(titleKey, opt.get()), b -> {
            double cur = Math.round(opt.get() * 10.0) / 10.0;
            double next = cur >= 1.0 ? 0.0 : Math.round((cur + 0.1) * 10.0) / 10.0;
            opt.set(next);
            b.setMessage(volLabel(titleKey, next));
        }, NexusUiKit.CYAN));
    }

    private Component volLabel(String titleKey, double v) {
        int pct = (int) Math.round(v * 100.0);
        Component name = Component.translatable(titleKey);
        return pct == 0
                ? Component.translatable("screen.basenexus.config.vol_off", name)
                : Component.translatable("screen.basenexus.config.vol_pct", name, pct);
    }

    private Component voiceLabel() {
        if (!BaseNexusConfig.VOICE_ANNOUNCEMENTS.get()) {
            return Component.translatable("screen.basenexus.config.voice_off");
        }
        String lang = BaseNexusConfig.VOICE_LANGUAGE.get();
        Component langLabel = "ru".equalsIgnoreCase(lang)
                ? Component.translatable("screen.basenexus.config.voice_ru")
                : Component.literal("EN");
        return Component.translatable("screen.basenexus.config.voice_on", langLabel);
    }

    private Component label(String nameKey, boolean state) {
        return Component.translatable("screen.basenexus.config.toggle",
                Component.translatable(nameKey),
                Component.translatable(state ? "screen.basenexus.config.on" : "screen.basenexus.config.off"));
    }

    @Override
    public void onClose() {
        BaseNexusConfig.SPEC.save();
        if (minecraft != null) minecraft.setScreen(parent);
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        if (renderingBody) return; // Prevent MC 1.21.1 super.render() from painting over panel/text
        g.fill(0, 0, width, height, NexusUiKit.BG_BACKDROP);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        this.renderBackground(g, mx, my, pt);
        int px = width / 2 - 126;
        int py = 6;
        int pw = 252;
        int ph = 262;
        NexusUiKit.drawPanel(g, px, py, pw, ph, NexusUiKit.CYAN, true);
        NexusUiKit.drawHeaderBar(g, font, px + 2, py + 2, pw - 4, 20, title, NexusUiKit.CYAN);

        renderingBody = true;
        try {
            super.render(g, mx, my, pt);
        } finally {
            renderingBody = false;
        }
    }
}
