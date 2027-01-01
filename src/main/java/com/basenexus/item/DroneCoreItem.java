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
            case BUILDER -> "tooltip.basenexus.drone_core.builder";
            case LOGISTICS -> "tooltip.basenexus.drone_core.logistics";
            case SCOUT -> "tooltip.basenexus.drone_core.scout";
            case EVACUATOR -> "tooltip.basenexus.drone_core.evacuator";
        };
        tooltip.add(Component.translatable(desc));
        tooltip.add(Component.translatable("tooltip.basenexus.drone_core.hint"));
    }
}
