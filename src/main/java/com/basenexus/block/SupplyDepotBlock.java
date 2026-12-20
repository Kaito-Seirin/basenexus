package com.basenexus.block;

import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

import javax.annotation.Nullable;

/**
 * Склад снабжения Нексуса — логистический мост для дронов-строителей и дронов-логистов.
 * Читает любые соседние и ближние контейнеры через Capabilities.ItemHandler.BLOCK
 * (сундуки, бочки, Create Item Vault, Sophisticated Storage, SecurityCraft).
 */
public class SupplyDepotBlock extends Block implements EntityBlock {
    public SupplyDepotBlock(Properties props) {
        super(props);
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new SupplyDepotBlockEntity(pos, state);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level instanceof ServerLevel sl && level.getBlockEntity(pos) instanceof SupplyDepotBlockEntity depot) {
            int storages = depot.refreshAndCountStorages(sl);
            int totalItems = depot.countTotalItems(sl);
            player.displayClientMessage(Component.literal(
                    "§b[Склад снабжения] §fПодключено хранилищ: §e" + storages
                            + " §7(радиус 12м: сундуки, Create Vault, Sophisticated) | Предметов: §a" + totalItems
            ), true);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
}
