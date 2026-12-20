package com.basenexus.block;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

import javax.annotation.Nullable;
import java.util.*;

/**
 * Tracks active Infected Cores (Proto-Hivemind) and Outpost Nodes per Level.
 */
public final class InfectedCoreRegistry {
    private static final Map<Level, Set<BlockPos>> INFECTED_CORES = Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Level, Set<BlockPos>> OUTPOST_NODES = Collections.synchronizedMap(new WeakHashMap<>());

    private InfectedCoreRegistry() {}

    public static void registerInfectedCore(Level level, BlockPos pos) {
        if (level == null || pos == null) return;
        INFECTED_CORES.computeIfAbsent(level, k -> Collections.synchronizedSet(new HashSet<>())).add(pos.immutable());
    }

    public static void unregisterInfectedCore(Level level, BlockPos pos) {
        if (level == null || pos == null) return;
        Set<BlockPos> set = INFECTED_CORES.get(level);
        if (set != null) set.remove(pos);
    }

    public static List<InfectedCoreBlockEntity> getInfectedCores(Level level) {
        Set<BlockPos> set = INFECTED_CORES.get(level);
        if (set == null || set.isEmpty()) return List.of();
        List<InfectedCoreBlockEntity> list = new ArrayList<>();
        synchronized (set) {
            for (BlockPos p : set) {
                if (level.isLoaded(p) && level.getBlockEntity(p) instanceof InfectedCoreBlockEntity core && !core.isRemoved()) {
                    list.add(core);
                }
            }
        }
        return list;
    }

    @Nullable
    public static InfectedCoreBlockEntity findNearestInfectedCore(Level level, BlockPos pos, double maxRadius) {
        InfectedCoreBlockEntity best = null;
        double bestDistSq = maxRadius * maxRadius;
        for (InfectedCoreBlockEntity c : getInfectedCores(level)) {
            double d = pos.distSqr(c.getBlockPos());
            if (d <= bestDistSq) {
                bestDistSq = d;
                best = c;
            }
        }
        return best;
    }

    public static void registerOutpostNode(Level level, BlockPos pos) {
        if (level == null || pos == null) return;
        OUTPOST_NODES.computeIfAbsent(level, k -> Collections.synchronizedSet(new HashSet<>())).add(pos.immutable());
    }

    public static void unregisterOutpostNode(Level level, BlockPos pos) {
        if (level == null || pos == null) return;
        Set<BlockPos> set = OUTPOST_NODES.get(level);
        if (set != null) set.remove(pos);
    }

    public static List<OutpostNodeBlockEntity> getOutpostNodes(Level level) {
        Set<BlockPos> set = OUTPOST_NODES.get(level);
        if (set == null || set.isEmpty()) return List.of();
        List<OutpostNodeBlockEntity> list = new ArrayList<>();
        synchronized (set) {
            for (BlockPos p : set) {
                if (level.isLoaded(p) && level.getBlockEntity(p) instanceof OutpostNodeBlockEntity node && !node.isRemoved()) {
                    list.add(node);
                }
            }
        }
        return list;
    }

    @Nullable
    public static OutpostNodeBlockEntity findNearestActiveOutpost(Level level, BlockPos pos, double maxRadius) {
        OutpostNodeBlockEntity best = null;
        double bestDistSq = maxRadius * maxRadius;
        for (OutpostNodeBlockEntity n : getOutpostNodes(level)) {
            if (!n.isActive()) continue;
            double d = pos.distSqr(n.getBlockPos());
            if (d <= bestDistSq) {
                bestDistSq = d;
                best = n;
            }
        }
        return best;
    }
}
