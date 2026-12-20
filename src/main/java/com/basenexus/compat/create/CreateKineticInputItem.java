package com.basenexus.compat.create;

import com.basenexus.block.BaseCoreBlockEntity;
import com.basenexus.item.IKineticLinkItem;
import com.basenexus.item.NexusGeoBlockItem;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;

public class CreateKineticInputItem extends NexusGeoBlockItem implements IKineticLinkItem {
    public CreateKineticInputItem(Block block, Properties props) {
        super(block, props);
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        if (IKineticLinkItem.tryBindToCore(ctx)) {
            return InteractionResult.sidedSuccess(ctx.getLevel().isClientSide);
        }
        BlockPos coreBefore = IKineticLinkItem.readLinkedCore(ctx.getItemInHand());
        InteractionResult res = super.useOn(ctx);
        Level level = ctx.getLevel();
        if (!level.isClientSide && res.consumesAction() && coreBefore != null) {
            BlockPos placedPos = ctx.getClickedPos().relative(ctx.getClickedFace());
            if (level.getBlockEntity(placedPos) instanceof CreateKineticInputBlockEntity ki
                    && level.getBlockEntity(coreBefore) instanceof BaseCoreBlockEntity core) {
                ki.linkToCore(core);
            }
        }
        return res;
    }
}
