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

public class EnergyCollectorBlock extends BaseEntityBlock {
    public static final MapCodec<EnergyCollectorBlock> CODEC = simpleCodec(EnergyCollectorBlock::new);
    public static final BooleanProperty NORTH = BlockStateProperties.NORTH;
    public static final BooleanProperty SOUTH = BlockStateProperties.SOUTH;
    public static final BooleanProperty EAST = BlockStateProperties.EAST;
    public static final BooleanProperty WEST = BlockStateProperties.WEST;
    public static final BooleanProperty UP = BlockStateProperties.UP;
    public static final BooleanProperty DOWN = BlockStateProperties.DOWN;

    public EnergyCollectorBlock(Properties props) {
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
                .setValue(NORTH, lvl.getBlockState(p.north()).getBlock() instanceof EnergyCollectorBlock)
                .setValue(SOUTH, lvl.getBlockState(p.south()).getBlock() instanceof EnergyCollectorBlock)
                .setValue(EAST, lvl.getBlockState(p.east()).getBlock() instanceof EnergyCollectorBlock)
                .setValue(WEST, lvl.getBlockState(p.west()).getBlock() instanceof EnergyCollectorBlock)
                .setValue(UP, lvl.getBlockState(p.above()).getBlock() instanceof EnergyCollectorBlock)
                .setValue(DOWN, lvl.getBlockState(p.below()).getBlock() instanceof EnergyCollectorBlock);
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
        return state.setValue(prop, neighborState.getBlock() instanceof EnergyCollectorBlock);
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
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof EnergyCollectorBlockEntity be) {
            int count = be.getClusterSize();
            String multStr = String.format("%.2fx", be.getSynergyMultiplier(count));
            player.displayClientMessage(Component.literal(
                    "§b[Энергоколлектор x" + count + " (" + multStr + ")] §fВыработка: §a+" + be.getLastFe() + " FE/тик §7-> §e" + be.getLastTarget()), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new EnergyCollectorBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide || type != BaseNexusMod.ENERGY_COLLECTOR_BE.get()) return null;
        return (lvl, p, st, be) -> EnergyCollectorBlockEntity.tickServer(lvl, p, st, (EnergyCollectorBlockEntity) be);
    }
}
