package com.basenexus.prologue;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.BaseCoreBlockEntity;
import com.basenexus.block.CryoPodBlock;
import com.basenexus.block.CryoPodBlockEntity;
import com.basenexus.block.DecontaminationChamberBlock;
import com.basenexus.block.DroneBlackBoxBlock;
import com.basenexus.block.ShieldGateBlock;
import com.basenexus.block.ShieldGateBlockEntity;
import com.basenexus.block.TacticalLockerBlock;
import com.basenexus.block.TacticalLockerBlock.LockerRole;
import com.basenexus.block.TacticalLockerBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * V16.1/V20 Aegis-Nexus Site-01 128x128 (8x8 chunks) Plains Megacomplex Placer.
 *
 * - Multi-pass noise-sampled biome + terrain flatness search (radius 256 -> 512 -> 1024)
 *   strictly rejecting snowy/frozen/ocean/river/mountain/cold biomes across all 9 footprint points!
 * - Cryo-Bay placed synchronously so spawns never fall into void.
 * - All remaining blocks drain smoothly via PrologueSavedData chunk-keyed queues
 *   (ServerTickEvent.Post + ChunkEvent.Load, NEVER calling level.explode()!).
 */
public final class PrologueStructurePlacer {
    public static final int COMPLEX_SIZE = 128; // V17: 8x8 chunks, 3 levels, 14 furnished zones
    public static final int BUILD_BLOCKS_PER_TICK = 900;
    public static final int GENERATING_BLOCKS_PER_TICK = 2400;
    public static final int RUIN_BLOCKS_PER_TICK = 512;
    public static final int BUILD_FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
    public static final int RUIN_FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

    private static final int PLAINS_SEARCH_RADIUS = 256;
    private static final int PLAINS_SEARCH_STEP = 32;
    private static final int EXTENDED_SEARCH_RADIUS = 512;
    private static final int FALLBACK_SEARCH_RADIUS = 1024;
    private static final int MAX_IDEAL_HEIGHT_VAR = 5;
    private static final int MAX_RELAXED_HEIGHT_VAR = 7;

    private PrologueStructurePlacer() {}

    public static void clearQueues() {
        // Chunk-keyed queues now live durably inside PrologueSavedData!
    }

    public static boolean isBuildInProgress(ServerLevel sl) {
        return PrologueSavedData.get(sl).hasPendingBuild();
    }

    public static boolean isCraterInProgress(ServerLevel sl) {
        return PrologueSavedData.get(sl).hasPendingRuin();
    }

    public static float getBuildProgress(ServerLevel sl) {
        return PrologueSavedData.get(sl).getBuildProgress();
    }

    /**
     * Backward-compatible alias for {@link #findSuitablePlainsOrigin(ServerLevel, BlockPos)}.
     */
    public static BlockPos findPlainsSite(ServerLevel sl, BlockPos hint) {
        return findSuitablePlainsOrigin(sl, hint);
    }

    /**
     * Noise-samples the full 128x128 footprint (9 grid points: 16/64/112 in X & Z) without
     * forcing synchronous chunk loads! Strictly rejects snowy/frozen/ocean/river/mountain/cold biomes
     * and prefers dry flat plains / sunflower_plains / meadow / savanna with height variance <= 5.
     */
    public static BlockPos findSuitablePlainsOrigin(ServerLevel sl, BlockPos hint) {
        return findSuitablePlainsOrigin(sl, hint, null);
    }

    private static BlockPos findSuitablePlainsOrigin(ServerLevel sl, BlockPos hint,
                                                     @javax.annotation.Nullable PrologueSavedData progressData) {
        BlockPos start = new BlockPos((hint.getX() >> 4) << 4, hint.getY(), (hint.getZ() >> 4) << 4);
        ChunkGenerator gen = sl.getChunkSource().getGenerator();
        RandomState rs = sl.getChunkSource().randomState();
        int seaLevel = sl.getSeaLevel();

        // Pass 1: Ideal dry flat plains/sunflower_plains/meadow/savanna within radius 256, variance <= 5
        if (progressData != null) emitPrepProgress(sl, progressData, 0.08F);
        BlockPos ideal = searchSpiral(sl, gen, rs, start, seaLevel, PLAINS_SEARCH_RADIUS, PLAINS_SEARCH_STEP, true, MAX_IDEAL_HEIGHT_VAR);
        if (ideal != null) return ideal;

        // Pass 2: Any non-snowy/non-ocean/non-mountain/warm-temperate biome within radius 512, variance <= 7
        if (progressData != null) emitPrepProgress(sl, progressData, 0.12F);
        BlockPos dryFlat = searchSpiral(sl, gen, rs, start, seaLevel, EXTENDED_SEARCH_RADIUS, PLAINS_SEARCH_STEP, false, MAX_RELAXED_HEIGHT_VAR);
        if (dryFlat != null) return dryFlat;

        // Pass 3: Absolute lowest-penalty candidate within radius 1024 (step 64)
        if (progressData != null) emitPrepProgress(sl, progressData, 0.15F);
        BlockPos best = start;
        int bestPenalty = Integer.MAX_VALUE;
        for (int r = 0; r <= FALLBACK_SEARCH_RADIUS; r += 64) {
            for (int dx = -r; dx <= r; dx += 64) {
                for (int dz = -r; dz <= r; dz += 64) {
                    if (r > 0 && Math.abs(dx) != r && Math.abs(dz) != r) continue;
                    BlockPos cand = start.offset(dx, 0, dz);
                    int penalty = scoreCandidatePenalty(sl, gen, rs, cand, seaLevel);
                    if (penalty < bestPenalty) {
                        bestPenalty = penalty;
                        best = cand;
                        if (penalty == 0) return best;
                    }
                }
            }
        }
        return best;
    }

