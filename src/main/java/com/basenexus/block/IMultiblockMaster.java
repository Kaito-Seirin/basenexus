package com.basenexus.block;

import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

public interface IMultiblockMaster {
    InteractionResult onDummyUseWithoutItem(Player player, BlockHitResult hit);
    void onDummyBroken(BlockPos dummyPos);

    default VoxelShape getDummyShape(BlockPos dummyPos, BlockState state, BlockGetter level, CollisionContext ctx) {
        return Shapes.block();
    }

    default VoxelShape getDummyCollisionShape(BlockPos dummyPos, BlockState state, BlockGetter level, CollisionContext ctx) {
        return getDummyShape(dummyPos, state, level, ctx);
    }
}
