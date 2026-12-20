package com.basenexus.client;

import com.basenexus.menu.TacticalTableMenu;
import com.basenexus.network.NexusPackets;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.neoforged.neoforge.network.PacketDistributor;

public class TacticalTableScreen extends AbstractContainerScreen<TacticalTableMenu> {
    public TacticalTableScreen(TacticalTableMenu menu, Inventory inv, Component title) {
        super(menu, inv, title);
        this.imageWidth = 310;
        this.imageHeight = 225;
    }

    @Override
    protected void init() {
        super.init();
        int lx = leftPos + 14;
        // Row 1: Shield shape modes
        addRenderableWidget(Button.builder(Component.literal("Сфера"),
                b -> sendAction(1)).bounds(lx, topPos + 64, 68, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Куб"),
                b -> sendAction(2)).bounds(lx + 72, topPos + 64, 68, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Контур"),
                b -> sendAction(3)).bounds(lx + 144, topPos + 64, 68, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Стелс"),
                b -> sendAction(4)).bounds(lx + 216, topPos + 64, 66, 20).build());

        // Row 2: Gate fleet control
        addRenderableWidget(Button.builder(Component.literal("§aОткрыть шлюзы"),
                b -> sendAction(5)).bounds(lx, topPos + 106, 92, 20).build());
        addRenderableWidget(Button.builder(Component.literal("§eЗакрыть шлюзы"),
                b -> sendAction(6)).bounds(lx + 96, topPos + 106, 92, 20).build());
        addRenderableWidget(Button.builder(Component.literal("§cБлокировать"),
                b -> sendAction(7)).bounds(lx + 192, topPos + 106, 90, 20).build());

        // Row 3: Perimeter abilities
        addRenderableWidget(Button.builder(Component.literal("§6Овердрайв"),
                b -> sendAction(8)).bounds(lx, topPos + 148, 92, 20).build());
        addRenderableWidget(Button.builder(Component.literal("§bАварийный купол"),
                b -> sendAction(9)).bounds(lx + 96, topPos + 148, 92, 20).build());
        addRenderableWidget(Button.builder(Component.literal("§fЩит Вкл/Выкл"),
                b -> sendAction(10)).bounds(lx + 192, topPos + 148, 90, 20).build());

        // Row 4: Overwatch Drone Operator
        addRenderableWidget(Button.builder(Component.translatable("gui.basenexus.tactical.overwatch"),
                b -> sendAction(11)).bounds(lx, topPos + 194, 282, 20).build());
    }

    private void sendAction(int id) {
        PacketDistributor.sendToServer(new NexusPackets.TacticalActionPayload(menu.getTablePos(), id));
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        int x = leftPos;
        int y = topPos;
        g.fill(x, y, x + imageWidth, y + imageHeight, 0xEE0A131C);
        g.renderOutline(x, y, imageWidth, imageHeight, 0xFF00E5FF);
        g.fill(x + 10, y + 26, x + imageWidth - 10, y + 48, 0xFF071018);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        renderTooltip(g, mouseX, mouseY);
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        g.drawString(font, title, 14, 10, 0x00E5FF, false);
        if (menu.isCoreLinked()) {
            int pct = Math.round(100.0F * menu.getShieldHp() / menu.getMaxShieldHp());
            g.drawString(font, "§a● Ядро T" + menu.getTier() + "  §fЩит: §b" + pct + "%  §fРадиус: §a" + menu.getRadius() + "м  §e" + menu.getEnergy() + " FE", 14, 33, 0xFFFFFF, false);
        } else {
            g.drawString(font, "§c● Ядро не найдено в радиусе действия", 14, 33, 0xFF5555, false);
        }

        String shapeName = switch (menu.getShapeMode()) {
            case 1 -> "Куб";
            case 2 -> "Контур";
            default -> "Сфера";
        };
        g.drawString(font, "§7Режим купола: §b" + shapeName + (menu.isStealth() ? " §7(Стелс)" : ""), 14, 52, 0xAACCFF, false);
        g.drawString(font, "§7Управление шлюзами периметра (найдено: §e" + menu.getGateCount() + "§7):", 14, 94, 0xAACCFF, false);
        g.drawString(font, "§7Тактические протоколы защиты:", 14, 136, 0xAACCFF, false);
        g.drawString(font, "§7Щит: " + (menu.isShieldActive() ? "§aАКТИВЕН" : "§cВЫКЛ")
                + "   §7Авар. купол: " + (menu.isMiniDomeActive() ? "§6АКТИВЕН" : "§8ВЫКЛ"), 14, 182, 0xFFFFFF, false);
    }
}
