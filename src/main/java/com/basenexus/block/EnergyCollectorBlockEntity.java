package com.basenexus.block;

import com.basenexus.BaseNexusMod;
import com.basenexus.config.BaseNexusConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.energy.EnergyStorage;
import net.neoforged.neoforge.energy.IEnergyStorage;

import java.util.*;

public class EnergyCollectorBlockEntity extends BlockEntity {
    public static final int MAX_CLUSTER_SIZE = 32;
    public static final int CAPACITY = 10_000;
    public static final int MAX_EXTRACT = 2_000;

    private final class CollectorEnergyStorage extends EnergyStorage {
        CollectorEnergyStorage() {
            super(CAPACITY, 0, MAX_EXTRACT);
        }

        @Override
        public int extractEnergy(int maxExtract, boolean simulate) {
            int ext = super.extractEnergy(maxExtract, simulate);
            if (!simulate && ext > 0) setChanged();
            return ext;
        }

        void addGenerated(int amount) {
            if (amount <= 0) return;
            int prev = this.energy;
            this.energy = Math.min(this.capacity, this.energy + amount);
            if (this.energy != prev) setChanged();
        }

        void setStoredEnergy(int amount) {
            this.energy = Math.max(0, Math.min(this.capacity, amount));
        }
    }

    private final CollectorEnergyStorage storage = new CollectorEnergyStorage();
    private int lastFe = 0;
    private int lastClusterSize = 1;
    private int clusterRefreshCooldown = 0;
    private Component lastTarget = Component.translatable("message.basenexus.collector.idle");

    public EnergyCollectorBlockEntity(BlockPos pos, BlockState state) {
        super(BaseNexusMod.ENERGY_COLLECTOR_BE.get(), pos, state);
    }

    public IEnergyStorage getEnergyStorage() {
        return storage;
    }

    public int getLastFe() { return lastFe; }
    public int getClusterSize() { return lastClusterSize; }
    public Component getLastTarget() { return lastTarget; }

    public double getSynergyMultiplier(int size) {
        return 1.0D + 0.15D * Math.max(0, size - 1);
    }

    public List<EnergyCollectorBlockEntity> getCluster() {
        if (level == null) return List.of(this);
        List<EnergyCollectorBlockEntity> result = new ArrayList<>();
        Set<BlockPos> visited = new HashSet<>();
        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        queue.add(worldPosition);
        visited.add(worldPosition);

        while (!queue.isEmpty() && result.size() < MAX_CLUSTER_SIZE) {
            BlockPos cur = queue.poll();
            if (!level.isLoaded(cur)) continue;
            if (level.getBlockEntity(cur) instanceof EnergyCollectorBlockEntity col && !col.isRemoved()) {
                result.add(col);
                for (Direction d : Direction.values()) {
                    BlockPos next = cur.relative(d);
                    if (visited.add(next) && level.isLoaded(next) && level.getBlockEntity(next) instanceof EnergyCollectorBlockEntity) {
                        queue.add(next);
                    }
                }
            }
        }
        return result;
    }

    public static void tickServer(Level level, BlockPos pos, BlockState state, EnergyCollectorBlockEntity be) {
        if (!(level instanceof ServerLevel sl)) return;

        if (be.clusterRefreshCooldown <= 0) {
            be.clusterRefreshCooldown = 20 + Math.floorMod(pos.hashCode(), 5);
            be.lastClusterSize = Math.max(1, be.getCluster().size());
        } else {
            be.clusterRefreshCooldown--;
        }
        int clusterSize = be.lastClusterSize;
        double mult = be.getSynergyMultiplier(clusterSize);

        boolean sky = sl.canSeeSky(pos.above());
        int altBonus = Math.max(0, Math.min(80, (pos.getY() - 64) / 2));
        int baseFe = sky ? (sl.isDay() ? 130 + altBonus : 90 + altBonus / 2) : 25;
        if (sl.isRaining()) baseFe += 45;
        if (sl.isThundering()) baseFe += 85;
        int fe = (int) Math.max(1L, Math.round(baseFe * mult * BaseNexusConfig.ENERGY_MULT.get() * BaseNexusConfig.RELIC_GEN_MULTIPLIER.get()));
        be.lastFe = fe;
        be.storage.addGenerated(fe);

        int pushedTotal = 0;
        for (Direction dir : Direction.values()) {
            if (be.storage.getEnergyStored() <= 0) break;
            BlockPos adj = pos.relative(dir);
            if (!sl.isLoaded(adj)) continue;
            if (sl.getBlockEntity(adj) instanceof EnergyCollectorBlockEntity) continue;
            IEnergyStorage es = sl.getCapability(Capabilities.EnergyStorage.BLOCK, adj, dir.getOpposite());
            if (es != null && es.canReceive()) {
                int toSend = Math.min(MAX_EXTRACT, be.storage.getEnergyStored());
                int acc = es.receiveEnergy(toSend, false);
                if (acc > 0) {
                    be.storage.extractEnergy(acc, false);
                    pushedTotal += acc;
                }
            }
        }
        be.lastTarget = pushedTotal > 0 ? Component.translatable("message.basenexus.collector.cable", pushedTotal) : Component.translatable("message.basenexus.collector.connect");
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
