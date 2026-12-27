package com.basenexus.client;

import com.basenexus.block.ShieldGateBlockEntity;
import com.basenexus.client.ui.NexusUiKit;
import com.basenexus.client.ui.NexusUiKit.TacticalButton;
import com.basenexus.menu.ShieldGateMenu;
import com.basenexus.network.NexusPackets;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.neoforge.network.PacketDistributor;

public class ShieldGateScreen extends AbstractContainerScreen<ShieldGateMenu> {
    private final TacticalButton[] presetBtns = new TacticalButton[4];
    private TacticalButton styleBtn;
    private TacticalButton autoBtn;
    private TacticalButton toggleBtn;

    public ShieldGateScreen(ShieldGateMenu menu, Inventory inv, Component title) {
        super(menu, inv, title);
        this.imageWidth = 224;
        this.imageHeight = 196;
    }

    @Override
    protected void init() {
        super.init();
        int x = leftPos;
        int y = topPos;

        for (int i = 0; i < 4; i++) {
            final int idx = i;
            String label = ShieldGateBlockEntity.PRESET_WIDTHS[i] + "x" + ShieldGateBlockEntity.PRESET_HEIGHTS[i];
            presetBtns[i] = addRenderableWidget(NexusUiKit.button(x + 14 + i * 50, y + 44, 46, 20,
                    Component.literal(label), b -> sendCfg(0, idx), NexusUiKit.CYAN));
        }

        styleBtn = addRenderableWidget(NexusUiKit.button(x + 14, y + 72, 196, 20,
                Component.translatable("gui.basenexus.gate.style_arch"), b -> sendCfg(4, 0), NexusUiKit.CYAN));

        autoBtn = addRenderableWidget(NexusUiKit.button(x + 14, y + 98, 95, 20,
                Component.translatable("gui.basenexus.gate.auto_on"), b -> sendCfg(2, 0), NexusUiKit.OK));

        toggleBtn = addRenderableWidget(NexusUiKit.button(x + 115, y + 98, 95, 20,
                Component.translatable("gui.basenexus.gate.open_timed"), b -> sendCfg(3, 0), NexusUiKit.AMBER));

        addRenderableWidget(NexusUiKit.button(x + 14, y + 124, 196, 20,
                Component.translatable("gui.basenexus.gate.biopurge"), b -> sendCfg(5, 0), NexusUiKit.BIO));
    }

    private void sendCfg(int actionId, int value) {
        PacketDistributor.sendToServer(new NexusPackets.GateConfigPayload(menu.getGatePos(), actionId, value));
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        int x = leftPos;
        int y = topPos;
        int accent = menu.isOpen() ? NexusUiKit.OK : NexusUiKit.CYAN;
        NexusUiKit.drawPanel(g, x, y, imageWidth, imageHeight, accent);
        NexusUiKit.drawHeaderBar(g, x, y, imageWidth, 21, accent);

        NexusUiKit.drawSegmentedGauge(g, font, x + 14, y + 168, 196, 14,
                menu.getShieldHp(), Math.max(1, menu.getMaxShieldHp()), 20,
                NexusUiKit.CYAN,
                Component.translatable("gui.basenexus.terminal.bar.shield").getString(),
                menu.getShieldHp() + "/" + menu.getMaxShieldHp());
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        int curW = menu.getGateWidth();
        int curH = menu.getGateHeight();
        for (int i = 0; i < 4; i++) {
            if (presetBtns[i] != null) {
                boolean active = (ShieldGateBlockEntity.PRESET_WIDTHS[i] == curW
                        && ShieldGateBlockEntity.PRESET_HEIGHTS[i] == curH);
                presetBtns[i].setSelected(active);
            }
        }
        if (styleBtn != null) {
            boolean arch = menu.getGateStyle() == ShieldGateBlockEntity.STYLE_ARCH;
            styleBtn.setAccent(arch ? NexusUiKit.CYAN : NexusUiKit.AMBER);
            styleBtn.setMessage(Component.translatable(arch
                    ? "gui.basenexus.gate.style_arch" : "gui.basenexus.gate.style_square"));
        }
        if (autoBtn != null) {
            boolean on = menu.isAutoMode();
            autoBtn.setSelected(on);
            autoBtn.setAccent(on ? NexusUiKit.OK : NexusUiKit.ALERT);
            autoBtn.setMessage(Component.translatable(on
                    ? "gui.basenexus.gate.auto_on" : "gui.basenexus.gate.auto_off"));
        }
        if (toggleBtn != null) {
            boolean open = menu.isOpen();
            toggleBtn.setSelected(open);
            toggleBtn.setAccent(open ? NexusUiKit.OK : NexusUiKit.AMBER);
            toggleBtn.setMessage(Component.translatable(open
                    ? "gui.basenexus.gate.close" : "gui.basenexus.gate.open_timed"));
        }
        super.render(g, mouseX, mouseY, partialTick);
        renderTooltip(g, mouseX, mouseY);
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        g.drawString(font, title, 12, 7, NexusUiKit.CYAN, false);
        g.drawString(font, Component.translatable("gui.basenexus.gate.size_header",
                menu.getGateWidth(), menu.getGateHeight()), 14, 30, NexusUiKit.TEXT_SECONDARY, false);
        g.drawString(font, Component.translatable("gui.basenexus.gate.core_radius",
                menu.getPlacedRadius()), 14, 154, NexusUiKit.TEXT_SECONDARY, false);
    }
}
