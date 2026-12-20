package com.basenexus.client;

import com.basenexus.block.ShieldGateBlockEntity;
import com.basenexus.menu.ShieldGateMenu;
import com.basenexus.network.NexusPackets;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.neoforge.network.PacketDistributor;

public class ShieldGateScreen extends AbstractContainerScreen<ShieldGateMenu> {
    private final Button[] presetBtns = new Button[4];
    private Button styleBtn;
    private Button autoBtn;
    private Button toggleBtn;

    public ShieldGateScreen(ShieldGateMenu menu, Inventory inv, Component title) {
        super(menu, inv, title);
        this.imageWidth = 224;
        this.imageHeight = 194;
    }

    @Override
    protected void init() {
        super.init();
        int x = leftPos;
        int y = topPos;

        for (int i = 0; i < 4; i++) {
            final int idx = i;
            String label = ShieldGateBlockEntity.PRESET_WIDTHS[i] + "x" + ShieldGateBlockEntity.PRESET_HEIGHTS[i];
            presetBtns[i] = addRenderableWidget(Button.builder(Component.literal(label), b -> sendCfg(0, idx))
                    .bounds(x + 14 + i * 50, y + 44, 46, 20).build());
        }

        styleBtn = addRenderableWidget(Button.builder(Component.literal("Форма: Арка"), b -> sendCfg(4, 0))
                .bounds(x + 14, y + 72, 196, 20).build());

        autoBtn = addRenderableWidget(Button.builder(Component.literal("Авто: ВКЛ"), b -> sendCfg(2, 0))
                .bounds(x + 14, y + 98, 95, 20).build());

        toggleBtn = addRenderableWidget(Button.builder(Component.literal("Открыть (5с)"), b -> sendCfg(3, 0))
                .bounds(x + 115, y + 98, 95, 20).build());

        addRenderableWidget(Button.builder(Component.literal("§bБио-очистка (2000 FE)"), b -> sendCfg(5, 0))
                .bounds(x + 14, y + 124, 196, 20).build());
    }

    private void sendCfg(int actionId, int value) {
        PacketDistributor.sendToServer(new NexusPackets.GateConfigPayload(menu.getGatePos(), actionId, value));
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        int x = leftPos;
        int y = topPos;
        g.fill(x, y, x + imageWidth, y + imageHeight, 0xE6101620);
        g.renderOutline(x, y, imageWidth, imageHeight, 0xFF00D8FF);

        float pct = Math.min(1.0F, (float) menu.getShieldHp() / menu.getMaxShieldHp());
        g.fill(x + 14, y + 168, x + 210, y + 180, 0xFF1A222E);
        g.fill(x + 15, y + 169, x + 15 + Math.round(194 * pct), y + 179, 0xFF00CCFF);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        int curW = menu.getGateWidth();
        int curH = menu.getGateHeight();
        for (int i = 0; i < 4; i++) {
            if (presetBtns[i] != null) {
                boolean active = (ShieldGateBlockEntity.PRESET_WIDTHS[i] == curW
                        && ShieldGateBlockEntity.PRESET_HEIGHTS[i] == curH);
                String label = ShieldGateBlockEntity.PRESET_WIDTHS[i] + "x" + ShieldGateBlockEntity.PRESET_HEIGHTS[i];
                presetBtns[i].setMessage(Component.literal(active ? "§b[" + label + "]" : label));
            }
        }
        if (styleBtn != null) {
            styleBtn.setMessage(Component.literal(menu.getGateStyle() == ShieldGateBlockEntity.STYLE_ARCH
                    ? "Форма проёма: §bАрка"
                    : "Форма проёма: §eКвадрат"));
        }
        if (autoBtn != null) {
            autoBtn.setMessage(Component.literal(menu.isAutoMode() ? "Авто (12м): §aВКЛ" : "Авто: §cВЫКЛ"));
        }
        if (toggleBtn != null) {
            toggleBtn.setMessage(Component.literal(menu.isOpen() ? "Закрыть" : "Открыть (5с)"));
        }
        super.render(g, mouseX, mouseY, partialTick);
        renderTooltip(g, mouseX, mouseY);
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        g.drawString(font, title, 14, 12, 0x00E5FF, false);
        g.drawString(font, "Размер проёма (" + menu.getGateWidth() + "x" + menu.getGateHeight() + "):", 14, 30, 0xDDE6F0, false);
        g.drawString(font, "Щит Ядра (R=" + menu.getPlacedRadius() + "): " + menu.getShieldHp() + "/" + menu.getMaxShieldHp(), 14, 156, 0x99BBCC, false);
    }
}
