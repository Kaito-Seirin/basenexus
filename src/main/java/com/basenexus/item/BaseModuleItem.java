package com.basenexus.item;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

import java.util.List;

public class BaseModuleItem extends Item {
    public enum ModuleType {
        OVERDRIVE("tooltip.basenexus.module.overdrive.desc", "tooltip.basenexus.module.overdrive.penalty"),
        CRYO("tooltip.basenexus.module.cryo.desc", "tooltip.basenexus.module.cryo.penalty"),
        CLIMATE("tooltip.basenexus.module.climate.desc", "tooltip.basenexus.module.climate.penalty"),
        RANGE("tooltip.basenexus.module.range.desc", "tooltip.basenexus.module.range.penalty"),
        BACKUP_CHARGE("tooltip.basenexus.module.backup_charge.desc", "tooltip.basenexus.module.backup_charge.penalty"),
        EMERGENCY("tooltip.basenexus.module.emergency.desc", "tooltip.basenexus.module.emergency.penalty"),
        AUTO_DESTRUCT("tooltip.basenexus.module.auto_destruct.desc", "tooltip.basenexus.module.auto_destruct.penalty"),
        STEALTH("tooltip.basenexus.module.stealth.desc", "tooltip.basenexus.module.stealth.penalty"),
        THORNS("tooltip.basenexus.module.thorns.desc", "tooltip.basenexus.module.thorns.penalty"),
        NANOREPAIR("tooltip.basenexus.module.nanorepair.desc", "tooltip.basenexus.module.nanorepair.penalty"),
        DRONE_BAY("tooltip.basenexus.module.drone_bay.desc", "tooltip.basenexus.module.drone_bay.penalty"),
        SHIELD_CAP("tooltip.basenexus.module.shield_cap.desc", "tooltip.basenexus.module.shield_cap.penalty"),
        ENERGY_OPT("tooltip.basenexus.module.energy_opt.desc", "tooltip.basenexus.module.energy_opt.penalty"),
        WIRELESS_CHARGE("tooltip.basenexus.module.wireless_charge.desc", "tooltip.basenexus.module.wireless_charge.penalty");

        public final String desc;
        public final String penalty;

        ModuleType(String desc, String penalty) {
            this.desc = desc;
            this.penalty = penalty;
        }
    }

    private final ModuleType type;

    public BaseModuleItem(ModuleType type) {
        super(new Properties().stacksTo(1));
        this.type = type;
    }

    public ModuleType getModuleType() {
        return type;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.literal("+ ").append(Component.translatable(type.desc)).withStyle(ChatFormatting.GREEN));
        if (!type.penalty.isEmpty()) {
            tooltip.add(Component.literal("- ").append(Component.translatable(type.penalty)).withStyle(ChatFormatting.RED));
        }
    }
}
