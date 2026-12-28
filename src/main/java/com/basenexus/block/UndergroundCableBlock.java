package com.basenexus.block;

import com.basenexus.BaseNexusMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;

import javax.annotation.Nullable;

/**
 * Подземный бронированный энергокабель — прокладывается дронами под землёй (обходя механизмы Create).
 * Свойство {@code riser} автоматически становится true на стыке с наземным кабелем или опорой ЛЭП.
 * Использует EnergyCableBlockEntity для физической передачи FE без "блютуза".
 */
public class UndergroundCableBlock extends Block implements EntityBlock {
    public static final BooleanProperty RISER = BooleanProperty.create("riser");

    public UndergroundCableBlock() {
        super(Properties.of().strength(3.5F, 80.0F).sound(SoundType.METAL));
        this.registerDefaultState(this.stateDefinition.any().setValue(RISER, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(RISER);
    }

    public static boolean shouldBeRiser(LevelReader level, BlockPos pos) {
        for (Direction dir : Direction.values()) {
            BlockState ns = level.getBlockState(pos.relative(dir));
            Block b = ns.getBlock();
            if (b instanceof EnergyCableBlock || b instanceof PowerRelayPoleBlock || b instanceof PowerPylonBlock) {
                return true;
            }
        }
        return false;
    }

    @Nullable
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return defaultBlockState().setValue(RISER, shouldBeRiser(ctx.getLevel(), ctx.getClickedPos()));
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        if (level.isClientSide || oldState.is(state.getBlock())) return;
        boolean riser = shouldBeRiser(level, pos);
        if (state.getValue(RISER) != riser) {
            level.setBlock(pos, state.setValue(RISER, riser), Block.UPDATE_CLIENTS | Block.UPDATE_NEIGHBORS);
        }
        level.updateNeighborsAt(pos, this);
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction dir, BlockState neighborState,
                                     LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        return state.setValue(RISER, shouldBeRiser(level, pos));
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new EnergyCableBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide) return null;
        return type == BaseNexusMod.ENERGY_CABLE_BE.get()
                ? (lvl, p, st, be) -> EnergyCableBlockEntity.tickServer(lvl, p, st, (EnergyCableBlockEntity) be)
                : null;
    }
}
