package com.basenexus.block;

import com.basenexus.BaseNexusMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.energy.EnergyStorage;
import net.neoforged.neoforge.energy.IEnergyStorage;

public class EnergyFloorPlateBlockEntity extends BlockEntity {
    public static final int CAPACITY = 20_000;
    public static final int MAX_RECEIVE = 2_000;

    private final class PlateEnergyStorage extends EnergyStorage {
        PlateEnergyStorage() {
            super(CAPACITY, MAX_RECEIVE, 0);
        }

        @Override
        public int receiveEnergy(int maxReceive, boolean simulate) {
            int res = super.receiveEnergy(maxReceive, simulate);
            if (!simulate && res > 0) setChanged();
            return res;
        }

        void consume(int amount) {
            if (amount <= 0) return;
            this.energy = Math.max(0, this.energy - amount);
            setChanged();
        }

        void setStoredEnergy(int amount) {
            this.energy = Math.max(0, Math.min(this.capacity, amount));
        }
    }

    private final PlateEnergyStorage storage = new PlateEnergyStorage();

    public EnergyFloorPlateBlockEntity(BlockPos pos, BlockState state) {
        super(BaseNexusMod.ENERGY_FLOOR_PLATE_BE.get(), pos, state);
    }

    public IEnergyStorage getEnergyStorage() {
        return storage;
    }

    public static void tickServer(Level level, BlockPos pos, BlockState state, EnergyFloorPlateBlockEntity be) {
        if (!(level instanceof ServerLevel sl) || sl.getGameTime() % 5L != 0L) return;
        if (be.storage.getEnergyStored() <= 0) return;

        BaseCoreBlockEntity core = BaseCoreRegistry.findNearestCore(sl, pos, 96.0D);

        AABB box = new AABB(pos).inflate(0.5D, 1.5D, 0.5D);
        boolean chargedAny = false;
        for (Player p : sl.getEntitiesOfClass(Player.class, box)) {
            if (core != null && !core.isOwnerOrAlly(p.getUUID())) continue;
            for (ItemStack st : p.getInventory().items) {
                if (st.isEmpty() || be.storage.getEnergyStored() <= 0) continue;
                IEnergyStorage es = st.getCapability(Capabilities.EnergyStorage.ITEM, null);
                if (es != null && es.canReceive()) {
                    int avail = Math.min(1000, be.storage.getEnergyStored());
                    int sent = es.receiveEnergy(avail, false);
                    if (sent > 0) {
                        be.storage.consume(sent);
                        chargedAny = true;
                    }
                }
            }
        }
        if (chargedAny) {
            sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, pos.getX() + 0.5, pos.getY() + 0.2, pos.getZ() + 0.5, 4, 0.3, 0.1, 0.3, 0.02);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("Energy", storage.getEnergyStored());
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("Energy")) {
            storage.setStoredEnergy(tag.getInt("Energy"));
        }
    }
}
