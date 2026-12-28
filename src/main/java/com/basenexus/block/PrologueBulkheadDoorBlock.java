package com.basenexus.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import javax.annotation.Nullable;

/**
 * V18/V20 Dedicated Prologue Blast Bulkhead Door (decoupled from BaseCore shield radius!).
 * Properties: FACING, OPEN, LOCKED, PART (LEFT/CENTER/RIGHT/SINGLE so open 3x3 doors retract
 * cleanly into wall pockets with ZERO picket-fence bars across the doorway!).
 */
public class PrologueBulkheadDoorBlock extends HorizontalDirectionalBlock implements EntityBlock {
    public enum DoorPart implements StringRepresentable {
        SINGLE("single"),
        LEFT("left"),
        CENTER("center"),
        RIGHT("right");

        private final String name;
        DoorPart(String name) { this.name = name; }

        @Override
        public String getSerializedName() { return name; }
    }

    public static final MapCodec<PrologueBulkheadDoorBlock> CODEC = simpleCodec(PrologueBulkheadDoorBlock::new);
    public static final BooleanProperty OPEN = BlockStateProperties.OPEN;
    public static final BooleanProperty LOCKED = BlockStateProperties.LOCKED;
    public static final EnumProperty<DoorPart> PART = EnumProperty.create("part", DoorPart.class);

    // Thick 12px armored steel slab sitting flat across the doorway plane
    private static final VoxelShape CLOSED_NS = Block.box(0, 0, 2, 16, 16, 14);
    private static final VoxelShape CLOSED_EW = Block.box(2, 0, 0, 14, 16, 16);
    private static final VoxelShape OPEN_SINGLE_NS = Shapes.or(Block.box(0, 0, 2, 2, 16, 14), Block.box(14, 0, 2, 16, 16, 14));
    private static final VoxelShape OPEN_SINGLE_EW = Shapes.or(Block.box(2, 0, 0, 14, 16, 2), Block.box(2, 0, 14, 14, 16, 16));
    private static final VoxelShape OPEN_LEFT_N = Block.box(0, 0, 2, 3, 16, 14);
    private static final VoxelShape OPEN_RIGHT_N = Block.box(13, 0, 2, 16, 16, 14);
    private static final VoxelShape OPEN_LEFT_E = Block.box(2, 0, 0, 14, 16, 3);
    private static final VoxelShape OPEN_RIGHT_E = Block.box(2, 0, 13, 14, 16, 16);

    public PrologueBulkheadDoorBlock(Properties props) {
        super(props);
        this.registerDefaultState(this.stateDefinition.any()
                .setValue(FACING, Direction.NORTH)
                .setValue(OPEN, false)
                .setValue(LOCKED, true)
                .setValue(PART, DoorPart.SINGLE));
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, OPEN, LOCKED, PART);
    }

    @Nullable
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return this.defaultBlockState()
                .setValue(FACING, ctx.getHorizontalDirection().getOpposite())
                .setValue(OPEN, false)
                .setValue(LOCKED, false)
                .setValue(PART, DoorPart.SINGLE);
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        Direction dir = state.getValue(FACING);
        if (!state.getValue(OPEN)) {
            return (dir == Direction.EAST || dir == Direction.WEST) ? CLOSED_EW : CLOSED_NS;
        }
        return switch (state.getValue(PART)) {
            case CENTER -> Shapes.empty();
            case LEFT -> switch (dir) {
                case NORTH -> OPEN_LEFT_N;
                case SOUTH -> OPEN_RIGHT_N;
                case EAST -> OPEN_LEFT_E;
                case WEST -> OPEN_RIGHT_E;
                default -> OPEN_LEFT_N;
            };
            case RIGHT -> switch (dir) {
                case NORTH -> OPEN_RIGHT_N;
                case SOUTH -> OPEN_LEFT_N;
                case EAST -> OPEN_RIGHT_E;
                case WEST -> OPEN_LEFT_E;
                default -> OPEN_RIGHT_N;
            };
            case SINGLE -> (dir == Direction.EAST || dir == Direction.WEST) ? OPEN_SINGLE_EW : OPEN_SINGLE_NS;
        };
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        if (state.getValue(OPEN)) return Shapes.empty();
        Direction dir = state.getValue(FACING);
        return (dir == Direction.EAST || dir == Direction.WEST) ? CLOSED_EW : CLOSED_NS;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (level instanceof net.minecraft.server.level.ServerLevel sl
                && player instanceof net.minecraft.server.level.ServerPlayer sp
                && sl.getBlockEntity(pos) instanceof PrologueBulkheadDoorBlockEntity door) {
            // V23: post-ESCAPED unpowered jammed bulkhead manual pry-open!
            if (door.isUnpoweredJammed() && !door.isOpen()) {
                if (sp.isCreative()) {
                    door.finishPry(sl, sp);
                } else {
                    door.handlePryHeartbeat(sl, sp);
                }
                return InteractionResult.CONSUME;
            }
            if (door.isLocked() && com.basenexus.prologue.PrologueSavedData.isInsideActiveSector01(sl, pos)
                    && com.basenexus.prologue.PrologueSavedData.get(sl).isCasePickedUp()) {
                door.unlockWithFeedback();
            }
            if (door.isLocked() && !player.isCreative()) {
                player.displayClientMessage(Component.translatable("message.basenexus.bulkhead.locked"), true);
                return InteractionResult.CONSUME;
            }
            door.setOpen(!door.isOpen());
        }
        return InteractionResult.CONSUME;
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new PrologueBulkheadDoorBlockEntity(pos, state);
    }
}
