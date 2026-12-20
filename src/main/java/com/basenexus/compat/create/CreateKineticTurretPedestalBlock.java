package com.basenexus.compat.create;

import com.simibubi.create.content.kinetics.base.RotatedPillarKineticBlock;
import com.simibubi.create.foundation.block.IBE;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Кинетический пьедестал турели (Create GeneratingKineticBlockEntity):
 * - Преобразует FE из сети Ядра / кабелей в стабильное вращение Create (16/32/64/128 RPM)
 *   для питания tacz_turrets (CreateCompat.cogSpeed), Create Big Cannons и Create: Defensive.
 * - Имеет открытые валы с обеих сторон оси (по умолчанию Y), поэтому также совместим
 *   с физическими валами Create и беспроводными модами (Stressbound / Ender Transmission / Magnetic Shafts).
 */
public class CreateKineticTurretPedestalBlock extends RotatedPillarKineticBlock
        implements IBE<CreateKineticTurretPedestalBlockEntity> {

    public CreateKineticTurretPedestalBlock(Properties props) {
        super(props);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        if (ctx.getPlayer() != null && ctx.getPlayer().isShiftKeyDown()) {
            return this.defaultBlockState().setValue(AXIS, ctx.getClickedFace().getAxis());
        }
        return this.defaultBlockState().setValue(AXIS, Direction.Axis.Y);
    }

    @Override
    public Direction.Axis getRotationAxis(BlockState state) {
        return state.getValue(AXIS);
    }

    @Override
    public boolean hasShaftTowards(LevelReader world, BlockPos pos, BlockState state, Direction face) {
        return face.getAxis() == state.getValue(AXIS);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof CreateKineticTurretPedestalBlockEntity be) {
            be.cycleTargetRpm(player);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public Class<CreateKineticTurretPedestalBlockEntity> getBlockEntityClass() {
        return CreateKineticTurretPedestalBlockEntity.class;
    }

    @Override
    public BlockEntityType<? extends CreateKineticTurretPedestalBlockEntity> getBlockEntityType() {
        return CreateCompat.KINETIC_PEDESTAL_BE.get();
    }
}
