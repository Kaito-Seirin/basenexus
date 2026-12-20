package com.basenexus.compat;

import com.basenexus.block.BaseCoreBlockEntity;
import com.basenexus.block.IffTransponderBlockEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.neoforged.fml.ModList;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collection;

/**
 * Soft-dependency reflection bridge for Sable / Create: Aeronautics.
 * Never hard-imports any Sable or Aeronautics classes.
 */
public final class SableCompat {
    private static boolean initialized = false;
    private static Object sableHelper = null;
    private static Method getAllIntersectingMethod = null;
    private static Constructor<?> boxConstructor = null;

    private SableCompat() {}

    public static boolean hasSable() {
        return ModList.get().isLoaded("sable");
    }

    public static boolean hasAeronautics() {
        return ModList.get().isLoaded("aeronautics");
    }

    private static void ensureInit() {
        if (initialized) return;
        initialized = true;
        if (!hasSable()) return;
        try {
            Class<?> sableCls = null;
            for (String candidate : new String[]{
                    "dev.ryanhcode.sable.Sable",
                    "com.possible_triangle.sable.Sable"
            }) {
                try {
                    sableCls = Class.forName(candidate);
                    break;
                } catch (ClassNotFoundException ignored) {}
            }
            if (sableCls == null) return;

            Field helperField = sableCls.getField("HELPER");
            sableHelper = helperField.get(null);
            if (sableHelper == null) return;

            for (Method m : sableHelper.getClass().getMethods()) {
                if (m.getName().equals("getAllIntersecting") && m.getParameterCount() == 2) {
                    Class<?>[] params = m.getParameterTypes();
                    if (Level.class.isAssignableFrom(params[0])) {
                        getAllIntersectingMethod = m;
                        Class<?> boxInterface = params[1];
                        String ifaceName = boxInterface.getName();
                        String implName = ifaceName.endsWith("c")
                                ? ifaceName.substring(0, ifaceName.length() - 1)
                                : ifaceName;
                        try {
                            Class<?> implCls = Class.forName(implName);
                            boxConstructor = implCls.getConstructor(
                                    double.class, double.class, double.class,
                                    double.class, double.class, double.class);
                        } catch (Throwable ignored) {
                            if (!boxInterface.isInterface()) {
                                boxConstructor = boxInterface.getConstructor(
                                        double.class, double.class, double.class,
                                        double.class, double.class, double.class);
                            }
                        }
                        break;
                    }
                }
            }
        } catch (Throwable ignored) {
            sableHelper = null;
            getAllIntersectingMethod = null;
        }
    }

    /**
     * Scans intersecting Sable SubLevels in the given world AABB for an active IffTransponderBlockEntity
     * authorized for the given BaseCoreBlockEntity.
     */
    public static boolean hasAuthorizedShipInVolume(Level level, AABB volume, BaseCoreBlockEntity core) {
        if (level == null || core == null || !hasSable()) return false;
        ensureInit();
        if (sableHelper == null || getAllIntersectingMethod == null || boxConstructor == null) {
            return false;
        }
        try {
            Object box = boxConstructor.newInstance(
                    volume.minX, volume.minY, volume.minZ,
                    volume.maxX, volume.maxY, volume.maxZ);
            Object res = getAllIntersectingMethod.invoke(sableHelper, level, box);
            if (!(res instanceof Collection<?> subLevels) || subLevels.isEmpty()) {
                return false;
            }
            for (Object sub : subLevels) {
                if (sub == null) continue;
                if (checkSubLevelForAuthorizedIff(sub, core)) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static boolean checkSubLevelForAuthorizedIff(Object subLevel, BaseCoreBlockEntity core) {
        try {
            // Try LevelPlot.getLoadedChunks() via getPlot() or plot()
            Object plot = null;
            for (String mName : new String[]{"getPlot", "plot", "getLevelPlot"}) {
                try {
                    Method m = subLevel.getClass().getMethod(mName);
                    plot = m.invoke(subLevel);
                    if (plot != null) break;
                } catch (Throwable ignored) {}
            }
            if (plot != null) {
                Method getChunks = null;
                for (String mName : new String[]{"getLoadedChunks", "loadedChunks"}) {
                    try {
                        getChunks = plot.getClass().getMethod(mName);
                        break;
                    } catch (Throwable ignored) {}
                }
                if (getChunks != null) {
                    Object chunksObj = getChunks.invoke(plot);
                    if (chunksObj instanceof Iterable<?> chunks) {
                        for (Object c : chunks) {
                            if (c instanceof LevelChunk lc) {
                                for (BlockEntity be : lc.getBlockEntities().values()) {
                                    if (be instanceof IffTransponderBlockEntity iff && iff.isAuthorizedFor(core)) {
                                        return true;
                                    }
                                }
                            }
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }
}
