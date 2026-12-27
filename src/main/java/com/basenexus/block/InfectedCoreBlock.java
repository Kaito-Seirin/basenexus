package com.basenexus.block;

import com.basenexus.BaseNexusMod;
import com.basenexus.item.AllyLinkerItem;
import com.basenexus.item.CoreReconstructorItem;
import com.basenexus.item.CoreUpgraderItem;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.phys.BlockHitResult;

import javax.annotation.Nullable;

public class InfectedCoreBlock extends HorizontalDirectionalBlock implements EntityBlock {
    public static final MapCodec<InfectedCoreBlock> CODEC = simpleCodec(InfectedCoreBlock::new);

    public InfectedCoreBlock(Properties props) {
        super(props);
        this.registerDefaultState(this.stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Nullable
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return this.defaultBlockState().setValue(FACING, ctx.getHorizontalDirection().getOpposite());
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.ENTITYBLOCK_ANIMATED;
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                              Player player, InteractionHand hand, BlockHitResult hit) {
        if (level.isClientSide) {
            return ItemInteractionResult.SUCCESS;
        }
        if (!(level.getBlockEntity(pos) instanceof InfectedCoreBlockEntity core)) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        if (stack.is(BaseNexusMod.LIQUIDATION_CODE.get())) {
            core.tryStartLiquidation(player, stack);
            return ItemInteractionResult.CONSUME;
        }
        if (stack.getItem() instanceof CoreReconstructorItem
                || stack.getItem() instanceof AllyLinkerItem
                || stack.getItem() instanceof CoreUpgraderItem) {
            player.displayClientMessage(
                    Component.literal("§4[Прото-Рой]: §cЗаражённое Ядро невозможно захватить, перепрошить или улучшить!"),
                    true
            );
            return ItemInteractionResult.CONSUME;
        }
        return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (level.getBlockEntity(pos) instanceof InfectedCoreBlockEntity core) {
            if (core.isLiquidating()) {
                int sec = Math.max(1, (core.getLiquidationTicks() + 19) / 20);
                player.displayClientMessage(
                        Component.literal("§4[ЛИКВИДАЦИЯ ПРОТО-РОЯ]: §e" + sec + " сек до детонации!"),
                        true
                );
            } else if (core.hasActiveBreach()) {
                int sec = Math.max(1, (core.getBreachTicks() + 19) / 20);
                player.displayClientMessage(
                        Component.literal("§c[Заражённое Ядро T" + core.getTier() + "]: §eБрешь в щите (" + sec + "с). Примените Код ликвидации!"),
                        true
                );
            } else {
                player.displayClientMessage(
                        Component.literal("§4[Заражённое Ядро T" + core.getTier() + "]: §cБагровый щит активен (R=" + (int) core.getShieldRadius() + "). Взломайте сектор!"),
                        true
                );
            }
        }
        return InteractionResult.CONSUME;
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && !level.isClientSide) {
            if (level.getBlockEntity(pos) instanceof InfectedCoreBlockEntity core) {
                core.disassembleMultiblock();
            }
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new InfectedCoreBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide ? null :
                (lvl, p, st, be) -> {
                    if (be instanceof InfectedCoreBlockEntity core) {
                        InfectedCoreBlockEntity.tickServer(lvl, p, st, core);
                    }
                };
    }
}
