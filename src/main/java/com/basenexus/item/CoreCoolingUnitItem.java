package com.basenexus.item;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.BaseCoreBlockEntity;
import com.basenexus.block.BaseCoreRegistry;
import com.basenexus.block.CoreCoolingUnitBlock;
import com.basenexus.block.CoreCoolingUnitBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

public class CoreCoolingUnitItem extends NexusGeoBlockItem {
    public CoreCoolingUnitItem(Block block, Properties props) {
        super(block, props);
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        Level level = ctx.getLevel();
        Player player = ctx.getPlayer();
        BlockPos placePos = ctx.getClickedPos().relative(ctx.getClickedFace());
        if (player == null) return InteractionResult.PASS;

        BaseCoreBlockEntity core = BaseCoreRegistry.findNearestCore(level, placePos, 16.0D);
        if (core == null) {
            if (!level.isClientSide) {
                player.displayClientMessage(Component.literal("§c[Узел охлаждения] Рядом нет Ядра базы!"), true);
            }
            return InteractionResult.FAIL;
        }
        if (!core.isOwnerOrAlly(player.getUUID()) && !player.isCreative()) {
            if (!level.isClientSide) {
                player.displayClientMessage(Component.literal("§c[Узел охлаждения] Вы не являетесь союзником этого Ядра!"), true);
            }
            return InteractionResult.FAIL;
        }
        if (!core.hasInstalledModule(BaseModuleItem.ModuleType.CRYO)) {
            if (!level.isClientSide) {
                player.displayClientMessage(Component.literal("§c[Узел охлаждения] Установите Крио-модуль (CRYO) в Ядро для разблокировки!"), true);
            }
            return InteractionResult.FAIL;
        }

        BlockPos cp = core.getBlockPos();
        int coreEdge = core.getTier() == 0 ? 0 : (core.getTier() >= 5 ? 2 : 1);
        int maxHoriz = coreEdge + 3;
        int dx = Math.abs(placePos.getX() - cp.getX());
        int dz = Math.abs(placePos.getZ() - cp.getZ());
        int dy = Math.abs(placePos.getY() - cp.getY());
        if (dx > maxHoriz || dz > maxHoriz || dy > 2) {
            if (!level.isClientSide) {
                player.displayClientMessage(Component.literal("§e[Узел охлаждения] Размещайте только в ближней зоне Ядра (≤ 3 блоков от края Ядра)!"), true);
            }
            return InteractionResult.FAIL;
        }

        Direction facing = ctx.getHorizontalDirection().getOpposite();
        Direction right = facing.getClockWise();
        Direction back = facing.getOpposite();
        for (int w = -1; w <= 1; w++) {
            for (int d = 0; d <= 1; d++) {
                BlockPos check = placePos.relative(right, w).relative(back, d);
                if (!level.getBlockState(check).canBeReplaced()) {
                    if (!level.isClientSide) {
                        player.displayClientMessage(Component.literal("§c[Узел охлаждения] Недостаточно места для 3x1x2 узла!"), true);
                    }
                    return InteractionResult.FAIL;
                }
            }
        }

        if (!level.isClientSide) {
            BlockState state = BaseNexusMod.CORE_COOLING_UNIT_BLOCK.get().defaultBlockState()
                    .setValue(CoreCoolingUnitBlock.FACING, facing);
            level.setBlock(placePos, state, Block.UPDATE_ALL);
            if (level.getBlockEntity(placePos) instanceof CoreCoolingUnitBlockEntity unit) {
                unit.setCorePos(cp);
                unit.assembleMultiblock();
            }
            level.playSound(null, placePos, SoundEvents.ANVIL_PLACE, SoundSource.BLOCKS, 0.7F, 1.3F);
            player.displayClientMessage(Component.literal("§b[Узел охлаждения] §aУстановлен бесплатно (залейте воду вёдрами или трубой Create)."), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
