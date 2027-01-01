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
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

import javax.annotation.Nullable;

/**
 * Редкие реликтовые генераторы энергии, добываемые в лор-структурах.
 * Используют GeckoLib 3D модели и мультиблочную структуру.
 * В радиусе 6 блоков от Ядра автоматически подключаются бесплатным визуальным шлейфом.
 */
public class RelicGeneratorBlock extends BaseEntityBlock {
    public enum RelicType {
        SOLAR_ARRAY("relic_solar_array", "block.basenexus.relic_solar_array"),
        RTG_CORE("relic_rtg_core", "block.basenexus.relic_rtg_core"),
        QUANTUM_TAP("quantum_core_tap", "block.basenexus.quantum_core_tap");

        public final String id;
        public final String displayName;

        RelicType(String id, String displayName) {
            this.id = id;
            this.displayName = displayName;
        }
    }

    public static final MapCodec<RelicGeneratorBlock> CODEC = RecordCodecBuilder.mapCodec(inst -> inst.group(
            Codec.STRING.xmap(RelicType::valueOf, RelicType::name).fieldOf("relic_type").forGetter(RelicGeneratorBlock::getRelicType),
            propertiesCodec()
    ).apply(inst, RelicGeneratorBlock::new));

    private final RelicType relicType;

    public RelicGeneratorBlock(RelicType relicType, Properties props) {
        super(props);
        this.relicType = relicType;
    }

    public RelicType getRelicType() {
        return relicType;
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
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof RelicGeneratorBlockEntity be) {
            be.assembleMultiblock();
        }
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && !level.isClientSide) {
            if (level.getBlockEntity(pos) instanceof RelicGeneratorBlockEntity be) {
                be.disassembleMultiblock();
            }
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new RelicGeneratorBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide) return null;
        return type == BaseNexusMod.RELIC_GENERATOR_BE.get()
                ? (lvl, p, st, be) -> RelicGeneratorBlockEntity.tickServer(lvl, p, st, (RelicGeneratorBlockEntity) be)
                : null;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof RelicGeneratorBlockEntity be) {
            be.sendStatusMessage(player);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
