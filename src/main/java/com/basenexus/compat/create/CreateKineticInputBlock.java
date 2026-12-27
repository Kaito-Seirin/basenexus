package com.basenexus.compat.create;

import com.basenexus.block.IKineticNodeBlock;
import com.basenexus.item.KineticInputUpgraderItem;
import com.simibubi.create.content.kinetics.base.DirectionalKineticBlock;
import com.simibubi.create.foundation.block.IBE;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.EnumMap;
import java.util.Map;

public class CreateKineticInputBlock extends DirectionalKineticBlock implements IBE<CreateKineticInputBlockEntity>, IKineticNodeBlock {
    private static final Map<Direction, VoxelShape> SELECTION_SHAPES = new EnumMap<>(Direction.class);
    private static final Map<Direction, VoxelShape> COLLISION_SHAPES = new EnumMap<>(Direction.class);

    static {
        for (Direction dir : Direction.values()) {
            SELECTION_SHAPES.put(dir, buildShape(dir, true));
            COLLISION_SHAPES.put(dir, buildShape(dir, false));
        }
    }

    private static VoxelShape buildShape(Direction dir, boolean includeProtrudingShaft) {
        VoxelShape base = rotateBox(0, 0, 0, 16, 3, 16, dir);
        VoxelShape body = rotateBox(1, 3, 1, 15, 13, 15, dir);
        VoxelShape top = rotateBox(2, 13, 2, 14, 15, 14, dir);
        VoxelShape shaft = rotateBox(6, 6, includeProtrudingShaft ? -4 : 0, 10, 10, 16, dir);
        return Shapes.or(base, body, top, shaft);
    }

    public static VoxelShape rotateBox(double minX, double minY, double minZ,
                                       double maxX, double maxY, double maxZ, Direction dir) {
        return switch (dir) {
            case NORTH -> Block.box(minX, minY, minZ, maxX, maxY, maxZ);
            case SOUTH -> Block.box(16 - maxX, minY, 16 - maxZ, 16 - minX, maxY, 16 - minZ);
            case WEST -> Block.box(minZ, minY, 16 - maxX, maxZ, maxY, 16 - minX);
            case EAST -> Block.box(16 - maxZ, minY, minX, 16 - minZ, maxY, maxX);
            case UP -> Block.box(minX, 16 - maxZ, minY, maxX, 16 - minZ, maxY);
            case DOWN -> Block.box(minX, minZ, 16 - maxY, maxX, maxZ, 16 - minY);
        };
    }

    public CreateKineticInputBlock(Properties props) {
        super(props);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        Direction preferred = getPreferredFacing(ctx);
        if (preferred != null && preferred.getAxis().isHorizontal() && (ctx.getPlayer() == null || !ctx.getPlayer().isShiftKeyDown())) {
            return this.defaultBlockState().setValue(FACING, preferred);
        }
        return this.defaultBlockState().setValue(FACING, ctx.getHorizontalDirection().getOpposite());
    }

    @Override
    public Direction.Axis getRotationAxis(BlockState state) {
        return state.getValue(FACING).getAxis();
    }

    @Override
    public boolean hasShaftTowards(LevelReader world, BlockPos pos, BlockState state, Direction face) {
        return face.getAxis() == state.getValue(FACING).getAxis();
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.ENTITYBLOCK_ANIMATED;
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return SELECTION_SHAPES.getOrDefault(state.getValue(FACING), Shapes.block());
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return COLLISION_SHAPES.getOrDefault(state.getValue(FACING), Shapes.block());
    }

    @Override
    protected VoxelShape getInteractionShape(BlockState state, BlockGetter level, BlockPos pos) {
        return getShape(state, level, pos, CollisionContext.empty());
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos,
                                              Player player, InteractionHand hand, BlockHitResult hit) {
        if (stack.getItem() instanceof KineticInputUpgraderItem) {
            if (!level.isClientSide && level.getBlockEntity(pos) instanceof CreateKineticInputBlockEntity be) {
                be.handleUpgraderClick(player);
            }
            return ItemInteractionResult.sidedSuccess(level.isClientSide);
        }
        return super.useItemOn(stack, state, level, pos, player, hand, hit);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof CreateKineticInputBlockEntity be) {
            be.sendStatusMessage(player);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && !level.isClientSide) {
            if (level.getBlockEntity(pos) instanceof CreateKineticInputBlockEntity be && !be.isDisassembling()) {
                be.disassembleMultiblock();
            }
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    @Override
    public Class<CreateKineticInputBlockEntity> getBlockEntityClass() {
        return CreateKineticInputBlockEntity.class;
    }

    @Override
    public BlockEntityType<? extends CreateKineticInputBlockEntity> getBlockEntityType() {
        return CreateCompat.KINETIC_INPUT_BE.get();
    }
}