    private static BlockPos searchSpiral(ServerLevel sl, ChunkGenerator gen, RandomState rs,
                                         BlockPos start, int seaLevel, int maxRadius, int step,
                                         boolean requireIdealBiome, int maxVariance) {
        if (isSiteSuitable(sl, gen, rs, start, seaLevel, requireIdealBiome, maxVariance)) {
            return start;
        }
        for (int r = step; r <= maxRadius; r += step) {
            for (int dx = -r; dx <= r; dx += step) {
                BlockPos p1 = start.offset(dx, 0, -r);
                if (isSiteSuitable(sl, gen, rs, p1, seaLevel, requireIdealBiome, maxVariance)) return p1;
                BlockPos p2 = start.offset(dx, 0, r);
                if (isSiteSuitable(sl, gen, rs, p2, seaLevel, requireIdealBiome, maxVariance)) return p2;
            }
            for (int dz = -r + step; dz <= r - step; dz += step) {
                BlockPos p3 = start.offset(-r, 0, dz);
                if (isSiteSuitable(sl, gen, rs, p3, seaLevel, requireIdealBiome, maxVariance)) return p3;
                BlockPos p4 = start.offset(r, 0, dz);
                if (isSiteSuitable(sl, gen, rs, p4, seaLevel, requireIdealBiome, maxVariance)) return p4;
            }
        }
        return null;
    }

