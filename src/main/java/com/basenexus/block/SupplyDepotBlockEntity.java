package com.basenexus.block;

import com.basenexus.BaseNexusMod;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.energy.EnergyStorage;
import net.neoforged.neoforge.energy.IEnergyStorage;
import net.neoforged.neoforge.items.IItemHandler;

import java.util.*;

/**
 * Агрегатор IItemHandler для всех ближайших хранилищ базы (Vanilla, Create Item Vault, Sophisticated Storage).
 * Использует кэш позиций (обновляется раз в 100 тиков), чтобы не нагружать TPS.
 */
public class SupplyDepotBlockEntity extends BlockEntity {
    private static final Map<Level, Set<BlockPos>> ACTIVE_DEPOTS = Collections.synchronizedMap(new WeakHashMap<>());
    private static final int SCAN_RADIUS = 12;

    private final List<BlockPos> cachedStorages = new ArrayList<>();
    private long lastScanTick = -200L;

    private final EnergyStorage storage = new EnergyStorage(20_000, 2_000, 2_000) {
        @Override
        public int receiveEnergy(int maxReceive, boolean simulate) {
            int res = super.receiveEnergy(maxReceive, simulate);
            if (!simulate && res > 0) setChanged();
            return res;
        }

        @Override
        public int extractEnergy(int maxExtract, boolean simulate) {
            int res = super.extractEnergy(maxExtract, simulate);
            if (!simulate && res > 0) setChanged();
            return res;
        }
    };

    public SupplyDepotBlockEntity(BlockPos pos, BlockState state) {
        super(BaseNexusMod.SUPPLY_DEPOT_BE.get(), pos, state);
    }

    public IEnergyStorage getEnergyStorage() {
        return storage;
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null) {
            ACTIVE_DEPOTS.computeIfAbsent(level, k -> Collections.synchronizedSet(new HashSet<>())).add(worldPosition.immutable());
        }
    }

    @Override
    public void setRemoved() {
        if (level != null) {
            Set<BlockPos> set = ACTIVE_DEPOTS.get(level);
            if (set != null) set.remove(worldPosition);
        }
        super.setRemoved();
    }

    public static List<SupplyDepotBlockEntity> findDepotsNear(ServerLevel sl, BlockPos center, double radius) {
        Set<BlockPos> set = ACTIVE_DEPOTS.get(sl);
        if (set == null || set.isEmpty()) return List.of();
        double rSq = radius * radius;
        List<SupplyDepotBlockEntity> out = new ArrayList<>();
        synchronized (set) {
            for (BlockPos p : set) {
                if (p.distSqr(center) <= rSq && sl.isLoaded(p) && sl.getBlockEntity(p) instanceof SupplyDepotBlockEntity d && !d.isRemoved()) {
                    out.add(d);
                }
            }
        }
        return out;
    }

    private void ensureCache(ServerLevel sl) {
        long now = sl.getGameTime();
        if (now - lastScanTick < 100L && !cachedStorages.isEmpty()) return;
        refreshStorages(sl);
    }

    public int refreshAndCountStorages(ServerLevel sl) {
        refreshStorages(sl);
        return cachedStorages.size();
    }

    private void refreshStorages(ServerLevel sl) {
        lastScanTick = sl.getGameTime();
        cachedStorages.clear();
        BlockPos min = worldPosition.offset(-SCAN_RADIUS, -4, -SCAN_RADIUS);
        BlockPos max = worldPosition.offset(SCAN_RADIUS, 4, SCAN_RADIUS);
        for (BlockPos bp : BlockPos.betweenClosed(min, max)) {
            if (bp.equals(worldPosition) || !sl.isLoaded(bp)) continue;
            BlockEntity be = sl.getBlockEntity(bp);
            if (be == null || be instanceof BaseCoreBlockEntity || be instanceof DroneHangarBlockEntity) continue;
            IItemHandler handler = sl.getCapability(Capabilities.ItemHandler.BLOCK, bp, null);
            if (handler != null && handler.getSlots() > 0) {
                cachedStorages.add(bp.immutable());
                if (cachedStorages.size() >= 24) break;
            }
        }
    }

    public List<IItemHandler> collectHandlers(ServerLevel sl) {
        ensureCache(sl);
        List<IItemHandler> list = new ArrayList<>();
        for (BlockPos bp : cachedStorages) {
            if (!sl.isLoaded(bp)) continue;
            IItemHandler h = sl.getCapability(Capabilities.ItemHandler.BLOCK, bp, null);
            if (h != null && h.getSlots() > 0) {
                list.add(h);
            }
        }
        return list;
    }

    public int countTotalItems(ServerLevel sl) {
        int sum = 0;
        for (IItemHandler h : collectHandlers(sl)) {
            for (int i = 0; i < h.getSlots(); i++) {
                sum += h.getStackInSlot(i).getCount();
            }
        }
        return sum;
    }

    public static int countItemAcrossDepots(ServerLevel sl, BlockPos corePos, double radius, Item target) {
        int total = 0;
        for (SupplyDepotBlockEntity depot : findDepotsNear(sl, corePos, radius)) {
            for (IItemHandler h : depot.collectHandlers(sl)) {
                for (int i = 0; i < h.getSlots(); i++) {
                    ItemStack st = h.getStackInSlot(i);
                    if (!st.isEmpty() && st.is(target)) {
                        total += st.getCount();
                    }
                }
            }
        }
        return total;
    }

    public static boolean consumeItemAcrossDepots(ServerLevel sl, BlockPos corePos, double radius, Item target) {
        for (SupplyDepotBlockEntity depot : findDepotsNear(sl, corePos, radius)) {
            for (IItemHandler h : depot.collectHandlers(sl)) {
                for (int i = 0; i < h.getSlots(); i++) {
                    ItemStack st = h.getStackInSlot(i);
                    if (!st.isEmpty() && st.is(target)) {
                        ItemStack ext = h.extractItem(i, 1, false);
                        if (!ext.isEmpty()) return true;
                    }
                }
            }
        }
        return false;
    }

    public static void returnItemToDepots(ServerLevel sl, BlockPos corePos, double radius, ItemStack stack) {
        if (stack.isEmpty()) return;
        ItemStack rem = stack.copy();
        for (SupplyDepotBlockEntity depot : findDepotsNear(sl, corePos, radius)) {
            for (IItemHandler h : depot.collectHandlers(sl)) {
                for (int i = 0; i < h.getSlots() && !rem.isEmpty(); i++) {
                    rem = h.insertItem(i, rem, false);
                }
                if (rem.isEmpty()) return;
            }
        }
    }

    public static List<IItemHandler> collectAllHandlersNear(ServerLevel sl, BlockPos corePos, double radius) {
        List<IItemHandler> all = new ArrayList<>();
        for (SupplyDepotBlockEntity depot : findDepotsNear(sl, corePos, radius)) {
            all.addAll(depot.collectHandlers(sl));
        }
        return all;
    }

    @Override
    protected void saveAdditional(net.minecraft.nbt.CompoundTag tag, net.minecraft.core.HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("Energy", storage.getEnergyStored());
    }

    @Override
    protected void loadAdditional(net.minecraft.nbt.CompoundTag tag, net.minecraft.core.HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("Energy")) {
            storage.deserializeNBT(registries, net.minecraft.nbt.IntTag.valueOf(Math.max(0, Math.min(storage.getMaxEnergyStored(), tag.getInt("Energy")))));
        }
    }
}
