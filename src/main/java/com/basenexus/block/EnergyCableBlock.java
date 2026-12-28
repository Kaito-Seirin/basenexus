package com.basenexus.block;

import com.basenexus.BaseNexusMod;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.capabilities.Capabilities;

import javax.annotation.Nullable;

public class EnergyCableBlock extends BaseEntityBlock {
    public static final MapCodec<EnergyCableBlock> CODEC = simpleCodec(EnergyCableBlock::new);

    public static final BooleanProperty NORTH = BlockStateProperties.NORTH;
    public static final BooleanProperty SOUTH = BlockStateProperties.SOUTH;
    public static final BooleanProperty EAST = BlockStateProperties.EAST;
    public static final BooleanProperty WEST = BlockStateProperties.WEST;
    public static final BooleanProperty UP = BlockStateProperties.UP;
    public static final BooleanProperty DOWN = BlockStateProperties.DOWN;

    private static final VoxelShape CORE_SHAPE = Block.box(5, 5, 5, 11, 11, 11);
    private static final VoxelShape NORTH_SHAPE = Block.box(6, 6, 0, 10, 10, 5);
    private static final VoxelShape SOUTH_SHAPE = Block.box(6, 6, 11, 10, 10, 16);
    private static final VoxelShape WEST_SHAPE = Block.box(0, 6, 6, 5, 10, 10);
    private static final VoxelShape EAST_SHAPE = Block.box(11, 6, 6, 16, 10, 10);
    private static final VoxelShape DOWN_SHAPE = Block.box(6, 0, 6, 10, 5, 10);
    private static final VoxelShape UP_SHAPE = Block.box(6, 11, 6, 10, 16, 10);

    public EnergyCableBlock(Properties props) {
        super(props);
        this.registerDefaultState(this.stateDefinition.any()
                .setValue(NORTH, false)
                .setValue(SOUTH, false)
                .setValue(EAST, false)
                .setValue(WEST, false)
                .setValue(UP, false)
                .setValue(DOWN, false));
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
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(NORTH, SOUTH, EAST, WEST, UP, DOWN);
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        VoxelShape shape = CORE_SHAPE;
        if (state.getValue(NORTH)) shape = Shapes.or(shape, NORTH_SHAPE);
        if (state.getValue(SOUTH)) shape = Shapes.or(shape, SOUTH_SHAPE);
        if (state.getValue(WEST)) shape = Shapes.or(shape, WEST_SHAPE);
        if (state.getValue(EAST)) shape = Shapes.or(shape, EAST_SHAPE);
        if (state.getValue(DOWN)) shape = Shapes.or(shape, DOWN_SHAPE);
        if (state.getValue(UP)) shape = Shapes.or(shape, UP_SHAPE);
        return shape;
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return getShape(state, level, pos, context);
    }

    @Override
    protected VoxelShape getInteractionShape(BlockState state, BlockGetter level, BlockPos pos) {
        return getShape(state, level, pos, CollisionContext.empty());
    }

    @Nullable
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return computeConnectedState(ctx.getLevel(), ctx.getClickedPos(), defaultBlockState());
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);
        if (level.isClientSide || oldState.is(state.getBlock())) return;
        // Ensures programmatic setBlock(..., UPDATE_CLIENTS) during prologue/worldgen connects all 3D arms immediately!
        BlockState connected = computeConnectedState(level, pos, state);
        if (connected != state) {
            level.setBlock(pos, connected, Block.UPDATE_CLIENTS | Block.UPDATE_NEIGHBORS);
        }
        level.updateNeighborsAt(pos, this);
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction dir, BlockState neighborState,
                                     LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        return state.setValue(propFor(dir), canConnectTo(level, pos, dir));
    }

    public static BlockState computeConnectedState(LevelReader level, BlockPos pos, BlockState baseState) {
        return baseState
                .setValue(NORTH, canConnectTo(level, pos, Direction.NORTH))
                .setValue(SOUTH, canConnectTo(level, pos, Direction.SOUTH))
                .setValue(EAST, canConnectTo(level, pos, Direction.EAST))
                .setValue(WEST, canConnectTo(level, pos, Direction.WEST))
                .setValue(UP, canConnectTo(level, pos, Direction.UP))
                .setValue(DOWN, canConnectTo(level, pos, Direction.DOWN));
    }

    public static BooleanProperty propFor(Direction dir) {
        return switch (dir) {
            case NORTH -> NORTH;
            case SOUTH -> SOUTH;
            case EAST -> EAST;
            case WEST -> WEST;
            case UP -> UP;
            case DOWN -> DOWN;
        };
    }

    public static boolean canConnectTo(LevelReader level, BlockPos pos, Direction dir) {
        BlockPos neighborPos = pos.relative(dir);
        BlockState ns = level.getBlockState(neighborPos);
        Block b = ns.getBlock();
        if (b instanceof EnergyCableBlock
                || b instanceof UndergroundCableBlock
                || b instanceof BaseCoreBlock
                || b instanceof PowerPylonBlock
                || b instanceof PowerRelayPoleBlock
                || b instanceof IKineticNodeBlock
                || b instanceof NexusCapacitorBlock
                || b instanceof EnergyCollectorBlock
                || b instanceof RelicGeneratorBlock
                || b instanceof DroneHangarBlock
                || b instanceof SupplyDepotBlock
                || b instanceof EnergyFloorPlateBlock
                || b instanceof TelemetryMonitorBlock
                || b instanceof TurretPedestalBlock
                || b instanceof SensorRadarBlock
                || b instanceof HoloTacticalTableBlock
                || b instanceof ShieldGateBlock
                || b instanceof ControlTerminalBlock
                || b instanceof CoreCoolingUnitBlock
                || b instanceof OutpostNodeBlock
                || b instanceof OutpostTeleporterBlock
                || b instanceof PrototypeAssemblyBenchBlock
                || b instanceof DieselAtsControllerBlock
                || b instanceof DecontaminationChamberBlock
                || b instanceof CryoPodBlock
                || b instanceof AriaServerRackBlock
                || b instanceof VirexSpecimenTankBlock
                || b instanceof CryoManifoldConsoleBlock
                || b instanceof NexusDummyBlock) {
            return true;
        }
        if (level instanceof Level realLevel) {
            return realLevel.getCapability(Capabilities.EnergyStorage.BLOCK, neighborPos, dir.getOpposite()) != null;
        }
        return false;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!player.isShiftKeyDown()) {
            return InteractionResult.PASS;
        }
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof EnergyCableBlockEntity cable) {
            boolean next = !cable.isManuallyDeenergized();
            cable.setManuallyDeenergized(next);
            level.playSound(null, pos, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.7F, next ? 0.75F : 1.25F);
            player.displayClientMessage(Component.translatable(
                    next ? "message.basenexus.cable.deenergized" : "message.basenexus.cable.energized"), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new EnergyCableBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide || type != BaseNexusMod.ENERGY_CABLE_BE.get()) return null;
        return (lvl, p, st, be) -> EnergyCableBlockEntity.tickServer(lvl, p, st, (EnergyCableBlockEntity) be);
    }
}
