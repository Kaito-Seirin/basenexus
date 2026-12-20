package com.basenexus.client;

import com.basenexus.menu.CoreCoolingUnitMenu;
import com.basenexus.network.NexusPackets;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.neoforge.network.PacketDistributor;

public class CoreCoolingUnitScreen extends AbstractContainerScreen<CoreCoolingUnitMenu> {
    public CoreCoolingUnitScreen(CoreCoolingUnitMenu menu, Inventory inv, Component title) {
        super(menu, inv, title);
        this.imageWidth = 224;
        this.imageHeight = 200;
        this.inventoryLabelX = 32;
        this.inventoryLabelY = 106;
    }

    @Override
    protected void init() {
        super.init();
        addRenderableWidget(Button.builder(Component.literal("§cДемонтировать узел"), b ->
                PacketDistributor.sendToServer(new NexusPackets.CoolingUnitActionPayload(menu.getUnitPos(), 0)))
                .bounds(leftPos + 74, topPos + 82, 134, 18).build());
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        int x = leftPos;
        int y = topPos;
        g.fill(x, y, x + imageWidth, y + imageHeight, 0xE6101620);
        g.renderOutline(x, y, imageWidth, imageHeight, 0xFF00D8FF);

        // Input & output bucket slots
        g.fill(x + 25, y + 43, x + 43, y + 61, 0xFF1A2433);
        g.renderOutline(x + 25, y + 43, 18, 18, 0xFF3388AA);
        g.fill(x + 25, y + 77, x + 43, y + 95, 0xFF1A2433);
        g.renderOutline(x + 25, y + 77, 18, 18, 0xFF3388AA);

        // Fluid tank gauge
        int gx = x + 52;
        int gy = y + 36;
        int gw = 14;
        int gh = 62;
        g.fill(gx, gy, gx + gw, gy + gh, 0xFF0B1018);
        g.renderOutline(gx, gy, gw, gh, 0xFF00AACC);

        float pct = Math.min(1.0F, menu.getFluidAmount() / (float) menu.getFluidCapacity());
        int fillH = Math.round((gh - 2) * pct);
        if (fillH > 0) {
            int col = menu.getFluidKind() == 2 ? 0xFF44FFCC : 0xFF2288FF;
            g.fill(gx + 1, gy + gh - 1 - fillH, gx + gw - 1, gy + gh - 1, col);
        }

        // Slots background for player inventory
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                int sx = x + 31 + col * 18;
                int sy = y + 117 + row * 18;
                g.fill(sx, sy, sx + 18, sy + 18, 0xFF18202C);
                g.renderOutline(sx, sy, 18, 18, 0xFF2A394C);
            }
        }
        for (int col = 0; col < 9; col++) {
            int sx = x + 31 + col * 18;
            int sy = y + 175;
            g.fill(sx, sy, sx + 18, sy + 18, 0xFF18202C);
            g.renderOutline(sx, sy, 18, 18, 0xFF2A394C);
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        renderTooltip(g, mouseX, mouseY);
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        g.drawString(font, title, 14, 12, 0x00E5FF, false);
        String fluidName = switch (menu.getFluidKind()) {
            case 2 -> "§bTFMG Хладагент (x4)";
            case 1 -> "§9Вода (x2.5)";
            default -> "§7Пусто";
        };
        g.drawString(font, "Бак: " + menu.getFluidAmount() + "/" + menu.getFluidCapacity() + " mB", 74, 36, 0xDDE6F0, false);
        g.drawString(font, fluidName, 74, 48, 0xFFFFFF, false);
        g.drawString(font, "Перегрев Ядра: " + menu.getCoreOverheatPct() + "%", 74, 60, 0xFFCC66, false);
        String status = menu.isCoolingActive() ? "§aОхлаждение активно" : (menu.getCoreCooldownSec() > 0 ? "§eКД: " + menu.getCoreCooldownSec() + "с" : "§7Ожидание");
        g.drawString(font, status, 74, 71, 0xFFFFFF, false);
        g.drawString(font, playerInventoryTitle, inventoryLabelX, inventoryLabelY, 0x99BBCC, false);
    }
}
