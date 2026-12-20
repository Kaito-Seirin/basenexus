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
import net.neoforged.neoforge.energy.EnergyStorage;

import javax.annotation.Nullable;
import java.util.*;

public class NexusCapacitorBlockEntity extends BlockEntity {
    public static final int CAPACITY_PER_BLOCK = 500_000;
    public static final int MAX_CLUSTER_SIZE = 64;

    private static final class CapacitorEnergyStorage extends EnergyStorage {
        private final Runnable onChanged;

        CapacitorEnergyStorage(Runnable onChanged) {
            super(CAPACITY_PER_BLOCK, 15_000, 15_000);
            this.onChanged = onChanged;
        }

        @Override
        public int receiveEnergy(int toReceive, boolean simulate) {
            int res = super.receiveEnergy(toReceive, simulate);
            if (!simulate && res > 0) onChanged.run();
            return res;
        }

        @Override
        public int extractEnergy(int toExtract, boolean simulate) {
            int res = super.extractEnergy(toExtract, simulate);
            if (!simulate && res > 0) onChanged.run();
            return res;
        }

        void setStoredEnergy(int amount) {
            this.energy = Math.max(0, Math.min(this.capacity, amount));
        }
    }

    private final CapacitorEnergyStorage storage = new CapacitorEnergyStorage(this::setChanged);
    private int lastClusterSize = 1;

    public NexusCapacitorBlockEntity(BlockPos pos, BlockState state) {
        super(BaseNexusMod.NEXUS_CAPACITOR_BE.get(), pos, state);
    }

    @Override
    public void onLoad() {
        super.onLoad();
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
    }

    public EnergyStorage getEnergyStorage() {
        return storage;
    }

    public List<NexusCapacitorBlockEntity> getCluster() {
        if (level == null) return List.of(this);
        List<NexusCapacitorBlockEntity> result = new ArrayList<>();
        Set<BlockPos> visited = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        queue.add(worldPosition);
        visited.add(worldPosition);

        while (!queue.isEmpty() && result.size() < MAX_CLUSTER_SIZE) {
            BlockPos cur = queue.poll();
            if (!level.isLoaded(cur)) continue;
            if (level.getBlockEntity(cur) instanceof NexusCapacitorBlockEntity cap && !cap.isRemoved()) {
                result.add(cap);
                for (Direction d : Direction.values()) {
                    BlockPos next = cur.relative(d);
                    if (visited.add(next) && level.isLoaded(next) && level.getBlockEntity(next) instanceof NexusCapacitorBlockEntity) {
                        queue.add(next);
                    }
                }
            }
        }
        return result;
    }

    public long getClusterEnergy() {
        long sum = 0;
        for (NexusCapacitorBlockEntity cap : getCluster()) {
            sum += cap.storage.getEnergyStored();
        }
        return sum;
    }

    public long getClusterMaxEnergy() {
        return (long) getCluster().size() * CAPACITY_PER_BLOCK;
    }

    public int receiveClusterEnergy(int amount) {
        if (amount <= 0) return 0;
        int remaining = amount;
        for (NexusCapacitorBlockEntity cap : getCluster()) {
            if (remaining <= 0) break;
            int acc = cap.storage.receiveEnergy(remaining, false);
            remaining -= acc;
        }
        return amount - remaining;
    }

    @Nullable
    public static NexusCapacitorBlockEntity findNearestCapacitor(Level level, BlockPos origin, double maxDist) {
        int r = (int) Math.ceil(maxDist);
        NexusCapacitorBlockEntity best = null;
        double bestSq = maxDist * maxDist;
        for (int dx = -r; dx <= r; dx += 1) {
            for (int dy = -6; dy <= 6; dy++) {
                for (int dz = -r; dz <= r; dz += 1) {
                    BlockPos check = origin.offset(dx, dy, dz);
                    if (!level.isLoaded(check)) continue;
                    if (level.getBlockEntity(check) instanceof NexusCapacitorBlockEntity cap && !cap.isRemoved()) {
                        double d = check.distSqr(origin);
                        if (d < bestSq) {
                            bestSq = d;
                            best = cap;
                        }
                    }
                }
            }
        }
        for (Direction d : Direction.values()) {
            BlockPos adj = origin.relative(d);
            if (level.isLoaded(adj) && level.getBlockEntity(adj) instanceof NexusCapacitorBlockEntity cap && !cap.isRemoved()) {
                return cap;
            }
        }
        return best;
    }

    public static void tickServer(Level level, BlockPos pos, BlockState state, NexusCapacitorBlockEntity be) {
        if (!(level instanceof ServerLevel sl)) return;

        // Balance energy across connected multiblock cluster every 10 ticks (only leader runs)
        if (sl.getGameTime() % 10L == 0L) {
            List<NexusCapacitorBlockEntity> cluster = be.getCluster();
            be.lastClusterSize = Math.max(1, cluster.size());
            NexusCapacitorBlockEntity leader = cluster.stream()
                    .min(Comparator.comparing(BlockEntity::getBlockPos))
                    .orElse(null);
            if (cluster.size() > 1 && leader == be) {
                long total = 0;
                for (NexusCapacitorBlockEntity c : cluster) total += c.storage.getEnergyStored();
                int avg = (int) (total / cluster.size());
                int rem = (int) (total % cluster.size());
                for (int i = 0; i < cluster.size(); i++) {
                    NexusCapacitorBlockEntity c = cluster.get(i);
                    int target = avg + (i < rem ? 1 : 0);
                    int cur = c.storage.getEnergyStored();
                    if (cur < target) c.storage.receiveEnergy(target - cur, false);
                    else if (cur > target) c.storage.extractEnergy(cur - target, false);
                }
            }
        }

        if (be.storage.getEnergyStored() <= 0) return;
        BaseCoreBlockEntity core = PowerPylonBlockEntity.findReachableCore(sl, pos);
        if (core != null) {
            double synergyMult = 1.0D + 0.10D * Math.max(0, be.lastClusterSize - 1);
            int maxPush = (int) Math.round(2500 * synergyMult);
            int push = Math.min(maxPush, be.storage.getEnergyStored());
            int accepted = core.receiveEnergy(push);
            if (accepted > 0) {
                be.storage.extractEnergy(accepted, false);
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
        if (tag.contains("Energy")) {
            int e = Math.max(0, Math.min(CAPACITY_PER_BLOCK, tag.getInt("Energy")));
            storage.setStoredEnergy(e);
        }
    }
}
