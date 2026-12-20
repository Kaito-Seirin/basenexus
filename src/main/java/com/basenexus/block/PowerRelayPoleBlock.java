package com.basenexus.block;

import com.basenexus.BaseNexusMod;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import javax.annotation.Nullable;

/**
 * Воздушная опора ЛЭП Нексуса (3 тира: LV деревянная, MV стальная, HV решётчатая вышка 3x3).
 * Передаёт FE по воздушным проводам между опорами и к постройкам/кабелям/ядру/башням.
 */
public class PowerRelayPoleBlock extends BaseEntityBlock {
    public static final MapCodec<PowerRelayPoleBlock> CODEC = RecordCodecBuilder.mapCodec(inst -> inst.group(
            Codec.STRING.xmap(PoleTier::valueOf, PoleTier::name).fieldOf("tier").forGetter(PowerRelayPoleBlock::getTier),
            propertiesCodec()
    ).apply(inst, PowerRelayPoleBlock::new));

    private static final VoxelShape LV_SHAPE = Block.box(4, 0, 4, 12, 16, 12);
    private static final VoxelShape MV_SHAPE = Block.box(3, 0, 3, 13, 16, 13);
    private static final VoxelShape HV_SHAPE = Block.box(1, 0, 1, 15, 16, 15);

    private final PoleTier tier;

    public PowerRelayPoleBlock() {
        this(PoleTier.MV);
    }

    public PowerRelayPoleBlock(PoleTier tier) {
        this(tier, defaultPropsFor(tier));
    }

    public PowerRelayPoleBlock(PoleTier tier, Properties props) {
        super(props);
        this.tier = tier;
    }

    private static Properties defaultPropsFor(PoleTier tier) {
        return switch (tier) {
            case LV -> Properties.of().strength(2.5F, 30.0F).sound(SoundType.WOOD).noOcclusion();
            case MV -> Properties.of().strength(4.0F, 120.0F).sound(SoundType.METAL).noOcclusion().lightLevel(s -> 6);
            case HV -> Properties.of().strength(6.0F, 240.0F).sound(SoundType.METAL).noOcclusion().lightLevel(s -> 8);
        };
    }

    public PoleTier getTier() {
        return tier;
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.ENTITYBLOCK_ANIMATED;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return switch (tier) {
            case LV -> LV_SHAPE;
            case MV -> MV_SHAPE;
            case HV -> HV_SHAPE;
        };
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return getShape(state, level, pos, ctx);
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof PowerRelayPoleBlockEntity pole) {
            pole.assembleMultiblock();
        }
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && !level.isClientSide) {
            if (level.getBlockEntity(pos) instanceof PowerRelayPoleBlockEntity pole) {
                pole.disassembleMultiblock();
            }
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new PowerRelayPoleBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide) return null;
        return type == BaseNexusMod.POWER_RELAY_POLE_BE.get()
                ? (lvl, p, st, be) -> PowerRelayPoleBlockEntity.tickServer(lvl, p, st, (PowerRelayPoleBlockEntity) be)
                : null;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof PowerRelayPoleBlockEntity pole) {
            pole.sendStatusMessage(player);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
