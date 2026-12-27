package com.basenexus.block;

import net.minecraft.core.BlockPos;
import net.neoforged.neoforge.energy.IEnergyStorage;

/**
 * Common-side interface for multiblock master BlockEntities that expose FE energy
 * through their master block and/or selected {@link NexusDummyBlock} ports.
 */
public interface IEnergyPortMaster {
    IEnergyStorage getEnergyStorage();

    default boolean isEnergyPortDummy(BlockPos dummyPos) {
        return true;
    }
}
