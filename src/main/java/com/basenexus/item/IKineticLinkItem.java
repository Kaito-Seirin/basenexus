package com.basenexus.item;

import com.basenexus.block.BaseCoreBlockEntity;
import com.basenexus.block.NexusDummyBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;

import javax.annotation.Nullable;

public interface IKineticLinkItem {

    @Nullable
    static BlockPos readLinkedCore(ItemStack stack) {
        CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        if (!tag.contains("LinkedCoreX")) return null;
        return new BlockPos(tag.getInt("LinkedCoreX"), tag.getInt("LinkedCoreY"), tag.getInt("LinkedCoreZ"));
    }

    static void writeLinkedCore(ItemStack stack, BlockPos pos) {
        CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        tag.putInt("LinkedCoreX", pos.getX());
        tag.putInt("LinkedCoreY", pos.getY());
        tag.putInt("LinkedCoreZ", pos.getZ());
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
    }

    static boolean tryBindToCore(UseOnContext ctx) {
        Level level = ctx.getLevel();
        BlockPos clicked = ctx.getClickedPos();
        BlockEntity be = level.getBlockEntity(clicked);
        BlockPos corePos = null;
        if (be instanceof BaseCoreBlockEntity) {
            corePos = clicked;
        } else if (be instanceof NexusDummyBlockEntity dummy && dummy.getMasterPos() != null) {
            if (level.getBlockEntity(dummy.getMasterPos()) instanceof BaseCoreBlockEntity) {
                corePos = dummy.getMasterPos();
            }
        }
        if (corePos == null) return false;
        if (!level.isClientSide) {
            writeLinkedCore(ctx.getItemInHand(), corePos);
            if (ctx.getPlayer() != null) {
                ctx.getPlayer().displayClientMessage(Component.literal(
                        "§aУзел привязан к Ядру [" + corePos.getX() + ", " + corePos.getY() + ", " + corePos.getZ() + "]"), true);
            }
        }
        return true;
    }
}