    private static boolean isSiteSuitable(ServerLevel sl, ChunkGenerator gen, RandomState rs,
                                          BlockPos origin, int seaLevel,
                                          boolean requireIdealBiome, int maxVariance) {
        int[] offsets = new int[]{16, 64, 112};
        int minH = Integer.MAX_VALUE;
        int maxH = Integer.MIN_VALUE;
        for (int ox : offsets) {
            for (int oz : offsets) {
                int wx = origin.getX() + ox;
                int wz = origin.getZ() + oz;
                int h = gen.getBaseHeight(wx, wz, Heightmap.Types.WORLD_SURFACE_WG, sl, rs);
                if (h < seaLevel + 2 || h > seaLevel + 34) {
                    return false;
                }
                if (sl.hasChunk(wx >> 4, wz >> 4)) {
                    BlockPos surfProbe = new BlockPos(wx, h, wz);
                    if (!sl.getFluidState(surfProbe).isEmpty() || !sl.getFluidState(surfProbe.below()).isEmpty()) {
                        return false;
                    }
                }
                if (h < minH) minH = h;
                if (h > maxH) maxH = h;
                if (maxH - minH > maxVariance) {
                    return false;
                }
                BlockPos bp = new BlockPos(wx, Math.max(h, seaLevel + 1), wz);
                Holder<Biome> biome = sl.getBiome(bp);
                if (isRejectedBiome(biome, bp)) {
                    return false;
                }
                boolean isCornerOrCenter = (ox == 64 && oz == 64) || (ox != 64 && oz != 64);
                if (requireIdealBiome && isCornerOrCenter && !isIdealFlatBiome(biome, bp)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static int scoreCandidatePenalty(ServerLevel sl, ChunkGenerator gen, RandomState rs,
                                             BlockPos origin, int seaLevel) {
        int[] offsets = new int[]{16, 64, 112};
        int minH = Integer.MAX_VALUE;
        int maxH = Integer.MIN_VALUE;
        int penalty = 0;
        for (int ox : offsets) {
            for (int oz : offsets) {
                int wx = origin.getX() + ox;
                int wz = origin.getZ() + oz;
                int h = gen.getBaseHeight(wx, wz, Heightmap.Types.WORLD_SURFACE_WG, sl, rs);
                if (h < seaLevel + 1) penalty += 600;
                if (h > seaLevel + 28) penalty += 250;
                if (h < minH) minH = h;
                if (h > maxH) maxH = h;
                BlockPos bp = new BlockPos(wx, Math.max(h, seaLevel + 1), wz);
                Holder<Biome> biome = sl.getBiome(bp);
                if (isRejectedBiome(biome, bp)) {
                    penalty += 1200;
                } else if (!isIdealFlatBiome(biome, bp)) {
                    penalty += 40;
                }
            }
        }
        int variance = Math.max(0, maxH - minH);
        penalty += variance * 18;
        if (variance <= MAX_IDEAL_HEIGHT_VAR && penalty == variance * 18) {
            return 0;
        }
        return penalty;
    }

    private static boolean isIdealFlatBiome(Holder<Biome> b, BlockPos pos) {
        if (isRejectedBiome(b, pos)) return false;
        return b.is(Biomes.PLAINS)
                || b.is(Biomes.SUNFLOWER_PLAINS)
                || b.is(Biomes.MEADOW)
                || b.is(Biomes.SAVANNA);
    }

    private static boolean isRejectedBiome(Holder<Biome> b, BlockPos pos) {
        if (b.is(BiomeTags.IS_OCEAN) || b.is(BiomeTags.IS_DEEP_OCEAN)
                || b.is(BiomeTags.IS_RIVER) || b.is(BiomeTags.IS_BEACH)
                || b.is(BiomeTags.IS_MOUNTAIN) || b.is(BiomeTags.IS_HILL)
                || b.is(BiomeTags.IS_TAIGA) || b.is(BiomeTags.IS_JUNGLE)
                || b.is(BiomeTags.HAS_VILLAGE_SNOWY) || b.is(BiomeTags.SPAWNS_SNOW_FOXES)) {
            return true;
        }
        if (b.value().coldEnoughToSnow(pos) || b.value().getBaseTemperature() < 0.45F) {
            return true;
        }
        String key = b.unwrapKey().map(k -> k.location().getPath().toLowerCase(Locale.ROOT)).orElse("");
        return key.contains("snow") || key.contains("frozen") || key.contains("ice")
                || key.contains("cold") || key.contains("grove") || key.contains("peak")
                || key.contains("ocean") || key.contains("river") || key.contains("beach")
                || key.contains("windswept") || key.contains("swamp") || key.contains("mangrove")
                || key.contains("stony_shore") || key.contains("glacier") || key.contains("tundra")
                || key.contains("alpine");
    }

    /**
     * V17/V20: delegates layout to PrologueFacilityBlueprint (128x128, 3 levels, 14 furnished zones).
     */
    public static void beginPlacement(ServerLevel sl, PrologueSavedData data, BlockPos anchorHint) {
        emitPrepProgress(sl, data, 0.05F);
        BlockPos siteNw = findSuitablePlainsOrigin(sl, anchorHint, data);
        emitPrepProgress(sl, data, 0.18F);
        int bx = siteNw.getX();
        int bz = siteNw.getZ();

        int[] ys = new int[]{
                sampleSurfaceY(sl, bx + 16, bz + 16),
                sampleSurfaceY(sl, bx + 112, bz + 16),
                sampleSurfaceY(sl, bx + 64, bz + 64),
                sampleSurfaceY(sl, bx + 16, bz + 112),
                sampleSurfaceY(sl, bx + 112, bz + 112)
        };
        Arrays.sort(ys);
        int minY = sl.getMinBuildHeight();
        int surfaceY = Mth.clamp(ys[2], Math.max(minY + 30, sl.getSeaLevel() + 1), sl.getMaxBuildHeight() - 32);

        data.resetRunPreservingChoice();
        emitPrepProgress(sl, data, 0.20F);
        data.setDimensionId(sl.dimension().location());
        PrologueFacilityBlueprint.populateBlueprint(sl, data, bx, surfaceY, bz);
        applyMoodyCryoBayLighting(sl, data);
        data.setStructurePlaced(true);
        emitPrepProgress(sl, data, 0.25F);
        data.setDirty();
    }

    /**
     * V28.1 Creative #4: Halves the harsh Zone 1 Cryo Bay sea-lantern grid into moody alternating
     * sea-lanterns, dark deepslate tiles, and recessed iron-bar ceiling vents (dy=6 remains sealed).
     */
    private static void applyMoodyCryoBayLighting(ServerLevel sl, PrologueSavedData data) {
        BlockPos ug = data.getUgOrigin();
        if (ug.equals(BlockPos.ZERO)) return;
        BlockState darkTile = Blocks.DEEPSLATE_TILES.defaultBlockState();
        BlockState vent = Blocks.IRON_BARS.defaultBlockState();
        for (int lx : new int[]{56, 64, 72}) {
            for (int lz = 98; lz <= 114; lz += 2) {
                BlockPos lp = ug.offset(lx, 5, lz);
                if (!sl.isLoaded(lp)) continue;
                BlockState cur = sl.getBlockState(lp);
                if (!cur.is(Blocks.SEA_LANTERN)) continue;
                boolean sideLane = (lx == 56 || lx == 72);
                if (sideLane && (lz % 4 == 2)) {
                    sl.setBlock(lp, (lz % 8 == 2) ? vent : darkTile, BUILD_FLAGS);
                } else if (!sideLane && (lz % 4 == 0)) {
                    sl.setBlock(lp, darkTile, BUILD_FLAGS);
                }
            }
        }
    }

    private static void emitPrepProgress(ServerLevel sl, PrologueSavedData data, float progress) {
        data.setPrepProgress(progress);
        if (data.getState() != PrologueSavedData.State.GENERATING) {
            data.setState(PrologueSavedData.State.GENERATING);
        }
        PrologueMeltdownDirector.emitLobbySync(sl, data);
    }

    private static int sampleSurfaceY(ServerLevel sl, int x, int z) {
        int y = sl.getChunkSource().getGenerator().getBaseHeight(
                x, z, Heightmap.Types.WORLD_SURFACE_WG, sl, sl.getChunkSource().randomState());
        if (y < sl.getMinBuildHeight() + 8) {
            return Math.max(sl.getSeaLevel() + 2, 64);
        }
        return y;
    }

    public static void drainLoadedBuilds(ServerLevel sl, PrologueSavedData data) {
        if (!data.hasPendingBuild()) return;
        int budget = (data.getState() == PrologueSavedData.State.GENERATING)
                ? GENERATING_BLOCKS_PER_TICK : BUILD_BLOCKS_PER_TICK;
        data.drainLoadedBuilds(sl, budget, BUILD_FLAGS);
        if (!data.hasPendingBuild()) {
            finalizePlacedBlockEntities(sl, data);
            PrologueMeltdownDirector.emitLobbySync(sl, data);
        }
    }

    public static void drainLoadedRuins(ServerLevel sl, PrologueSavedData data) {
        if (!data.hasPendingRuin()) return;
        data.drainLoadedRuins(sl, RUIN_BLOCKS_PER_TICK, RUIN_FLAGS);
        if (!data.hasPendingRuin()) {
            data.setCraterShellFinished(true);
            populateVaultBarrel(sl, data.getCraterVaultPos().offset(0, 1, -1));
        }
    }

    public static void flushBuildQueue(ServerLevel sl, PrologueSavedData data) {
        // Bounded flush: avoid stalling the server thread for 30s (rest drains smoothly in tick queue!).
        int safety = 0;
        while (data.hasPendingBuild() && safety++ < 8) {
            int moved = data.drainLoadedBuilds(sl, 1000, BUILD_FLAGS);
            if (moved == 0) break; // Leave unloaded chunks for ChunkEvent.Load!
        }
        finalizePlacedBlockEntities(sl, data);
    }

    // -------------------------------------------------------------------------
    // Immediate Cryo-Ward (solid safe spawn box at ugOrigin + [26..38, 0..5, 44..54])
    // -------------------------------------------------------------------------

    private static void placeCryoWardImmediate(ServerLevel sl, PrologueSavedData data, BlockPos ug) {
        BlockState wall = Blocks.WHITE_CONCRETE.defaultBlockState();
        BlockState trim = Blocks.GRAY_CONCRETE.defaultBlockState();
        BlockState floor = Blocks.DEEPSLATE_TILES.defaultBlockState();
        BlockState iceStrip = Blocks.PACKED_ICE.defaultBlockState();
        BlockState light = Blocks.SEA_LANTERN.defaultBlockState();
        BlockState air = Blocks.AIR.defaultBlockState();

        for (int lx = 26; lx <= 38; lx++) {
            for (int lz = 44; lz <= 54; lz++) {
                for (int dy = 0; dy <= 5; dy++) {
                    BlockPos p = ug.offset(lx, dy, lz);
                    if (dy == 0) {
                        sl.setBlock(p, (lx == 32 && lz >= 45 && lz <= 53) ? iceStrip : floor, BUILD_FLAGS);
                    } else if (dy == 5) {
                        boolean lamp = lx == 32 && (lz == 46 || lz == 49 || lz == 52);
                        sl.setBlock(p, lamp ? light : trim, BUILD_FLAGS);
                    } else if (lx == 26 || lx == 38 || lz == 54) {
                        sl.setBlock(p, dy == 1 ? trim : wall, BUILD_FLAGS);
                    } else if (lz == 44) {
                        // North doorway to Medical/Locker Wing
                        boolean door = Math.abs(lx - 32) <= 1 && dy <= 3;
                        sl.setBlock(p, door ? air : (dy == 1 ? trim : wall), BUILD_FLAGS);
                    } else {
                        sl.setBlock(p, air, BUILD_FLAGS);
                    }
                }
            }
        }

        // 4 CryoPods facing across the central frost strip
        placeCryoPodNow(sl, data, ug.offset(29, 1, 51), Direction.EAST, 1);
        placeCryoPodNow(sl, data, ug.offset(35, 1, 51), Direction.WEST, 2);
        placeCryoPodNow(sl, data, ug.offset(29, 1, 47), Direction.EAST, 3);
        placeCryoPodNow(sl, data, ug.offset(35, 1, 47), Direction.WEST, 4);

        data.getStrobePositions().add(ug.offset(27, 4, 45));
        data.getStrobePositions().add(ug.offset(37, 4, 45));
        sl.setBlock(ug.offset(27, 4, 45), light, BUILD_FLAGS);
        sl.setBlock(ug.offset(37, 4, 45), light, BUILD_FLAGS);
    }

    private static void placeCryoPodNow(ServerLevel sl, PrologueSavedData data, BlockPos lowerPos, Direction facing, int index) {
        BlockState lower = BaseNexusMod.CRYO_POD_BLOCK.get().defaultBlockState()
                .setValue(CryoPodBlock.FACING, facing)
                .setValue(CryoPodBlock.OPEN, false)
                .setValue(CryoPodBlock.HALF, DoubleBlockHalf.LOWER);
        BlockState upper = lower.setValue(CryoPodBlock.HALF, DoubleBlockHalf.UPPER);
        sl.setBlock(lowerPos, lower, BUILD_FLAGS);
        sl.setBlock(lowerPos.above(), upper, BUILD_FLAGS);
        if (sl.getBlockEntity(lowerPos) instanceof CryoPodBlockEntity be) {
            be.setPodIndex(index);
        }
        data.getCryoPodPositions().add(lowerPos.immutable());
    }

    // -------------------------------------------------------------------------
    // Surface 64x64 (4x4 chunk) Aegis-Nexus Megacomplex
    // -------------------------------------------------------------------------

    private static void queueSurfaceMegacomplex(PrologueSavedData data, BlockPos o) {
        BlockState concrete = Blocks.GRAY_CONCRETE.defaultBlockState();
        BlockState darkSlab = Blocks.DEEPSLATE_BRICKS.defaultBlockState();
        BlockState asphalt = Blocks.POLISHED_DEEPSLATE.defaultBlockState();
        BlockState floor = Blocks.POLISHED_ANDESITE.defaultBlockState();
        BlockState hazard = Blocks.YELLOW_CONCRETE.defaultBlockState();
        BlockState light = Blocks.SEA_LANTERN.defaultBlockState();
        BlockState ochre = Blocks.OCHRE_FROGLIGHT.defaultBlockState();
        BlockState air = Blocks.AIR.defaultBlockState();
        BlockState mycelium = Blocks.MYCELIUM.defaultBlockState();
        BlockState flesh = Blocks.NETHER_WART_BLOCK.defaultBlockState();

        // 1. Flat foundation pad + clearing low overhang (dy=0 floor, dy=-1..-2 skirt, dy=1..6 clear air)
        for (int lx = 0; lx < COMPLEX_SIZE; lx++) {
            for (int lz = 0; lz < COMPLEX_SIZE; lz++) {
                boolean courtyard = lx >= 22 && lx <= 42 && lz >= 22 && lz <= 42;
                boolean westBreach = lx <= 20;
                boolean road = (lz >= 30 && lz <= 34) || (lx >= 30 && lx <= 34);
                int h = Math.abs((lx * 37 + lz * 19) ^ (lx * lz));

                BlockState top = courtyard
                        ? ((Math.abs(lx - 32) == 10 || Math.abs(lz - 32) == 10) ? hazard : floor)
                        : (westBreach && h % 4 == 0 ? mycelium
                        : (westBreach && h % 11 == 0 ? flesh
                        : (road ? asphalt : concrete)));

                data.enqueueChunkBuild(o.offset(lx, -1, lz), Blocks.STONE_BRICKS.defaultBlockState());
                data.enqueueChunkBuild(o.offset(lx, 0, lz), top);
                // Clear trees/hills above the yard inside our footprint (compact 6-block sweep)
                for (int dy = 1; dy <= 6; dy++) {
                    // Skylight opening above underground observation gallery [26..38, 16..22]
                    if (dy == 1 && lx >= 28 && lx <= 36 && lz >= 17 && lz <= 21) continue;
                    data.enqueueChunkBuild(o.offset(lx, dy, lz), air);
                }
            }
        }

        // Reinforced observation skylight looking straight down into Observation Gallery
        for (int lx = 28; lx <= 36; lx++) {
            for (int lz = 17; lz <= 21; lz++) {
                BlockPos gp = o.offset(lx, 0, lz);
                data.enqueueChunkBuild(gp, Blocks.LIGHT_BLUE_STAINED_GLASS.defaultBlockState());
                data.getGalleryGlassPositions().add(gp.immutable());
            }
        }

        // 2. Perimeter Wall (height 5) — WEST BREACHED, EAST INTACT HOLDING!
        for (int i = 0; i < COMPLEX_SIZE; i++) {
            // North & South walls
            for (int dy = 1; dy <= 5; dy++) {
                boolean westCollapseN = i <= 18 && dy > (i % 3 + 1);
                boolean westCollapseS = i <= 18 && dy > ((i + 1) % 3 + 1);
                if (!westCollapseN) data.enqueueChunkBuild(o.offset(i, dy, 0), dy == 5 ? concrete : darkSlab);
                if (!westCollapseS) data.enqueueChunkBuild(o.offset(i, dy, 63), dy == 5 ? concrete : darkSlab);
            }
            // West wall (lz=20..44 torn wide open by Virex breach!)
            if (i < 20 || i > 44) {
                int wh = (i == 19 || i == 45) ? 2 : 4;
                for (int dy = 1; dy <= wh; dy++) {
                    data.enqueueChunkBuild(o.offset(0, dy, i), (i % 5 == 0 && dy == wh) ? flesh : darkSlab);
                }
            } else if (i % 6 == 0) {
                data.enqueueChunkBuild(o.offset(0, 1, i), Blocks.CRACKED_DEEPSLATE_BRICKS.defaultBlockState());
                data.enqueueChunkBuild(o.offset(0, 2, i), flesh);
            }
            // East wall (100% intact + ShieldGate doorway at lz=31..33!)
            for (int dy = 1; dy <= 5; dy++) {
                boolean gate = i >= 31 && i <= 33 && dy <= 3;
                if (!gate) {
                    data.enqueueChunkBuild(o.offset(63, dy, i), dy == 5 ? concrete : darkSlab);
                }
            }
        }

        // East ShieldGate (Surface Exit!)
        data.enqueueChunkBuild(data.getSurfaceGatePos(),
                BaseNexusMod.SHIELD_GATE_BLOCK.get().defaultBlockState().setValue(ShieldGateBlock.FACING, Direction.EAST));

        // 3. Watchtowers: 2 Intact East Towers + 1 Smoldering Breached West Tower
        queueWatchtower(data, o.offset(56, 1, 10), false, ochre);
        queueWatchtower(data, o.offset(56, 1, 48), false, ochre);
        queueWatchtower(data, o.offset(4, 1, 12), true, ochre);

        // 4. NW & SW Power Plant Wings (real RelicGenerator + DieselATS + Capacitor + Cable feeders!)
        queuePowerWing(data, o.offset(6, 1, 6), true);
        queuePowerWing(data, o.offset(6, 1, 48), false);

        // Power cable trunks feeding into Central Courtyard Core T5
        for (int lx = 12; lx <= 29; lx++) {
            data.enqueueChunkBuild(o.offset(lx, 1, 32), BaseNexusMod.ENERGY_CABLE_BLOCK.get().defaultBlockState());
        }
        // Snapped gap in West cable trunk showing breach damage
        data.enqueueChunkBuild(o.offset(17, 1, 32), Blocks.AIR.defaultBlockState());
        data.enqueueChunkBuild(o.offset(18, 1, 32), Blocks.MAGMA_BLOCK.defaultBlockState());

        // 5. Central Courtyard Base Core T5 (facilityLocked=true, outdoors!)
        for (int cx = 29; cx <= 35; cx += 6) {
            for (int cz = 29; cz <= 35; cz += 6) {
                for (int dy = 1; dy <= 5; dy++) {
                    data.enqueueChunkBuild(o.offset(cx, dy, cz), dy == 5 ? light : Blocks.IRON_BLOCK.defaultBlockState());
                }
            }
        }
        data.enqueueChunkBuild(data.getCoreT5Pos(), BaseNexusMod.BASE_CORE_BLOCK.get().defaultBlockState());
        data.enqueueChunkBuild(data.getDecoyBeaconPos(), BaseNexusMod.DECOY_BEACON_BLOCK.get().defaultBlockState());

        // 6. East Surface Exit Bunker housing liftTopAnchor (lx=52..59, lz=28..36)
        for (int lx = 52; lx <= 59; lx++) {
            for (int lz = 28; lz <= 36; lz++) {
                for (int dy = 1; dy <= 4; dy++) {
                    boolean shell = dy == 4 || lx == 52 || lz == 28 || lz == 36
                            || (lx == 59 && !(lz >= 31 && lz <= 33 && dy <= 3));
                    if (shell) {
                        data.enqueueChunkBuild(o.offset(lx, dy, lz),
                                (dy == 4 && lx == 55 && lz == 32) ? light : concrete);
                    } else {
                        data.enqueueChunkBuild(o.offset(lx, dy, lz), air);
                    }
                }
            }
        }

        // West smoke plumes (zero lava cascades!)
        data.enqueueChunkBuild(o.offset(8, 1, 20), Blocks.CAMPFIRE.defaultBlockState());
        data.enqueueChunkBuild(o.offset(14, 1, 42), Blocks.CAMPFIRE.defaultBlockState());
        data.enqueueChunkBuild(o.offset(7, 1, 36), Blocks.MAGMA_BLOCK.defaultBlockState());
    }

    private static void queueWatchtower(PrologueSavedData data, BlockPos base, boolean ruined, BlockState beacon) {
        BlockState leg = ruined ? Blocks.CRACKED_DEEPSLATE_BRICKS.defaultBlockState() : Blocks.IRON_BLOCK.defaultBlockState();
        BlockState deck = Blocks.GRAY_CONCRETE.defaultBlockState();
        int topH = ruined ? 5 : 8;

        for (int dx = 0; dx <= 4; dx += 4) {
            for (int dz = 0; dz <= 4; dz += 4) {
                int h = ruined && dx == 0 ? 3 : topH;
                for (int dy = 0; dy < h; dy++) {
                    data.enqueueChunkBuild(base.offset(dx, dy, dz), leg);
                }
            }
        }
        for (int dx = 0; dx <= 4; dx++) {
            for (int dz = 0; dz <= 4; dz++) {
                if (ruined && dx == 0 && dz < 3) continue;
                data.enqueueChunkBuild(base.offset(dx, topH, dz), deck);
            }
        }
        if (ruined) {
            data.enqueueChunkBuild(base.offset(2, topH + 1, 2), Blocks.CAMPFIRE.defaultBlockState());
            data.enqueueChunkBuild(base.offset(3, topH + 1, 3), Blocks.NETHER_WART_BLOCK.defaultBlockState());
        } else {
            data.enqueueChunkBuild(base.offset(2, topH + 1, 2), beacon);
            data.enqueueChunkBuild(base.offset(2, topH + 2, 2), Blocks.IRON_BARS.defaultBlockState());
        }
    }

    private static void queuePowerWing(PrologueSavedData data, BlockPos base, boolean north) {
        BlockState floor = Blocks.POLISHED_DEEPSLATE.defaultBlockState();
        for (int dx = 0; dx <= 10; dx++) {
            for (int dz = 0; dz <= 8; dz++) {
                data.enqueueChunkBuild(base.offset(dx, -1, dz), floor);
            }
        }
        data.enqueueChunkBuild(base.offset(2, 0, 2), BaseNexusMod.RELIC_RTG_CORE_BLOCK.get().defaultBlockState());
        data.enqueueChunkBuild(base.offset(5, 0, 2), BaseNexusMod.DIESEL_ATS_BLOCK.get().defaultBlockState());
        data.enqueueChunkBuild(base.offset(8, 0, 2), BaseNexusMod.NEXUS_CAPACITOR_BLOCK.get().defaultBlockState());
        data.enqueueChunkBuild(base.offset(5, 0, 6), BaseNexusMod.POWER_RELAY_POLE_BLOCK.get().defaultBlockState());
        if (north) {
            data.enqueueChunkBuild(base.offset(2, 0, 6), BaseNexusMod.RELIC_SOLAR_ARRAY_BLOCK.get().defaultBlockState());
        }
        for (int cx = 2; cx <= 8; cx++) {
            data.enqueueChunkBuild(base.offset(cx, 0, 3), BaseNexusMod.ENERGY_CABLE_BLOCK.get().defaultBlockState());
        }
    }

    // -------------------------------------------------------------------------
    // Underground Complex: Locker Wing, Seed-Zero Vault, Conduit Tunnels, Gallery, Decon, Lift
    // -------------------------------------------------------------------------

    private static void queueUndergroundComplex(PrologueSavedData data, BlockPos o, BlockPos ug) {
        BlockState white = Blocks.WHITE_CONCRETE.defaultBlockState();
        BlockState gray = Blocks.GRAY_CONCRETE.defaultBlockState();
        BlockState slate = Blocks.DEEPSLATE_BRICKS.defaultBlockState();
        BlockState tile = Blocks.DEEPSLATE_TILES.defaultBlockState();
        BlockState light = Blocks.SEA_LANTERN.defaultBlockState();
        BlockState air = Blocks.AIR.defaultBlockState();

        // 1. Medical / Locker Wing [26..38, 0..5, 32..43]
        carveRoom(data, ug, 26, 38, 32, 43, 5, tile, white, gray, light);
        // South doorway to Cryo-Ward + North doorway to Gallery + West doorway to Seed-Zero Lab + East to Decon
        openDoorway(data, ug, 31, 33, 43, 43, 1, 3);
        openDoorway(data, ug, 31, 33, 32, 32, 1, 3);
        openDoorway(data, ug, 26, 26, 35, 37, 1, 3);
        openDoorway(data, ug, 38, 38, 31, 33, 1, 3);

        // 3 Tactical Lockers
        queueLocker(data, ug.offset(28, 1, 38), Direction.EAST, LockerRole.RESEARCH_LEAD);
        queueLocker(data, ug.offset(36, 1, 38), Direction.WEST, LockerRole.SITE_SECURITY);
        queueLocker(data, ug.offset(32, 1, 37), Direction.SOUTH, LockerRole.SOLO_OVERRIDE);
        data.getStrobePositions().add(ug.offset(27, 4, 34));
        data.getStrobePositions().add(ug.offset(37, 4, 34));

        // 2. Lab & Seed-Zero Vault [12..25, 0..5, 26..38]
        carveRoom(data, ug, 12, 25, 26, 38, 5, tile, slate, gray, light);
        openDoorway(data, ug, 25, 25, 35, 37, 1, 3);
        openDoorway(data, ug, 18, 20, 26, 26, 1, 3);
        // Illuminated Seed-Zero Vault Pedestal at ug + (18, 1, 32)
        BlockPos ped = data.getSeedZeroPedestalPos();
        data.enqueueChunkBuild(ped.below(), Blocks.LODESTONE.defaultBlockState());
        data.enqueueChunkBuild(ped, Blocks.OCHRE_FROGLIGHT.defaultBlockState());
        data.enqueueChunkBuild(ped.offset(-1, 0, -1), Blocks.IRON_BARS.defaultBlockState());
        data.enqueueChunkBuild(ped.offset(1, 0, -1), Blocks.IRON_BARS.defaultBlockState());
        data.enqueueChunkBuild(ped.offset(-1, 0, 1), Blocks.IRON_BARS.defaultBlockState());
        data.enqueueChunkBuild(ped.offset(1, 0, 1), Blocks.IRON_BARS.defaultBlockState());

        // 3. Power Conduit Tunnels [16..25, 0..4, 16..25] connecting Lab -> Observation Gallery!
        carveRoom(data, ug, 16, 25, 16, 25, 4, slate, slate, gray, light);
        openDoorway(data, ug, 25, 25, 20, 22, 1, 3);
        for (int lx = 17; lx <= 24; lx++) {
            data.enqueueChunkBuild(ug.offset(lx, 1, 17), BaseNexusMod.ENERGY_CABLE_BLOCK.get().defaultBlockState());
        }

        // 4. Observation Gallery [26..38, 0..5, 16..31] overlooking Surface Courtyard skylight!
        carveRoom(data, ug, 26, 38, 16, 31, 5, tile, slate, gray, light);
        openDoorway(data, ug, 31, 33, 31, 31, 1, 3);
        openDoorway(data, ug, 26, 26, 20, 22, 1, 3);
        openDoorway(data, ug, 38, 38, 30, 32, 1, 3);
        // Open shaft straight up to surface skylight glass at [28..36, 17..21]
        for (int lx = 28; lx <= 36; lx++) {
            for (int lz = 17; lz <= 21; lz++) {
                for (int sy = ug.getY() + 5; sy < o.getY(); sy++) {
                    data.enqueueChunkBuild(new BlockPos(o.getX() + lx, sy, o.getZ() + lz), air);
                }
            }
        }
        // Entry ShieldGate at Gallery threshold
        data.enqueueChunkBuild(data.getGalleryGatePos(),
                BaseNexusMod.SHIELD_GATE_BLOCK.get().defaultBlockState().setValue(ShieldGateBlock.FACING, Direction.SOUTH));
        data.getStrobePositions().add(ug.offset(28, 4, 24));
        data.getStrobePositions().add(ug.offset(36, 4, 24));

        // 5. Decon Airlock [39..49, 0..5, 28..36]
        carveRoom(data, ug, 39, 49, 28, 36, 5, tile, white, gray, light);
        openDoorway(data, ug, 39, 39, 30, 32, 1, 3);
        openDoorway(data, ug, 49, 49, 31, 33, 1, 3);
        // Ceiling fluorescent lamps for rolling light-wave shutoff
        for (int lx : new int[]{40, 42, 44, 46, 48}) {
            BlockPos lp = ug.offset(lx, 5, 32);
            data.enqueueChunkBuild(lp, light);
            data.getDeconCeilingLampPositions().add(lp.immutable());
        }
        data.enqueueChunkBuild(data.getDeconControllerPos(),
                BaseNexusMod.DECON_CHAMBER_BLOCK.get().defaultBlockState().setValue(DecontaminationChamberBlock.FACING, Direction.EAST));
        data.enqueueChunkBuild(data.getDeconGatePos(),
                BaseNexusMod.SHIELD_GATE_BLOCK.get().defaultBlockState().setValue(ShieldGateBlock.FACING, Direction.EAST));
        // 2 glowing weld bolts flanking Decon gate
        BlockPos boltN = ug.offset(48, 2, 30);
        BlockPos boltS = ug.offset(48, 2, 34);
        data.enqueueChunkBuild(boltN, Blocks.OCHRE_FROGLIGHT.defaultBlockState());
        data.enqueueChunkBuild(boltS, Blocks.OCHRE_FROGLIGHT.defaultBlockState());
        data.getDeconWeldBoltPositions().add(boltN.immutable());
        data.getDeconWeldBoltPositions().add(boltS.immutable());
        // Emergency backup tool barrel
        data.enqueueChunkBuild(ug.offset(42, 1, 35), Blocks.BARREL.defaultBlockState().setValue(BarrelBlock.FACING, Direction.NORTH));
        data.getStrobePositions().add(ug.offset(44, 4, 29));
        data.getStrobePositions().add(ug.offset(44, 4, 35));

        // 6. Sealed Cargo Lift Chamber [50..58, 0..6, 28..36]
        carveRoom(data, ug, 50, 58, 28, 36, 6, Blocks.IRON_BLOCK.defaultBlockState(), slate, Blocks.IRON_BLOCK.defaultBlockState(), light);
        openDoorway(data, ug, 50, 50, 31, 33, 1, 3);
        data.enqueueChunkBuild(data.getLiftHatchPos(), Blocks.IRON_BARS.defaultBlockState());
    }

    private static void carveRoom(PrologueSavedData data, BlockPos ug,
                                  int x0, int x1, int z0, int z1, int height,
                                  BlockState floor, BlockState wall, BlockState trim, BlockState light) {
        BlockState air = Blocks.AIR.defaultBlockState();
        for (int lx = x0; lx <= x1; lx++) {
            for (int lz = z0; lz <= z1; lz++) {
                for (int dy = 0; dy <= height; dy++) {
                    BlockPos p = ug.offset(lx, dy, lz);
                    if (dy == 0) {
                        data.enqueueChunkBuild(p, floor);
                    } else if (dy == height) {
                        boolean lamp = ((lx + lz) % 6 == 0) && lx > x0 && lx < x1 && lz > z0 && lz < z1;
                        data.enqueueChunkBuild(p, lamp ? light : trim);
                    } else if (lx == x0 || lx == x1 || lz == z0 || lz == z1) {
                        data.enqueueChunkBuild(p, dy == 1 ? trim : wall);
                    } else {
                        data.enqueueChunkBuild(p, air);
                    }
                }
            }
        }
    }

    private static void openDoorway(PrologueSavedData data, BlockPos ug, int x0, int x1, int z0, int z1, int y0, int y1) {
        BlockState air = Blocks.AIR.defaultBlockState();
        for (int lx = x0; lx <= x1; lx++) {
            for (int lz = z0; lz <= z1; lz++) {
                for (int dy = y0; dy <= y1; dy++) {
                    data.enqueueChunkBuild(ug.offset(lx, dy, lz), air);
                }
            }
        }
    }

    private static void queueLocker(PrologueSavedData data, BlockPos lowerPos, Direction facing, LockerRole role) {
        BlockState lower = BaseNexusMod.TACTICAL_LOCKER_BLOCK.get().defaultBlockState()
                .setValue(TacticalLockerBlock.FACING, facing)
                .setValue(TacticalLockerBlock.OPEN, false)
                .setValue(TacticalLockerBlock.HALF, DoubleBlockHalf.LOWER)
                .setValue(TacticalLockerBlock.ROLE, role);
        BlockState upper = lower.setValue(TacticalLockerBlock.HALF, DoubleBlockHalf.UPPER);
        data.enqueueChunkBuild(lowerPos, lower);
        data.enqueueChunkBuild(lowerPos.above(), upper);
        data.getLockerPositions().add(lowerPos.immutable());
    }

    public static void finalizePlacedBlockEntities(ServerLevel sl, PrologueSavedData data) {
        // V22: Watertight drain + surface canopy wipe on all loaded chunks inside Site-01!
        data.drainLoadedWaterAndCanopy(sl);

        // Courtyard Base Core T5: LOCKED to Aegis-Nexus facility (even in creative!) and pre-charged!
        BlockPos corePos = data.getCoreT5Pos();
        if (sl.isLoaded(corePos) && sl.getBlockEntity(corePos) instanceof BaseCoreBlockEntity core) {
            if (core.getTier() < 5) {
                CompoundTag t5 = new CompoundTag();
                t5.putInt("Tier", 5);
                t5.putString("CoreState", BaseCoreBlockEntity.CoreState.OPERATIONAL.name());
                t5.putInt("Energy", 5_000_000);
                t5.putBoolean("ShieldActive", true);
                t5.putBoolean("FacilityLocked", true);
                t5.putBoolean("BreachedRuin", data.isCraterShellStarted());
                core.loadRelocationData(t5, sl.registryAccess());
                core.assembleMultiblock();
            }
            core.setFacilityLocked(true);
            core.setPrologueShieldState(true, 1.0F, 0x00E5FF);
            core.markDirtyAndSync();
        }

        configureGate(sl, data.getGalleryGatePos(), true);
        configureGate(sl, data.getDeconGatePos(), data.isDeconUnlocked());
        configureGate(sl, data.getSurfaceGatePos(), true);
        if (data.isCasePickedUp()) {
            PrologueMeltdownDirector.unlockEscapeBulkheads(sl, data);
        }

        if (data.getLockerPositions().size() >= 3) {
            configureLocker(sl, data.getLockerPositions().get(0), LockerRole.RESEARCH_LEAD);
            configureLocker(sl, data.getLockerPositions().get(1), LockerRole.SITE_SECURITY);
            configureLocker(sl, data.getLockerPositions().get(2), LockerRole.SOLO_OVERRIDE);
        }

        BlockPos backupBarrel = data.getDeconControllerPos().offset(-2, 0, 5);
        if (sl.isLoaded(backupBarrel) && sl.getBlockEntity(backupBarrel) instanceof BarrelBlockEntity barrel) {
            barrel.setItem(0, new ItemStack(BaseNexusMod.THERMAL_CUTTER.get()));
            barrel.setItem(1, new ItemStack(BaseNexusMod.HACKING_DEVICE.get()));
            barrel.setItem(2, new ItemStack(BaseNexusMod.CRYO_CHARGE.get(), 2));
            barrel.setItem(3, new ItemStack(BaseNexusMod.BIO_FILTER_MASK.get()));
            barrel.setItem(4, new ItemStack(BaseNexusMod.POCKET_AEGIS_GENERATOR.get()));
            barrel.setChanged();
        }

        // V18 Survival horror weapon/tool loot barrels (Armory + Checkpoint Alpha fallen guard!)
        if (!data.getUgOrigin().equals(BlockPos.ZERO)) {
            stockWeaponLootBarrel(sl, data.getUgOrigin().offset(64, 1, 79), false);
            stockWeaponLootBarrel(sl, data.getUgOrigin().offset(60, 9, 62), true);
        }
    }

    private static void stockWeaponLootBarrel(ServerLevel sl, BlockPos pos, boolean includeSidearm) {
        if (!sl.isLoaded(pos) || !(sl.getBlockEntity(pos) instanceof BarrelBlockEntity barrel)) return;
        int slot = 0;
        if (includeSidearm) {
            ItemStack sidearm = TacticalLockerBlockEntity.createOptionalTaczSidearm();
            if (!sidearm.isEmpty()) {
                barrel.setItem(slot++, sidearm);
            } else {
                barrel.setItem(slot++, new ItemStack(BaseNexusMod.EMP_DISRUPTOR.get()));
            }
        }
        barrel.setItem(slot++, new ItemStack(BaseNexusMod.THERMAL_CUTTER.get()));
        barrel.setItem(slot++, new ItemStack(BaseNexusMod.HACKING_DEVICE.get()));
        barrel.setItem(slot++, new ItemStack(BaseNexusMod.BIO_FILTER_MASK.get()));
        if (includeSidearm) {
            barrel.setItem(slot, new ItemStack(BaseNexusMod.CRYO_CHARGE.get(), 2));
        }
        barrel.setChanged();
    }

    private static void configureGate(ServerLevel sl, BlockPos pos, boolean open) {
        if (pos.equals(BlockPos.ZERO) || !sl.isLoaded(pos)) return;
        if (sl.getBlockEntity(pos) instanceof com.basenexus.block.PrologueBulkheadDoorBlockEntity bulkhead) {
            bulkhead.setOpenRemote(open);
        } else if (sl.getBlockEntity(pos) instanceof ShieldGateBlockEntity gate) {
            gate.setSizePreset(1);
            gate.setAutoModeRemote(false);
            gate.setOpenRemote(open);
            gate.rebuildGateFrame();
            gate.markDirtyAndSync();
        }
    }

    private static void configureLocker(ServerLevel sl, BlockPos pos, LockerRole role) {
        if (pos.equals(BlockPos.ZERO) || !sl.isLoaded(pos)) return;
        if (sl.getBlockEntity(pos) instanceof TacticalLockerBlockEntity locker) {
            locker.setRole(role);
        }
    }

    // -------------------------------------------------------------------------
    // T-00:00 Half-Destroyed / Half-Infected Complex Ruin (<= 128 blocks/tick, ZERO explode!)
    // -------------------------------------------------------------------------

    public static void startCraterShell(ServerLevel sl, PrologueSavedData data) {
        BlockPos corePos = data.getCoreT5Pos();

        // V28: Destroy courtyard T5 cleanly (zero dome, zero FE, zero re-energize!)
        if (sl.isLoaded(corePos) && sl.getBlockEntity(corePos) instanceof BaseCoreBlockEntity core) {
            core.forceDestroyedRuin();
        }

        PrologueFacilityBlueprint.queueHalfRuin(data);
        data.setCraterShellStarted(true);
        data.setDirty();
    }

    private static void populateVaultBarrel(ServerLevel sl, BlockPos pos) {
        if (sl.isLoaded(pos) && sl.getBlockEntity(pos) instanceof BarrelBlockEntity barrel) {
            barrel.setItem(0, new ItemStack(BaseNexusMod.NEXUS_RELIC_KEY.get()));
            for (int i = 0; i < 3; i++) {
                ItemStack pad = new ItemStack(BaseNexusMod.LORE_DATA_PAD.get());
                CompoundTag tag = new CompoundTag();
                tag.putInt("LoreEntry", 2 + i);
                pad.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
                barrel.setItem(1 + i, pad);
            }
            barrel.setChanged();
        }
    }
}
