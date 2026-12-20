package com.basenexus.block;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Экран / монитор телеметрии Ядра: показывает актуальное HP Ядра, HP Щита, энергию FE
 * и статус самоликвидации без необходимости открывать терминал или КПК.
 */
public class TelemetryMonitorBlock extends Block {
    public TelemetryMonitorBlock() {
        super(Properties.of().strength(4.0F, 12.0F).sound(SoundType.METAL).lightLevel(s -> 7).noOcclusion());
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) {
            return InteractionResult.SUCCESS;
        }
        BaseCoreBlockEntity nearest = null;
        double bestDist = Double.MAX_VALUE;
        for (BaseCoreBlockEntity core : BaseCoreRegistry.getCores(level)) {
            double d = core.getBlockPos().distSqr(pos);
            if (d < bestDist && d <= 96.0D * 96.0D) {
                bestDist = d;
                nearest = core;
            }
        }
        if (nearest == null) {
            player.displayClientMessage(Component.literal("§c[Монитор]: Ядро базы не найдено в радиусе 96 блоков."), true);
            return InteractionResult.CONSUME;
        }
        String sd = nearest.getSelfDestruct().isActive()
                ? (" §4| ДЕТОНАЦИЯ: T-" + (nearest.getSelfDestruct().getTicksRemaining() / 20) + "с")
                : "";
        String status = nearest.isBroken() ? "§4BROKEN" : (nearest.isShieldActive() ? "§aЩИТ ВКЛ" : "§eЩИТ ВЫКЛ");
        player.displayClientMessage(Component.literal(
                "§b[Телеметрия T" + nearest.getTier() + "] " + status
                        + " §f| HP: §a" + Math.round(nearest.getCoreHp()) + "/" + Math.round(nearest.getMaxCoreHp())
                        + " §f| Щит: §b" + Math.round(nearest.getShieldHp()) + "/" + Math.round(nearest.getMaxShieldHp())
                        + " §f| FE: §e" + (nearest.getEnergyStored() / 1000) + "k/" + (nearest.getMaxEnergy() / 1000) + "k"
                        + sd
        ), true);
        return InteractionResult.CONSUME;
    }
}
