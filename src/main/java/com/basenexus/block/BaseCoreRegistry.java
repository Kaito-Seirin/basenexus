package com.basenexus.block;

import com.basenexus.compat.ModIntegrations;
import com.basenexus.item.BaseModuleItem;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.*;

public final class BaseCoreRegistry {
    public record CoreMeta(@Nullable UUID ownerUuid, Set<UUID> allies, int evacuatorCount) {
        public CoreMeta {
            allies = allies != null ? Set.copyOf(allies) : Set.of();
        }

        public boolean isOwnerOrAlly(Level level, UUID playerId) {
            if (ownerUuid == null) return true;
            if (ownerUuid.equals(playerId) || allies.contains(playerId)) return true;
            if (level instanceof ServerLevel sl) {
                return ModIntegrations.areTeammates(sl, ownerUuid, playerId);
            }
            return false;
        }
    }

    private static final Map<Level, Set<BlockPos>> CORES = Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Level, Map<BlockPos, CoreMeta>> CORE_META = Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Level, Set<BlockPos>> GATES = Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Level, Set<BlockPos>> PYLONS = Collections.synchronizedMap(new WeakHashMap<>());

    private BaseCoreRegistry() {}

    public static void register(Level level, BlockPos pos) {
        if (level == null || pos == null) return;
        CORES.computeIfAbsent(level, k -> Collections.synchronizedSet(new HashSet<>())).add(pos.immutable());
    }

    public static void unregister(Level level, BlockPos pos) {
        if (level == null || pos == null) return;
        Set<BlockPos> set = CORES.get(level);
        if (set != null) set.remove(pos);
        Map<BlockPos, CoreMeta> metaMap = CORE_META.get(level);
        if (metaMap != null) metaMap.remove(pos);
    }

    public static void updateCoreMeta(Level level, BlockPos pos, @Nullable UUID ownerUuid, Set<UUID> allies, int evacuatorCount) {
        if (level == null || pos == null) return;
        CORE_META.computeIfAbsent(level, k -> Collections.synchronizedMap(new HashMap<>()))
                .put(pos.immutable(), new CoreMeta(ownerUuid, allies, evacuatorCount));
    }

    @Nullable
    public static CoreMeta getCoreMeta(Level level, BlockPos pos) {
        if (level == null || pos == null) return null;
        Map<BlockPos, CoreMeta> metaMap = CORE_META.get(level);
        return metaMap != null ? metaMap.get(pos) : null;
    }

    public static List<BaseCoreBlockEntity> getCores(Level level) {
        Set<BlockPos> set = CORES.get(level);
        if (set == null || set.isEmpty()) return List.of();
        List<BaseCoreBlockEntity> list = new ArrayList<>();
        synchronized (set) {
            for (BlockPos p : set) {
                if (level.isLoaded(p) && level.getBlockEntity(p) instanceof BaseCoreBlockEntity core && !core.isRemoved()) {
                    list.add(core);
                    CoreMeta existing = getCoreMeta(level, p);
                    int cachedEvac = existing != null ? Math.max(existing.evacuatorCount(), core.countModule(BaseModuleItem.ModuleType.DRONE_BAY))
                            : core.countModule(BaseModuleItem.ModuleType.DRONE_BAY);
                    updateCoreMeta(level, p, core.getOwnerUuid(), core.getAllies(), cachedEvac);
                }
            }
        }
        return list;
    }

    @Nullable
    public static BaseCoreBlockEntity findNearestCore(Level level, BlockPos pos, double maxRadius) {
        BaseCoreBlockEntity best = null;
        double bestDistSq = maxRadius * maxRadius;
        for (BaseCoreBlockEntity c : getCores(level)) {
            double d = pos.distSqr(c.getBlockPos());
            if (d <= bestDistSq) {
                bestDistSq = d;
                best = c;
            }
        }
        return best;
    }

    public static void registerGate(Level level, BlockPos pos) {
        if (level == null || pos == null) return;
        GATES.computeIfAbsent(level, k -> Collections.synchronizedSet(new HashSet<>())).add(pos.immutable());
    }

    public static void unregisterGate(Level level, BlockPos pos) {
        if (level == null || pos == null) return;
        Set<BlockPos> set = GATES.get(level);
        if (set != null) set.remove(pos);
    }

    public static List<ShieldGateBlockEntity> getGates(Level level) {
        Set<BlockPos> set = GATES.get(level);
        if (set == null || set.isEmpty()) return List.of();
        List<ShieldGateBlockEntity> list = new ArrayList<>();
        synchronized (set) {
            for (BlockPos p : set) {
                if (level.isLoaded(p) && level.getBlockEntity(p) instanceof ShieldGateBlockEntity gate && !gate.isRemoved()) {
                    list.add(gate);
                }
            }
        }
        return list;
    }

    @Nullable
    public static ShieldGateBlockEntity findOpenGateAt(Level level, Vec3 pos, @Nullable BaseCoreBlockEntity core) {
        for (ShieldGateBlockEntity gate : getGates(level)) {
            if (!gate.isOpen()) continue;
            if (core != null && !core.getBlockPos().equals(gate.getCorePos())) continue;
            if (gate.isInsidePassage(pos)) {
                return gate;
            }
        }
        return null;
    }

    public static void registerPylon(Level level, BlockPos pos) {
        if (level == null || pos == null) return;
        PYLONS.computeIfAbsent(level, k -> Collections.synchronizedSet(new HashSet<>())).add(pos.immutable());
    }

    public static void unregisterPylon(Level level, BlockPos pos) {
        if (level == null || pos == null) return;
        Set<BlockPos> set = PYLONS.get(level);
        if (set != null) set.remove(pos);
    }

    public static List<PowerPylonBlockEntity> getPylons(Level level) {
        Set<BlockPos> set = PYLONS.get(level);
        if (set == null || set.isEmpty()) return List.of();
        List<PowerPylonBlockEntity> list = new ArrayList<>();
        synchronized (set) {
            for (BlockPos p : set) {
                if (level.isLoaded(p) && level.getBlockEntity(p) instanceof PowerPylonBlockEntity pylon && !pylon.isRemoved()) {
                    list.add(pylon);
                }
            }
        }
        return list;
    }
}
