package com.basenexus.block;

import com.basenexus.BaseNexusMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.energy.EnergyStorage;
import net.neoforged.neoforge.energy.IEnergyStorage;

import java.util.*;

public class EnergyCableBlockEntity extends BlockEntity {
    public static final int CAPACITY = 10_000;
    public static final int TRANSFER_RATE = 10_000;
    private static final int MAX_BFS_NODES = 192;

    private final EnergyStorage storage = new EnergyStorage(CAPACITY, TRANSFER_RATE, TRANSFER_RATE) {
        @Override
        public int receiveEnergy(int toReceive, boolean simulate) {
            int res = super.receiveEnergy(toReceive, simulate);
            if (!simulate && res > 0) setChanged();
            return res;
        }

        @Override
        public int extractEnergy(int toExtract, boolean simulate) {
            int res = super.extractEnergy(toExtract, simulate);
            if (!simulate && res > 0) setChanged();
            return res;
        }
    };

    public EnergyCableBlockEntity(BlockPos pos, BlockState state) {
        super(BaseNexusMod.ENERGY_CABLE_BE.get(), pos, state);
    }

    public IEnergyStorage getEnergyStorage() {
        return storage;
    }

    public static void tickServer(Level level, BlockPos pos, BlockState state, EnergyCableBlockEntity be) {
        if (!(level instanceof ServerLevel sl)) return;

        // Pull from adjacent producers (e.g. KineticInput or external generators)
        for (Direction dir : Direction.values()) {
            BlockPos adj = pos.relative(dir);
            if (!sl.isLoaded(adj)) continue;
            IEnergyStorage ext = sl.getCapability(Capabilities.EnergyStorage.BLOCK, adj, dir.getOpposite());
            if (ext != null && ext.canExtract()) {
                int space = CAPACITY - be.storage.getEnergyStored();
                if (space > 0) {
                    int pulled = ext.extractEnergy(Math.min(space, TRANSFER_RATE), false);
                    if (pulled > 0) {
                        be.storage.receiveEnergy(pulled, false);
                    }
                }
            }
        }

        if (be.storage.getEnergyStored() <= 0) return;

        // Distribute along cable network via BFS
        Set<BlockPos> visited = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        visited.add(pos);
        queue.add(pos);

        List<BaseCoreBlockEntity> cores = new ArrayList<>();
        List<PowerPylonBlockEntity> pylons = new ArrayList<>();
        List<NexusCapacitorBlockEntity> capacitors = new ArrayList<>();
        List<IEnergyStorage> externalTargets = new ArrayList<>();

        while (!queue.isEmpty() && visited.size() < MAX_BFS_NODES) {
            BlockPos cur = queue.poll();
            for (Direction dir : Direction.values()) {
                BlockPos next = cur.relative(dir);
                if (!visited.add(next) || !sl.isLoaded(next)) continue;

                BlockEntity nbe = sl.getBlockEntity(next);
                if (nbe instanceof EnergyCableBlockEntity) {
                    queue.add(next);
                } else if (nbe instanceof PowerPylonBlockEntity pylon && !pylon.isRemoved()) {
                    pylons.add(pylon);
                    queue.add(next);
                } else if (nbe instanceof NexusCapacitorBlockEntity cap && !cap.isRemoved()) {
                    capacitors.add(cap);
                } else if (nbe instanceof BaseCoreBlockEntity core && !core.isRemoved()) {
                    cores.add(core);
                } else if (nbe instanceof NexusDummyBlockEntity dummy && dummy.getMasterPos() != null) {
                    BlockPos mp = dummy.getMasterPos();
                    if (sl.isLoaded(mp)) {
                        BlockEntity mbe = sl.getBlockEntity(mp);
                        if (mbe instanceof BaseCoreBlockEntity core && !core.isRemoved() && !cores.contains(core)) {
                            cores.add(core);
                        } else if (mbe instanceof PowerPylonBlockEntity pylon && !pylon.isRemoved() && !pylons.contains(pylon)) {
                            pylons.add(pylon);
                        }
                    }
                } else {
                    IEnergyStorage target = sl.getCapability(Capabilities.EnergyStorage.BLOCK, next, dir.getOpposite());
                    if (target != null && target.canReceive()) {
                        externalTargets.add(target);
                    }
                }
            }
        }

        // Auto-link cable to nearest Power Pylon within 12 blocks if no direct core/pylon touched
        if (cores.isEmpty() && pylons.isEmpty()) {
            PowerPylonBlockEntity nearPylon = PowerPylonBlockEntity.findNearestPylon(sl, pos, 12.0D);
            if (nearPylon != null) pylons.add(nearPylon);
        }

        int available = Math.min(be.storage.getEnergyStored(), TRANSFER_RATE);
        for (BaseCoreBlockEntity core : cores) {
            if (available <= 0) break;
            int accepted = core.receiveEnergy(available);
            if (accepted > 0) {
                be.storage.extractEnergy(accepted, false);
                available -= accepted;
            }
        }
        for (PowerPylonBlockEntity pylon : pylons) {
            if (available <= 0) break;
            int accepted = pylon.getEnergyStorage().receiveEnergy(available, false);
            if (accepted > 0) {
                be.storage.extractEnergy(accepted, false);
                available -= accepted;
            }
        }
        for (NexusCapacitorBlockEntity cap : capacitors) {
            if (available <= 0) break;
            int accepted = cap.receiveClusterEnergy(available);
            if (accepted > 0) {
                be.storage.extractEnergy(accepted, false);
                available -= accepted;
            }
        }
        for (IEnergyStorage target : externalTargets) {
            if (available <= 0) break;
            int accepted = target.receiveEnergy(available, false);
            if (accepted > 0) {
                be.storage.extractEnergy(accepted, false);
                available -= accepted;
            }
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
        int e = tag.getInt("Energy");
        if (e > 0) {
            storage.receiveEnergy(e, false);
        }
    }
}
