package com.basenexus.item;

import com.basenexus.block.BaseCoreRegistry;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Block;

public class ControlTerminalItem extends NexusGeoBlockItem {
    public ControlTerminalItem(Block block, Properties props) {
        super(block, props);
    }

    @Override
    public InteractionResult place(BlockPlaceContext ctx) {
        if (!ctx.getLevel().isClientSide) {
            if (BaseCoreRegistry.findNearestCore(ctx.getLevel(), ctx.getClickedPos(), 5.5D) == null) {
                if (ctx.getPlayer() != null) {
                    ctx.getPlayer().displayClientMessage(
                            Component.translatable("message.basenexus.terminal.range"),
                            true
                    );
                }
                return InteractionResult.FAIL;
            }
        }
        return super.place(ctx);
    }
}
