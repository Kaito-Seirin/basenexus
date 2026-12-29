package com.basenexus.block;

import com.basenexus.BaseNexusMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Lightweight non-ticking BlockEntity storing the fallen soldier's roster name for dogtags.
 */
public class FallenSoldierBlockEntity extends BlockEntity {
    private static final String[] DEFAULT_ROSTER = {
            "D. Mercer", "T. Novak", "R. Torres", "J. Park", "A. Vance", "M. Orlov",
            "M. Volkov", "E. Brandt", "S. Kim", "C. Hayes", "G. Chen", "D. Brooks"
    };

    private String soldierName = "";

    public FallenSoldierBlockEntity(BlockPos pos, BlockState state) {
        super(BaseNexusMod.FALLEN_SOLDIER_BE.get(), pos, state);
        int idx = Math.floorMod(pos.getX() * 31 + pos.getZ() * 17, DEFAULT_ROSTER.length);
        this.soldierName = DEFAULT_ROSTER[idx];
    }

    public String getSoldierName() {
        return soldierName;
    }

    public void setSoldierName(String name) {
        this.soldierName = name == null ? "" : name.trim();
        setChanged();
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (!soldierName.isBlank()) {
            tag.putString("SoldierName", soldierName);
        }
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("SoldierName")) {
            soldierName = tag.getString("SoldierName");
        }
    }
}
