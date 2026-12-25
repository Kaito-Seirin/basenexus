package com.basenexus.client;

import com.basenexus.config.BaseNexusConfig;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.common.ModConfigSpec;

public class BaseNexusConfigScreen extends Screen {
    private final Screen parent;

    public BaseNexusConfigScreen(Screen parent) {
        super(Component.literal("Настройки Base Nexus"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int cx = width / 2 - 110;
        int y = 34;

        addRenderableWidget(Button.builder(label("Купол щита", BaseNexusConfig.RENDER_SHIELD_DOME.get()), b -> {
            BaseNexusConfig.RENDER_SHIELD_DOME.set(!BaseNexusConfig.RENDER_SHIELD_DOME.get());
            b.setMessage(label("Купол щита", BaseNexusConfig.RENDER_SHIELD_DOME.get()));
        }).bounds(cx, y, 220, 20).build());

        addRenderableWidget(Button.builder(label("Лучи и кристалл Ядра", BaseNexusConfig.RENDER_CORE_BEAMS.get()), b -> {
            BaseNexusConfig.RENDER_CORE_BEAMS.set(!BaseNexusConfig.RENDER_CORE_BEAMS.get());
            b.setMessage(label("Лучи и кристалл Ядра", BaseNexusConfig.RENDER_CORE_BEAMS.get()));
        }).bounds(cx, y + 22, 220, 20).build());

        addRenderableWidget(Button.builder(label("HUD телеметрии", BaseNexusConfig.SHOW_TELEMETRY_HUD.get()), b -> {
            BaseNexusConfig.SHOW_TELEMETRY_HUD.set(!BaseNexusConfig.SHOW_TELEMETRY_HUD.get());
            b.setMessage(label("HUD телеметрии", BaseNexusConfig.SHOW_TELEMETRY_HUD.get()));
        }).bounds(cx, y + 44, 220, 20).build());

        addRenderableWidget(Button.builder(Component.literal("Множитель щита: " + BaseNexusConfig.SHIELD_MULT.get() + "x"), b -> {
            double next = BaseNexusConfig.SHIELD_MULT.get() >= 3.0 ? 0.5 : BaseNexusConfig.SHIELD_MULT.get() + 0.5;
            BaseNexusConfig.SHIELD_MULT.set(next);
            b.setMessage(Component.literal("Множитель щита: " + next + "x"));
        }).bounds(cx, y + 68, 220, 20).build());

        addRenderableWidget(Button.builder(Component.literal("Множитель энергии: " + BaseNexusConfig.ENERGY_MULT.get() + "x"), b -> {
            double next = BaseNexusConfig.ENERGY_MULT.get() >= 3.0 ? 0.5 : BaseNexusConfig.ENERGY_MULT.get() + 0.5;
            BaseNexusConfig.ENERGY_MULT.set(next);
            b.setMessage(Component.literal("Множитель энергии: " + next + "x"));
        }).bounds(cx, y + 90, 220, 20).build());

        addVolumeButton(cx, y + 116, "Громкость щита", BaseNexusConfig.SHIELD_HUM_VOLUME);
        addVolumeButton(cx, y + 138, "Громкость ворот", BaseNexusConfig.GATE_SOUND_VOLUME);
        addVolumeButton(cx, y + 160, "Громкость эффектов", BaseNexusConfig.NEXUS_SFX_VOLUME);

        addRenderableWidget(Button.builder(voiceLabel(), b -> {
            if (!BaseNexusConfig.VOICE_ANNOUNCEMENTS.get()) {
                BaseNexusConfig.VOICE_ANNOUNCEMENTS.set(true);
                BaseNexusConfig.VOICE_LANGUAGE.set("en");
            } else if ("en".equalsIgnoreCase(BaseNexusConfig.VOICE_LANGUAGE.get())) {
                BaseNexusConfig.VOICE_LANGUAGE.set("ru");
            } else {
                BaseNexusConfig.VOICE_ANNOUNCEMENTS.set(false);
            }
            b.setMessage(voiceLabel());
        }).bounds(cx, y + 182, 220, 20).build());

        addRenderableWidget(Button.builder(Component.literal("Сохранить и назад"), b -> onClose())
                .bounds(cx, y + 206, 220, 20).build());
    }

    private void addVolumeButton(int x, int y, String title, ModConfigSpec.DoubleValue opt) {
        addRenderableWidget(Button.builder(volLabel(title, opt.get()), b -> {
            double cur = Math.round(opt.get() * 10.0) / 10.0;
            double next = cur >= 1.0 ? 0.0 : Math.round((cur + 0.1) * 10.0) / 10.0;
            opt.set(next);
            b.setMessage(volLabel(title, next));
        }).bounds(x, y, 220, 20).build());
    }

    private Component volLabel(String title, double v) {
        int pct = (int) Math.round(v * 100.0);
        return Component.literal(title + ": " + (pct == 0 ? "§cВЫКЛ (0%)" : "§e" + pct + "%"));
    }

    private Component voiceLabel() {
        if (!BaseNexusConfig.VOICE_ANNOUNCEMENTS.get()) {
            return Component.literal("Голос оповещений: §cВЫКЛ");
        }
        String lang = BaseNexusConfig.VOICE_LANGUAGE.get();
        return Component.literal("Голос оповещений: §a" + ("ru".equalsIgnoreCase(lang) ? "RU (заглушки)" : "EN"));
    }

    private Component label(String name, boolean state) {
        return Component.literal(name + ": " + (state ? "§aВКЛ" : "§cВЫКЛ"));
    }

    @Override
    public void onClose() {
        BaseNexusConfig.SPEC.save();
        if (minecraft != null) minecraft.setScreen(parent);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float pt) {
        g.fill(0, 0, width, height, 0xCC0A1018);
        super.render(g, mx, my, pt);
        g.drawCenteredString(font, title, width / 2, 14, 0x55FFFF);
    }
}
