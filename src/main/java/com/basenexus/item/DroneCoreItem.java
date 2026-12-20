package com.basenexus.item;

import com.basenexus.entity.NexusDroneEntity;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

import java.util.List;

/**
 * Физический корпус/ядро дрона для установки в Ангар дронов (DroneHangarBlock).
 */
public class DroneCoreItem extends Item {
    private final NexusDroneEntity.Role role;

    public DroneCoreItem(NexusDroneEntity.Role role) {
        super(new Properties().stacksTo(1));
        this.role = role;
    }

    public NexusDroneEntity.Role getRole() {
        return role;
    }

    public int getRequiredHangarTier() {
        return switch (role) {
            case EVACUATOR -> 2;
            default -> 1; // BUILDER, LOGISTICS, SCOUT work immediately on Hangar T1!
        };
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext ctx, List<Component> tooltip, TooltipFlag flag) {
        String desc = switch (role) {
            case BUILDER -> "§bСтроитель: §7возит блоки со Склада снабжения и строит чертежи RTS";
            case LOGISTICS -> "§eЛогист (Ангар T2+): §7пополняет патроны tacz_turrets со Склада снабжения";
            case SCOUT -> "§aРазведчик: §7патрулирует периметр и подсвечивает угрозы Spore/Орд";
            case EVACUATOR -> "§dЭвакуатор (Ангар T3): §7спасает раненых союзников и отвечает на SOS с КПК";
        };
        tooltip.add(Component.literal(desc));
        tooltip.add(Component.literal("§7ПКМ по §bАнгару дронов§7 — установить на площадку."));
    }
}
