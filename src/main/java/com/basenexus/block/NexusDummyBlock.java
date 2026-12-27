package com.basenexus.block;

import com.basenexus.item.IKineticLinkItem;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import javax.annotation.Nullable;

public class NexusDummyBlock extends BaseEntityBlock {
    public static final MapCodec<NexusDummyBlock> CODEC = simpleCodec(NexusDummyBlock::new);

    public NexusDummyBlock(Properties props) {
        super(props);
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.INVISIBLE;
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        if (level.getBlockEntity(pos) instanceof NexusDummyBlockEntity dummy && dummy.getMasterPos() != null) {
            BlockEntity masterBe = level.getBlockEntity(dummy.getMasterPos());
            if (masterBe instanceof IMultiblockMaster master) {
                return master.getDummyShape(pos, state, level, ctx);
            }
            if (masterBe instanceof BaseCoreBlockEntity core) {
                return core.getDummyShape(pos);
            }
        }
        return Shapes.block();
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        if (level.getBlockEntity(pos) instanceof NexusDummyBlockEntity dummy && dummy.getMasterPos() != null) {
            BlockEntity masterBe = level.getBlockEntity(dummy.getMasterPos());
            if (masterBe instanceof IMultiblockMaster master) {
                return master.getDummyCollisionShape(pos, state, level, ctx);
            }
            if (masterBe instanceof BaseCoreBlockEntity core) {
                return core.getDummyShape(pos);
            }
        }
        return Shapes.block();
    }

    @Override
    protected VoxelShape getInteractionShape(BlockState state, BlockGetter level, BlockPos pos) {
        return getShape(state, level, pos, CollisionContext.empty());
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new NexusDummyBlockEntity(pos, state);
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (stack.getItem() instanceof IKineticLinkItem) {
            InteractionResult res = stack.useOn(new UseOnContext(player, hand, hit));
            return res.consumesAction() ? ItemInteractionResult.sidedSuccess(level.isClientSide) : ItemInteractionResult.CONSUME;
        }
        if (stack.getItem() instanceof com.basenexus.item.KineticInputUpgraderItem) {
            if (level.getBlockEntity(pos) instanceof NexusDummyBlockEntity dummy && dummy.getMasterPos() != null) {
                BlockPos mPos = dummy.getMasterPos();
                BlockState mState = level.getBlockState(mPos);
                return mState.useItemOn(stack, level, player, hand, hit.withPosition(mPos));
            }
        }
        if (level.getBlockEntity(pos) instanceof NexusDummyBlockEntity dummy && dummy.getMasterPos() != null) {
            BlockPos mPos = dummy.getMasterPos();
            BlockState mState = level.getBlockState(mPos);
            if (mState.getBlock() instanceof BaseCoreBlock coreBlock) {
                return coreBlock.useItemOn(stack, mState, level, mPos, player, hand, hit.withPosition(mPos));
            }
            if (mState.getBlock() instanceof InfectedCoreBlock infectedBlock) {
                return infectedBlock.useItemOn(stack, mState, level, mPos, player, hand, hit.withPosition(mPos));
            }
            if (mState.getBlock() instanceof OutpostNodeBlock outpostBlock) {
                return outpostBlock.useItemOn(stack, mState, level, mPos, player, hand, hit.withPosition(mPos));
            }
        }
        return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.getBlockEntity(pos) instanceof NexusDummyBlockEntity dummy && dummy.getMasterPos() != null) {
            BlockPos mPos = dummy.getMasterPos();
            BlockEntity masterBe = level.getBlockEntity(mPos);
            if (masterBe instanceof IMultiblockMaster master) {
                return master.onDummyUseWithoutItem(player, hit);
            }
            BlockState mState = level.getBlockState(mPos);
            if (mState.getBlock() instanceof BaseCoreBlock coreBlock) {
                return coreBlock.useWithoutItem(mState, level, mPos, player, hit.withPosition(mPos));
            }
            if (mState.getBlock() instanceof OutpostNodeBlock outpostBlock) {
                return outpostBlock.useWithoutItem(mState, level, mPos, player, hit.withPosition(mPos));
            }
        }
        return InteractionResult.PASS;
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && !level.isClientSide) {
            if (level.getBlockEntity(pos) instanceof NexusDummyBlockEntity dummy && dummy.getMasterPos() != null) {
                BlockEntity masterBe = level.getBlockEntity(dummy.getMasterPos());
                if (masterBe instanceof IMultiblockMaster master) {
                    master.onDummyBroken(pos);
                } else if (masterBe instanceof BaseCoreBlockEntity core) {
                    core.onDummyBroken(pos);
                }
            }
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }
}
