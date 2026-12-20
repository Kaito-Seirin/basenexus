package com.basenexus.block;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Временный голографический строительный каркас, автоматически возводимый вокруг строящейся постройки RTS.
 */
public class ConstructionScaffoldBlock extends Block {
    public ConstructionScaffoldBlock() {
        super(Properties.of()
                .strength(0.5F, 2.0F)
                .sound(SoundType.GLASS)
                .noOcclusion()
                .noLootTable()
                .lightLevel(s -> 8));
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return Shapes.empty(); // Players & drones pass cleanly through holo-scaffolding during assembly
    }
}
