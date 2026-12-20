package com.basenexus.block;

import com.basenexus.BaseNexusMod;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

import javax.annotation.Nullable;

public class NexusCapacitorBlock extends BaseEntityBlock {
    public static final MapCodec<NexusCapacitorBlock> CODEC = simpleCodec(NexusCapacitorBlock::new);
    public static final BooleanProperty NORTH = BlockStateProperties.NORTH;
    public static final BooleanProperty SOUTH = BlockStateProperties.SOUTH;
    public static final BooleanProperty EAST = BlockStateProperties.EAST;
    public static final BooleanProperty WEST = BlockStateProperties.WEST;
    public static final BooleanProperty UP = BlockStateProperties.UP;
    public static final BooleanProperty DOWN = BlockStateProperties.DOWN;

    public NexusCapacitorBlock(Properties props) {
        super(props);
        this.registerDefaultState(this.stateDefinition.any()
                .setValue(NORTH, false).setValue(SOUTH, false)
                .setValue(EAST, false).setValue(WEST, false)
                .setValue(UP, false).setValue(DOWN, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(NORTH, SOUTH, EAST, WEST, UP, DOWN);
    }

    @Nullable
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        Level lvl = ctx.getLevel();
        BlockPos p = ctx.getClickedPos();
        return defaultBlockState()
                .setValue(NORTH, lvl.getBlockState(p.north()).getBlock() instanceof NexusCapacitorBlock)
                .setValue(SOUTH, lvl.getBlockState(p.south()).getBlock() instanceof NexusCapacitorBlock)
                .setValue(EAST, lvl.getBlockState(p.east()).getBlock() instanceof NexusCapacitorBlock)
                .setValue(WEST, lvl.getBlockState(p.west()).getBlock() instanceof NexusCapacitorBlock)
                .setValue(UP, lvl.getBlockState(p.above()).getBlock() instanceof NexusCapacitorBlock)
                .setValue(DOWN, lvl.getBlockState(p.below()).getBlock() instanceof NexusCapacitorBlock);
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction dir, BlockState neighborState,
                                     LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        BooleanProperty prop = switch (dir) {
            case NORTH -> NORTH;
            case SOUTH -> SOUTH;
            case EAST -> EAST;
            case WEST -> WEST;
            case UP -> UP;
            case DOWN -> DOWN;
        };
        return state.setValue(prop, neighborState.getBlock() instanceof NexusCapacitorBlock);
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof NexusCapacitorBlockEntity be) {
            int count = be.getCluster().size();
            long stored = be.getClusterEnergy();
            long max = be.getClusterMaxEnergy();
            player.displayClientMessage(Component.literal("§a[Накопитель Нексуса x" + count + "] §fБуфер: §e" + stored + " / " + max + " FE"), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new NexusCapacitorBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide || type != BaseNexusMod.NEXUS_CAPACITOR_BE.get()) return null;
        return (lvl, p, st, be) -> NexusCapacitorBlockEntity.tickServer(lvl, p, st, (NexusCapacitorBlockEntity) be);
    }
}
