package com.basenexus.client;

import com.basenexus.client.ui.NexusUiKit;
import com.basenexus.menu.CoreCoolingUnitMenu;
import com.basenexus.network.NexusPackets;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Core Cooling Unit screen styled with NexusUiKit.
 * Preserves EXACT slot coordinates from CoreCoolingUnitMenu:
 *   Input bucket: (26, 44)  -> frame at (25, 43)
 *   Output bucket: (26, 78) -> frame at (25, 77)
 *   Player inventory: (32+c*18, 118+r*18) -> frame at (31+c*18, 117+r*18)
 *   Hotbar: (32+c*18, 176) -> frame at (31+c*18, 175)
 */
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
        addRenderableWidget(NexusUiKit.button(leftPos + 74, topPos + 82, 134, 18,
                Component.translatable("gui.basenexus.cooling.dismantle"), b ->
                        PacketDistributor.sendToServer(new NexusPackets.CoolingUnitActionPayload(menu.getUnitPos(), 0)),
                NexusUiKit.ALERT));
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        int x = leftPos;
        int y = topPos;
        int accent = menu.isCoolingActive() ? NexusUiKit.CYAN : NexusUiKit.BORDER_STEEL;
        NexusUiKit.drawPanel(g, x, y, imageWidth, imageHeight, menu.isCoolingActive() ? NexusUiKit.CYAN : NexusUiKit.AMBER);
        NexusUiKit.drawHeaderBar(g, x, y, imageWidth, 21, menu.isCoolingActive() ? NexusUiKit.CYAN : NexusUiKit.AMBER);

        // Input & output bucket slots (exact coordinates)
        NexusUiKit.drawSlotFrame(g, x + 25, y + 43, true, NexusUiKit.CYAN);
        NexusUiKit.drawSlotFrame(g, x + 25, y + 77, true, NexusUiKit.AMBER);

        // Vertical segmented coolant tank gauge
        int tankCol = menu.getFluidKind() == 2 ? NexusUiKit.OK : NexusUiKit.CYAN;
        NexusUiKit.drawVerticalSegmentedTank(g, x + 52, y + 36, 14, 62,
                menu.getFluidAmount(), menu.getFluidCapacity(), 12, tankCol);

        // Telemetry info backing
        NexusUiKit.drawSubPanel(g, x + 72, y + 32, 138, 46, accent);

        // Player inventory slots (exact coordinates)
        for (int row = 0; row < 3; row++) {
            for (int col = 0; col < 9; col++) {
                NexusUiKit.drawSlotFrame(g, x + 31 + col * 18, y + 117 + row * 18, true, NexusUiKit.BORDER_STEEL);
            }
        }
        for (int col = 0; col < 9; col++) {
            NexusUiKit.drawSlotFrame(g, x + 31 + col * 18, y + 175, true, NexusUiKit.CYAN);
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        renderTooltip(g, mouseX, mouseY);
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        g.drawString(font, title, 12, 7, NexusUiKit.CYAN, false);
        Component fluidName = Component.translatable(switch (menu.getFluidKind()) {
            case 2 -> "gui.basenexus.cooling.fluid_coolant";
            case 1 -> "gui.basenexus.cooling.fluid_water";
            default -> "gui.basenexus.cooling.fluid_empty";
        });
        g.drawString(font, Component.translatable("gui.basenexus.cooling.tank",
                menu.getFluidAmount(), menu.getFluidCapacity()), 76, 36, NexusUiKit.TEXT_PRIMARY, false);
        g.drawString(font, fluidName, 76, 47,
                menu.getFluidKind() == 2 ? NexusUiKit.OK : (menu.getFluidKind() == 1 ? NexusUiKit.CYAN : NexusUiKit.TEXT_DIM), false);
        g.drawString(font, Component.translatable("gui.basenexus.cooling.heat",
                menu.getCoreOverheatPct()), 76, 58,
                NexusUiKit.colorForRatio(menu.getCoreOverheatPct() / 100.0F, true), false);
        Component status = menu.isCoolingActive()
                ? Component.translatable("gui.basenexus.cooling.active")
                : (menu.getCoreCooldownSec() > 0
                ? Component.translatable("gui.basenexus.cooling.cooldown", menu.getCoreCooldownSec())
                : Component.translatable("gui.basenexus.cooling.standby"));
        g.drawString(font, status, 76, 68,
                menu.isCoolingActive() ? NexusUiKit.OK : (menu.getCoreCooldownSec() > 0 ? NexusUiKit.AMBER : NexusUiKit.TEXT_SECONDARY), false);
        g.drawString(font, playerInventoryTitle, inventoryLabelX, inventoryLabelY, NexusUiKit.TEXT_SECONDARY, false);
    }
}
