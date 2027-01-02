package com.basenexus.prologue;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.LongTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;

import javax.annotation.Nullable;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Persistent world state for the Aegis-Nexus Site-01 Co-op Prologue & Escape (V16.1).
 * Includes chunk-keyed build & ruin edit queues (safe across restarts & unloaded chunks,
 * NEVER calling level.explode()!).
 */
public class PrologueSavedData extends SavedData {
    private static final String DATA_NAME = "basenexus_prologue";

    public static final int MIN_MELTDOWN_TICKS = 300 * 20;  // 5m
    public static final int MAX_MELTDOWN_TICKS = 600 * 20;  // 10m
    public static final int DEFAULT_MELTDOWN_TICKS = 420 * 20; // 7m = 8400t

    public static final SavedData.Factory<PrologueSavedData> FACTORY =
            new SavedData.Factory<>(PrologueSavedData::new, PrologueSavedData::load);

    public enum State {
        IDLE,
        GENERATING,
        LOBBY,
        WAKEUP,
        BRIEFING,
        MELTDOWN,
        ESCAPED
    }

    public enum Checkpoint {
        CRYO(0),
        GALLERY(1),
        DECON(2),
        LIFT(3),
        SURFACE(4);

        private final int order;

        Checkpoint(int order) {
            this.order = order;
        }

        public int order() {
            return order;
        }

        public boolean isAtLeast(Checkpoint other) {
            return this.order >= other.order;
        }

        public static Checkpoint fromName(String name) {
            if (name == null) return CRYO;
            try {
                return valueOf(name);
            } catch (IllegalArgumentException ignored) {
                return CRYO;
            }
        }
    }

    public enum Role {
        RESEARCH_LEAD,
        SITE_SECURITY,
        SOLO_OVERRIDE
    }

    public record ChunkBlockEdit(BlockPos pos, BlockState state) {}

    // First-join world start choice & V16.1 A.R.I.A. state
    private boolean startChoicePending = true;
    private boolean prologueChosen = false;
    private boolean coopMode = false;
    private String callsignKey = "specialist";
    private String callsignDisplay = "";
    private boolean pdaAiTransferred = false;
    private boolean casePickedUp = false;

    private State state = State.IDLE;
    private Checkpoint checkpoint = Checkpoint.CRYO;
    private ResourceLocation dimensionId = Level.OVERWORLD.location();
    private boolean structurePlaced = false;
    private BlockPos origin = BlockPos.ZERO;      // NW corner of 64x64 surface megacomplex
    private int surfaceY = 64;
    private BlockPos ugOrigin = BlockPos.ZERO;    // Underground floor anchor
    private AABB sectorBounds = new AABB(0, 0, 0, 0, 0, 0);
    private boolean hasBounds = false;

    private BlockPos craterCenter = BlockPos.ZERO;
    private BlockPos craterVaultPos = BlockPos.ZERO;
    private BlockPos surfaceSpawn = BlockPos.ZERO;
    private BlockPos surfaceExitPos = BlockPos.ZERO;
    private BlockPos coreT5Pos = BlockPos.ZERO;
    private BlockPos galleryGatePos = BlockPos.ZERO;
    private BlockPos deconGatePos = BlockPos.ZERO;
    private BlockPos deconControllerPos = BlockPos.ZERO;
    private BlockPos surfaceGatePos = BlockPos.ZERO;
    private BlockPos liftBottomAnchor = BlockPos.ZERO;
    private BlockPos liftTopAnchor = BlockPos.ZERO;
    private BlockPos liftHatchPos = BlockPos.ZERO;
    private BlockPos liftEntryBarrierAnchor = BlockPos.ZERO;
    private BlockPos decoyBeaconPos = BlockPos.ZERO;
    private BlockPos seedZeroPedestalPos = BlockPos.ZERO;
    private BlockPos lockerRoomPos = BlockPos.ZERO;

    private final Map<Checkpoint, BlockPos> checkpointPositions = new EnumMap<>(Checkpoint.class);
    private final List<BlockPos> galleryGlassPositions = new ArrayList<>();
    private final List<BlockPos> deconWeldBoltPositions = new ArrayList<>();
    private final Set<BlockPos> cutWeldBolts = new HashSet<>();
    private final List<BlockPos> deconCeilingLampPositions = new ArrayList<>();
    private final List<BlockPos> strobePositions = new ArrayList<>();
    private final List<BlockPos> guardMarkerPositions = new ArrayList<>();
    private final List<BlockPos> westSporeSpawnPoints = new ArrayList<>();
    private final List<BlockPos> eastGuardSpawnPoints = new ArrayList<>();
    private final List<BlockPos> cryoPodPositions = new ArrayList<>();
    private final List<BlockPos> lockerPositions = new ArrayList<>();

    private final Set<Long> drainedChunks = new HashSet<>();
    private final Set<Long> preClearedChunks = new HashSet<>();

    // Chunk-keyed build & ruin queues (survive restarts; drain only in loaded chunks!)
    private final Map<Long, Deque<ChunkBlockEdit>> pendingBuildChunks = new HashMap<>();
    private int buildTotalCount = 0;
    private int buildDoneCount = 0;
    private transient float prepProgress = 0.0F;
    private final Map<Long, Deque<ChunkBlockEdit>> pendingRuinChunks = new HashMap<>();
    private int ruinTotalCount = 0;
    private int ruinDoneCount = 0;

    private final Set<UUID> readyPlayers = new HashSet<>();
    private final Map<UUID, String> playerCallsigns = new HashMap<>();
    private boolean lobbyCompleted = false;
    private final Set<UUID> wokenPlayers = new HashSet<>();
    private final Map<UUID, Role> claimedKits = new HashMap<>();
    private final Set<UUID> seedZeroGranted = new HashSet<>();
    private final Set<UUID> coreT0Granted = new HashSet<>();
    private final Set<UUID> participants = new HashSet<>();
    private final Set<UUID> wearingCryoSuit = new HashSet<>();
    private final Set<UUID> carryingBackCase = new HashSet<>();

    @Nullable
    private UUID hostUuid = null;
    private int lobbyTicks = 0;
    private int wakeupTicks = 0;
    private int briefingTicks = 0;

    private int meltdownDurationTicks = DEFAULT_MELTDOWN_TICKS;
    private int meltdownTicksRemaining = DEFAULT_MELTDOWN_TICKS;
    private boolean breachAlertSent = false;
    private boolean galleryTriggered = false;
    private int galleryBeatTimer = -1;
    private boolean galleryGlassCracked = false;
    private boolean galleryGateSlammed = false;
    private boolean deconTriggered = false;
    private int deconLightWaveTicks = 0;
    private boolean deconHacked = false;
    private boolean deconBypassActive = false;
    private int deconBypassTicks = 0;
    private boolean deconUnlocked = false;
    private boolean liftTriggered = false;
    private int liftSequenceTicks = 0;
    private boolean liftWarped = false;
    private boolean liftWarningSent = false;
    private boolean surfaceLocked = false;
    private boolean final10sSent = false;
    private boolean detonationTriggered = false;
    private int whiteoutDelayTicks = -1;
    private boolean craterShellStarted = false;
    private boolean craterShellFinished = false;
    private boolean partnerDisconnected = false;
    // V23 Tiered surface pacing (0=SILENT, 1=GALLERY_TEASE, 2=FULL_BATTLE)
    private int surfaceStage = 0;
    private boolean surfaceBattleSpawned = false;
    private int surfaceGuardsSpawnedCount = 0;
    // V25 One-time milestone radio reaction flags
    private boolean milestoneFirstT3 = false;
    private boolean milestoneReturnCrater = false;
    private boolean milestoneLostCities = false;
    private boolean milestoneSite02 = false;

    public static PrologueSavedData get(ServerLevel level) {
        ServerLevel storageLevel = level.getServer().overworld();
        return (storageLevel != null ? storageLevel : level).getDataStorage().computeIfAbsent(FACTORY, DATA_NAME);
    }

    // -------------------------------------------------------------------------
    // Clean static cross-module hooks (SporeBridgeCompat, ThermalCutterItem, NexusPdaItem)
    // -------------------------------------------------------------------------

    public static boolean isStartChoicePending(ServerLevel level) {
        return level != null && get(level).startChoicePending;
    }

    public static boolean isPdaAiDormant(ServerLevel level) {
        if (level == null) return false;
        PrologueSavedData data = get(level);
        return data.prologueChosen && !data.pdaAiTransferred;
    }

    public static boolean isPrologueActive(ServerLevel level) {
        return level != null && get(level).isActiveRun();
    }

    public static boolean isMeltdownActive(ServerLevel level) {
        return level != null && get(level).state == State.MELTDOWN;
    }

    public static boolean isInsideSector01(ServerLevel level, BlockPos pos) {
        return level != null && pos != null && get(level).containsPos(level, pos);
    }

    public static boolean isInsideSector01(ServerLevel level, AABB box) {
        if (level == null || box == null) return false;
        PrologueSavedData data = get(level);
        return data.hasBounds
                && level.dimension().location().equals(data.dimensionId)
                && data.sectorBounds.intersects(box);
    }

    public static boolean isInsideActiveSector01(ServerLevel level, BlockPos pos) {
        if (level == null || pos == null) return false;
        PrologueSavedData data = get(level);
        return data.isActiveRun() && data.containsPos(level, pos);
    }

    @Nullable
    public static AABB getActiveSector01Bounds(ServerLevel level) {
        if (level == null) return null;
        PrologueSavedData data = get(level);
        if (!data.isActiveRun() || !data.hasBounds) return null;
        if (!level.dimension().location().equals(data.dimensionId)) return null;
        return data.sectorBounds;
    }

    @Nullable
    public static BlockPos getCraterVaultPos(ServerLevel level) {
        if (level == null) return null;
        PrologueSavedData data = get(level);
        if (!data.structurePlaced || data.craterVaultPos.equals(BlockPos.ZERO)) return null;
        return data.craterVaultPos;
    }

    @Nullable
    public static BlockPos getSurfaceCorePos(ServerLevel level) {
        if (level == null) return null;
        PrologueSavedData data = get(level);
        if (!data.structurePlaced || data.coreT5Pos.equals(BlockPos.ZERO)) return null;
        return data.coreT5Pos;
    }

    public static int getSurfaceDefenseY(ServerLevel level) {
        if (level == null) return 64;
        return get(level).surfaceY;
    }

    public static int getSurfaceStage(ServerLevel level) {
        if (level == null) return 0;
        return get(level).surfaceStage;
    }

    public static boolean isWeldedBolt(ServerLevel level, BlockPos pos) {
        if (level == null || pos == null) return false;
        PrologueSavedData data = get(level);
        return data.isActiveRun()
                && level.dimension().location().equals(data.dimensionId)
                && data.deconWeldBoltPositions.contains(pos)
                && !data.cutWeldBolts.contains(pos);
    }

    public static boolean handleThermalCutterUse(ServerLevel level, ServerPlayer player, BlockPos pos) {
        return PrologueEvents.tryCutWeldBolt(level, player, pos);
    }

    public static String normalizeCallsignKey(String raw) {
        if (raw == null || raw.isBlank()) return "specialist";
        String low = raw.trim().toLowerCase(Locale.ROOT);
        if (low.contains("kaito") || low.contains("\u043a\u0430\u0439\u0442\u043e")) return "kaito";
        if (low.contains("nikita") || low.contains("\u043d\u0438\u043a\u0438\u0442")) return "nikita";
        return "specialist";
    }

    // -------------------------------------------------------------------------
    // Chunk-keyed Build / Ruin Edit Queues
    // -------------------------------------------------------------------------

    public void enqueueChunkBuild(BlockPos pos, BlockState state) {
        long ck = ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
        pendingBuildChunks.computeIfAbsent(ck, k -> new ArrayDeque<>()).addLast(new ChunkBlockEdit(pos.immutable(), state));
        buildTotalCount++;
    }

    public void enqueueChunkRuin(BlockPos pos, BlockState state) {
        long ck = ChunkPos.asLong(pos.getX() >> 4, pos.getZ() >> 4);
        pendingRuinChunks.computeIfAbsent(ck, k -> new ArrayDeque<>()).addLast(new ChunkBlockEdit(pos.immutable(), state));
        ruinTotalCount++;
    }

    public boolean hasPendingBuild() { return !pendingBuildChunks.isEmpty(); }
    public boolean hasPendingRuin() { return !pendingRuinChunks.isEmpty(); }
    public boolean hasPendingBuildInChunk(long chunkKey) { return pendingBuildChunks.containsKey(chunkKey); }
    public boolean hasPendingRuinInChunk(long chunkKey) { return pendingRuinChunks.containsKey(chunkKey); }

    public int drainBuildChunk(ServerLevel sl, long chunkKey, int maxBudget, int flags) {
        Deque<ChunkBlockEdit> q = pendingBuildChunks.get(chunkKey);
        if (q == null || q.isEmpty()) {
            pendingBuildChunks.remove(chunkKey);
            return 0;
        }
        // V28.1 P0 #3: Wipe foreign Lost Cities sky + ground-floor blocks BEFORE placing Site-01 blocks!
        preClearLostCitiesInChunk(sl, chunkKey);
        int placed = 0;
        while (!q.isEmpty() && placed < maxBudget) {
            ChunkBlockEdit edit = q.pollFirst();
            if (edit != null && !sl.isOutsideBuildHeight(edit.pos())) {
                if (sl.getBlockEntity(edit.pos()) != null) {
                    sl.removeBlockEntity(edit.pos());
                }
                sl.setBlock(edit.pos(), edit.state(), flags);
            }
            buildDoneCount++;
            placed++;
        }
        if (q.isEmpty()) {
            pendingBuildChunks.remove(chunkKey);
            drainFluidsAndCanopyInChunk(sl, chunkKey);
        }
        if (placed > 0) setDirty();
        return placed;
    }

    /**
     * V28.1 P0 #3: One-time pre-clear of foreign Lost Cities skyscrapers & ground-floor concrete
     * stumps inside Site-01 (bx0-3..bx1+3, bz0-3..bz1+3, surfaceY+1..surfaceY+72) executed
     * BEFORE Site-01's queued blocks are placed in the chunk, eliminating both stumps and slicing!
     */
    private void preClearLostCitiesInChunk(ServerLevel sl, long chunkKey) {
        if (!hasBounds || !sl.dimension().location().equals(dimensionId)) return;
        if (!preClearedChunks.add(chunkKey)) return;
        int cx = ChunkPos.getX(chunkKey);
        int cz = ChunkPos.getZ(chunkKey);
        if (!sl.hasChunk(cx, cz)) {
            preClearedChunks.remove(chunkKey);
            return;
        }
        int bx0 = origin.getX();
        int bz0 = origin.getZ();
        int bx1 = bx0 + 127;
        int bz1 = bz0 + 127;
        int xStart = Math.max(cx << 4, bx0 - 3);
        int xEnd = Math.min((cx << 4) + 15, bx1 + 3);
        int zStart = Math.max(cz << 4, bz0 - 3);
        int zEnd = Math.min((cz << 4) + 15, bz1 + 3);
        if (xStart > xEnd || zStart > zEnd) return;

        int surfTopY = Math.min(sl.getMaxBuildHeight() - 1, surfaceY + 72);
        BlockState air = Blocks.AIR.defaultBlockState();
        BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
        int flags = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
        boolean changed = false;

        for (int x = xStart; x <= xEnd; x++) {
            for (int z = zStart; z <= zEnd; z++) {
                for (int y = surfaceY + 1; y <= surfTopY; y++) {
                    mp.set(x, y, z);
                    BlockState st = sl.getBlockState(mp);
                    if (st.isAir() || st.is(Blocks.BEDROCK)) continue;
                    ResourceLocation key = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(st.getBlock());
                    if (key != null && "basenexus".equals(key.getNamespace())) continue;
                    if (sl.getBlockEntity(mp) != null) sl.removeBlockEntity(mp);
                    sl.setBlock(mp, air, flags);
                    changed = true;
                }
            }
        }
        if (changed) setDirty();
    }

    /**
     * Sweeps a finished chunk intersecting Site-01 bounds:
     * - Underground (ugY-2..surfaceY-1): removes ALL fluids/waterlogged states and seals outer fluid edges.
     * - Above surface (surfaceY+1..surfaceY+26): wipes ALL trees/leaves/logs/grass/snow/fluids on courtyard.
     */
    public void drainFluidsAndCanopyInChunk(ServerLevel sl, long chunkKey) {
        if (!hasBounds || !sl.dimension().location().equals(dimensionId)) return;
        if (!drainedChunks.add(chunkKey)) return;
        int cx = ChunkPos.getX(chunkKey);
        int cz = ChunkPos.getZ(chunkKey);
        if (!sl.hasChunk(cx, cz)) {
            drainedChunks.remove(chunkKey);
            return;
        }
        int xStart = Math.max(cx << 4, (int) Math.floor(sectorBounds.minX));
        int xEnd = Math.min((cx << 4) + 15, (int) Math.ceil(sectorBounds.maxX));
        int zStart = Math.max(cz << 4, (int) Math.floor(sectorBounds.minZ));
        int zEnd = Math.min((cz << 4) + 15, (int) Math.ceil(sectorBounds.maxZ));
        if (xStart > xEnd || zStart > zEnd) return;

        int ugMinY = Math.max(sl.getMinBuildHeight(), ugOrigin.getY() - 2);
        int surfTopY = Math.min(sl.getMaxBuildHeight() - 1, surfaceY + 72);
        int bx0 = origin.getX();
        int bz0 = origin.getZ();
        int bx1 = bx0 + 127;
        int bz1 = bz0 + 127;
        BlockState air = Blocks.AIR.defaultBlockState();
        BlockState seal = Blocks.DEEPSLATE_BRICKS.defaultBlockState();
        BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
        int flags = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;

        for (int x = xStart; x <= xEnd; x++) {
            boolean outerX = x <= bx0 + 1 || x >= bx1 - 1;
            int lx = x - bx0;
            for (int z = zStart; z <= zEnd; z++) {
                boolean outer = outerX || z <= bz0 + 1 || z >= bz1 - 1;
                int lz = z - bz0;
                // Underground fluid wipe & watertight perimeter seal
                for (int y = ugMinY; y < surfaceY; y++) {
                    mp.set(x, y, z);
                    BlockState st = sl.getBlockState(mp);
                    if (st.isAir()) continue;
                    if (!st.getFluidState().isEmpty()) {
                        if (st.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED)
                                && st.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED)) {
                            sl.setBlock(mp, st.setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED, false), flags);
                        } else {
                            if (sl.getBlockEntity(mp) != null) sl.removeBlockEntity(mp);
                            sl.setBlock(mp, outer ? seal : air, flags);
                        }
                    } else if (st.is(Blocks.KELP) || st.is(Blocks.KELP_PLANT) || st.is(Blocks.SEAGRASS) || st.is(Blocks.TALL_SEAGRASS)) {
                        sl.setBlock(mp, air, flags);
                    }
                }
                // Safe post-build cleanup: foliage, snow, fluids & stray spawners (never slices Site-01's own tall vanilla blocks!)
                if (x >= bx0 - 3 && x <= bx1 + 3 && z >= bz0 - 3 && z <= bz1 + 3) {
                    int safeTopY = Math.min(sl.getMaxBuildHeight() - 1, surfaceY + 26);
                    for (int y = surfaceY + 1; y <= safeTopY; y++) {
                        mp.set(x, y, z);
                        BlockState st = sl.getBlockState(mp);
                        if (st.isAir() || st.is(Blocks.BEDROCK)) continue;
                        ResourceLocation key = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(st.getBlock());
                        if (key != null && "basenexus".equals(key.getNamespace())) continue;
                        if (isWipeableSurfaceClutter(st) || st.is(Blocks.SPAWNER)) {
                            if (sl.getBlockEntity(mp) != null) sl.removeBlockEntity(mp);
                            sl.setBlock(mp, air, flags);
                        }
                    }
                }
            }
        }
    }

    public void drainLoadedWaterAndCanopy(ServerLevel sl) {
        if (!hasBounds || !sl.dimension().location().equals(dimensionId)) return;
        int minCx = ((int) Math.floor(sectorBounds.minX)) >> 4;
        int maxCx = ((int) Math.ceil(sectorBounds.maxX)) >> 4;
        int minCz = ((int) Math.floor(sectorBounds.minZ)) >> 4;
        int maxCz = ((int) Math.ceil(sectorBounds.maxZ)) >> 4;
        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                if (sl.hasChunk(cx, cz)) {
                    drainFluidsAndCanopyInChunk(sl, ChunkPos.asLong(cx, cz));
                }
            }
        }
    }

    private static boolean isWipeableSurfaceClutter(BlockState st) {
        if (!st.getFluidState().isEmpty()) return true;
        if (st.is(net.minecraft.tags.BlockTags.LOGS)
                || st.is(net.minecraft.tags.BlockTags.LEAVES)
                || st.is(net.minecraft.tags.BlockTags.SAPLINGS)
                || st.is(net.minecraft.tags.BlockTags.FLOWERS)
                || st.is(net.minecraft.tags.BlockTags.REPLACEABLE_BY_TREES)) {
            return true;
        }
        return st.is(Blocks.SHORT_GRASS) || st.is(Blocks.TALL_GRASS)
                || st.is(Blocks.FERN) || st.is(Blocks.LARGE_FERN)
                || st.is(Blocks.VINE) || st.is(Blocks.DEAD_BUSH)
                || st.is(Blocks.SNOW) || st.is(Blocks.SNOW_BLOCK) || st.is(Blocks.POWDER_SNOW)
                || st.is(Blocks.ICE) || st.is(Blocks.PACKED_ICE) || st.is(Blocks.BLUE_ICE)
                || st.is(Blocks.BAMBOO) || st.is(Blocks.SUGAR_CANE) || st.is(Blocks.CACTUS)
                || st.is(Blocks.LILY_PAD) || st.is(Blocks.SWEET_BERRY_BUSH)
                || st.is(Blocks.BROWN_MUSHROOM) || st.is(Blocks.RED_MUSHROOM)
                || st.is(Blocks.BROWN_MUSHROOM_BLOCK) || st.is(Blocks.RED_MUSHROOM_BLOCK)
                || st.is(Blocks.MUSHROOM_STEM) || st.is(Blocks.MOSS_CARPET)
                || st.is(Blocks.KELP) || st.is(Blocks.KELP_PLANT)
                || st.is(Blocks.SEAGRASS) || st.is(Blocks.TALL_SEAGRASS);
    }

    public int drainRuinChunk(ServerLevel sl, long chunkKey, int maxBudget, int flags) {
        Deque<ChunkBlockEdit> q = pendingRuinChunks.get(chunkKey);
        if (q == null || q.isEmpty()) {
            pendingRuinChunks.remove(chunkKey);
            return 0;
        }
        int placed = 0;
        while (!q.isEmpty() && placed < maxBudget) {
            ChunkBlockEdit edit = q.pollFirst();
            if (edit != null && !sl.isOutsideBuildHeight(edit.pos())) {
                if (sl.getBlockEntity(edit.pos()) != null) {
                    sl.removeBlockEntity(edit.pos());
                }
                sl.setBlock(edit.pos(), edit.state(), flags);
            }
            ruinDoneCount++;
            placed++;
        }
        if (q.isEmpty()) {
            pendingRuinChunks.remove(chunkKey);
        }
        if (placed > 0) setDirty();
        return placed;
    }

    public int drainLoadedBuilds(ServerLevel sl, int maxBudget, int flags) {
        if (pendingBuildChunks.isEmpty()) return 0;
        int placed = 0;
        List<Long> keys = new ArrayList<>(pendingBuildChunks.keySet());
        for (Long ck : keys) {
            if (placed >= maxBudget) break;
            int cx = ChunkPos.getX(ck);
            int cz = ChunkPos.getZ(ck);
            if (!sl.hasChunk(cx, cz)) continue;
            placed += drainBuildChunk(sl, ck, maxBudget - placed, flags);
        }
        return placed;
    }

    public int drainLoadedRuins(ServerLevel sl, int maxBudget, int flags) {
        if (pendingRuinChunks.isEmpty()) return 0;
        int placed = 0;
        List<Long> keys = new ArrayList<>(pendingRuinChunks.keySet());
        for (Long ck : keys) {
            if (placed >= maxBudget) break;
            int cx = ChunkPos.getX(ck);
            int cz = ChunkPos.getZ(ck);
            if (!sl.hasChunk(cx, cz)) continue;
            placed += drainRuinChunk(sl, ck, maxBudget - placed, flags);
        }
        return placed;
    }

    public void setPrepProgress(float progress) {
        this.prepProgress = Mth.clamp(progress, 0.0F, 0.25F);
    }

    public void clearPendingQueues() {
        pendingBuildChunks.clear();
        buildTotalCount = 0;
        buildDoneCount = 0;
        prepProgress = 0.0F;
        pendingRuinChunks.clear();
        ruinTotalCount = 0;
        ruinDoneCount = 0;
        drainedChunks.clear();
        preClearedChunks.clear();
        setDirty();
    }

    public float getBuildProgress() {
        if (buildTotalCount <= 0) {
            return state == State.GENERATING ? Mth.clamp(prepProgress, 0.0F, 0.99F) : 1.0F;
        }
        if (pendingBuildChunks.isEmpty()) return 1.0F;
        float base = Math.max(0.0F, prepProgress);
        float frac = Mth.clamp(buildDoneCount / (float) buildTotalCount, 0.0F, 1.0F);
        return Mth.clamp(base + frac * (0.99F - base), base, 0.99F);
    }

    public float getRuinProgress() {
        if (ruinTotalCount <= 0) return 1.0F;
        if (pendingRuinChunks.isEmpty()) return 1.0F;
        return Mth.clamp(ruinDoneCount / (float) ruinTotalCount, 0.0F, 0.99F);
    }

    // -------------------------------------------------------------------------
    // Helper accessors
    // -------------------------------------------------------------------------

    public boolean isActiveRun() {
        return state == State.GENERATING || state == State.LOBBY || state == State.WAKEUP || state == State.BRIEFING || state == State.MELTDOWN;
    }

    public boolean containsPos(ServerLevel level, BlockPos pos) {
        return hasBounds
                && level.dimension().location().equals(dimensionId)
                && sectorBounds.contains(pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D);
    }

    public void resetRunPreservingChoice() {
        state = State.IDLE;
        checkpoint = Checkpoint.CRYO;
        structurePlaced = false;
        hasBounds = false;
        origin = BlockPos.ZERO;
        ugOrigin = BlockPos.ZERO;
        sectorBounds = new AABB(0, 0, 0, 0, 0, 0);
        craterCenter = BlockPos.ZERO;
        craterVaultPos = BlockPos.ZERO;
        surfaceSpawn = BlockPos.ZERO;
        surfaceExitPos = BlockPos.ZERO;
        coreT5Pos = BlockPos.ZERO;
        galleryGatePos = BlockPos.ZERO;
        deconGatePos = BlockPos.ZERO;
        deconControllerPos = BlockPos.ZERO;
        surfaceGatePos = BlockPos.ZERO;
        liftBottomAnchor = BlockPos.ZERO;
        liftTopAnchor = BlockPos.ZERO;
        liftHatchPos = BlockPos.ZERO;
        liftEntryBarrierAnchor = BlockPos.ZERO;
        decoyBeaconPos = BlockPos.ZERO;
        seedZeroPedestalPos = BlockPos.ZERO;
        lockerRoomPos = BlockPos.ZERO;
        checkpointPositions.clear();
        galleryGlassPositions.clear();
        deconWeldBoltPositions.clear();
        cutWeldBolts.clear();
        deconCeilingLampPositions.clear();
        strobePositions.clear();
        guardMarkerPositions.clear();
        westSporeSpawnPoints.clear();
        eastGuardSpawnPoints.clear();
        cryoPodPositions.clear();
        lockerPositions.clear();
        pendingBuildChunks.clear();
        buildTotalCount = 0;
        buildDoneCount = 0;
        prepProgress = 0.0F;
        pendingRuinChunks.clear();
        ruinTotalCount = 0;
        ruinDoneCount = 0;
        drainedChunks.clear();
        preClearedChunks.clear();
        readyPlayers.clear();
        lobbyCompleted = false;
        wokenPlayers.clear();
        claimedKits.clear();
        seedZeroGranted.clear();
        coreT0Granted.clear();
        participants.clear();
        wearingCryoSuit.clear();
        carryingBackCase.clear();
        hostUuid = null;
        lobbyTicks = 0;
        wakeupTicks = 0;
        briefingTicks = 0;
        meltdownDurationTicks = DEFAULT_MELTDOWN_TICKS;
        meltdownTicksRemaining = DEFAULT_MELTDOWN_TICKS;
        breachAlertSent = false;
        galleryTriggered = false;
        galleryBeatTimer = -1;
        galleryGlassCracked = false;
        galleryGateSlammed = false;
        deconTriggered = false;
        deconLightWaveTicks = 0;
        deconHacked = false;
        deconBypassActive = false;
        deconBypassTicks = 0;
        deconUnlocked = false;
        liftTriggered = false;
        liftSequenceTicks = 0;
        liftWarped = false;
        liftWarningSent = false;
        surfaceLocked = false;
        final10sSent = false;
        detonationTriggered = false;
        whiteoutDelayTicks = -1;
        craterShellStarted = false;
        craterShellFinished = false;
        partnerDisconnected = false;
        casePickedUp = false;
        surfaceStage = 0;
        surfaceBattleSpawned = false;
        surfaceGuardsSpawnedCount = 0;
        setDirty();
    }

    public void resetAll() {
        resetRunPreservingChoice();
        playerCallsigns.clear();
        startChoicePending = true;
        prologueChosen = false;
        pdaAiTransferred = false;
        setDirty();
    }

    public boolean isStartChoicePending() { return startChoicePending; }
    public void setStartChoicePending(boolean pending) { this.startChoicePending = pending; setDirty(); }

    public boolean isPrologueChosen() { return prologueChosen; }
    public void setPrologueChosen(boolean chosen) { this.prologueChosen = chosen; setDirty(); }

    public boolean isCoopMode() { return coopMode; }
    public void setCoopMode(boolean coop) { this.coopMode = coop; setDirty(); }

    public String getCallsignKey() { return callsignKey; }
    public String getCallsignDisplay() { return callsignDisplay; }
    public void setCallsign(String rawDisplay) {
        this.callsignDisplay = rawDisplay == null ? "" : rawDisplay.trim();
        this.callsignKey = normalizeCallsignKey(this.callsignDisplay);
        setDirty();
    }

    public void setPlayerCallsign(UUID uuid, String rawCallsign) {
        if (uuid == null) return;
        String key = normalizeCallsignKey(rawCallsign);
        String prev = playerCallsigns.put(uuid, key);
        if (!key.equals(prev)) {
            setDirty();
        }
    }

    public String getPlayerCallsign(UUID uuid, @Nullable String playerNameFallback) {
        if (uuid != null) {
            String stored = playerCallsigns.get(uuid);
            if (stored != null && !stored.isBlank()) {
                return stored;
            }
        }
        return normalizeCallsignKey(playerNameFallback);
    }

    public boolean hasPlayerCallsign(UUID uuid) {
        return uuid != null && playerCallsigns.containsKey(uuid);
    }

    public Map<UUID, String> getPlayerCallsigns() {
        return playerCallsigns;
    }

    public String resolveSquadCallsignKey(List<ServerPlayer> players) {
        if (players == null || players.isEmpty()) return "specialists";
        if (players.size() == 1) {
            ServerPlayer sp = players.get(0);
            return getPlayerCallsign(sp.getUUID(), sp.getGameProfile().getName());
        }
        boolean hasKaito = false;
        boolean hasNikita = false;
        for (ServerPlayer sp : players) {
            String k = getPlayerCallsign(sp.getUUID(), sp.getGameProfile().getName());
            if ("kaito".equals(k)) hasKaito = true;
            else if ("nikita".equals(k)) hasNikita = true;
        }
        if (hasKaito && hasNikita) return "kaito_nikita";
        return "specialists";
    }

    public boolean isLobbyCompleted() { return lobbyCompleted; }
    public void setLobbyCompleted(boolean completed) { this.lobbyCompleted = completed; setDirty(); }

    public boolean isPdaAiTransferred() { return pdaAiTransferred; }
    public void setPdaAiTransferred(boolean transferred) { this.pdaAiTransferred = transferred; setDirty(); }

    public boolean isCasePickedUp() { return casePickedUp; }
    public void setCasePickedUp(boolean picked) { this.casePickedUp = picked; setDirty(); }

    public State getState() { return state; }
    public void setState(State state) { this.state = state; setDirty(); }

    public Checkpoint getCheckpoint() { return checkpoint; }
    public void advanceCheckpoint(Checkpoint next) {
        if (next != null && next.order() > this.checkpoint.order()) {
            this.checkpoint = next;
            setDirty();
        }
    }
    public void setCheckpointDirect(Checkpoint cp) { this.checkpoint = cp; setDirty(); }

    public ResourceLocation getDimensionId() { return dimensionId; }
    public void setDimensionId(ResourceLocation id) { this.dimensionId = id; setDirty(); }

    public boolean isStructurePlaced() { return structurePlaced; }
    public void setStructurePlaced(boolean placed) { this.structurePlaced = placed; setDirty(); }

    public BlockPos getOrigin() { return origin; }
    public void setOrigin(BlockPos origin) { this.origin = origin.immutable(); setDirty(); }

    public int getSurfaceY() { return surfaceY; }
    public void setSurfaceY(int surfaceY) { this.surfaceY = surfaceY; setDirty(); }

    public BlockPos getUgOrigin() { return ugOrigin; }
    public void setUgOrigin(BlockPos ugOrigin) { this.ugOrigin = ugOrigin.immutable(); setDirty(); }

    public AABB getSectorBounds() { return sectorBounds; }
    public boolean hasBounds() { return hasBounds; }
    public void setSectorBounds(AABB bounds) {
        this.sectorBounds = bounds;
        this.hasBounds = true;
        setDirty();
    }

    public BlockPos getCraterCenter() { return craterCenter; }
    public void setCraterCenter(BlockPos pos) { this.craterCenter = pos.immutable(); setDirty(); }

    public BlockPos getCraterVaultPos() { return craterVaultPos; }
    public void setCraterVaultPos(BlockPos pos) { this.craterVaultPos = pos.immutable(); setDirty(); }

    public BlockPos getSurfaceSpawn() { return surfaceSpawn; }
    public void setSurfaceSpawn(BlockPos pos) { this.surfaceSpawn = pos.immutable(); setDirty(); }

    public BlockPos getSurfaceExitPos() { return surfaceExitPos; }
    public void setSurfaceExitPos(BlockPos pos) { this.surfaceExitPos = pos.immutable(); setDirty(); }

    public BlockPos getCoreT5Pos() { return coreT5Pos; }
    public void setCoreT5Pos(BlockPos pos) { this.coreT5Pos = pos.immutable(); setDirty(); }

    public BlockPos getGalleryGatePos() { return galleryGatePos; }
    public void setGalleryGatePos(BlockPos pos) { this.galleryGatePos = pos.immutable(); setDirty(); }

    public BlockPos getDeconGatePos() { return deconGatePos; }
    public void setDeconGatePos(BlockPos pos) { this.deconGatePos = pos.immutable(); setDirty(); }

    public BlockPos getDeconControllerPos() { return deconControllerPos; }
    public void setDeconControllerPos(BlockPos pos) { this.deconControllerPos = pos.immutable(); setDirty(); }

    public BlockPos getSurfaceGatePos() { return surfaceGatePos; }
    public void setSurfaceGatePos(BlockPos pos) { this.surfaceGatePos = pos.immutable(); setDirty(); }

    public BlockPos getLiftBottomAnchor() { return liftBottomAnchor; }
    public void setLiftBottomAnchor(BlockPos pos) { this.liftBottomAnchor = pos.immutable(); setDirty(); }

    public BlockPos getLiftTopAnchor() { return liftTopAnchor; }
    public void setLiftTopAnchor(BlockPos pos) { this.liftTopAnchor = pos.immutable(); setDirty(); }

    public BlockPos getLiftHatchPos() { return liftHatchPos; }
    public void setLiftHatchPos(BlockPos pos) { this.liftHatchPos = pos.immutable(); setDirty(); }

    public BlockPos getLiftEntryBarrierAnchor() { return liftEntryBarrierAnchor; }
    public void setLiftEntryBarrierAnchor(BlockPos pos) { this.liftEntryBarrierAnchor = pos.immutable(); setDirty(); }

    public BlockPos getDecoyBeaconPos() { return decoyBeaconPos; }
    public void setDecoyBeaconPos(BlockPos pos) { this.decoyBeaconPos = pos.immutable(); setDirty(); }

    public BlockPos getSeedZeroPedestalPos() { return seedZeroPedestalPos; }
    public void setSeedZeroPedestalPos(BlockPos pos) { this.seedZeroPedestalPos = pos.immutable(); setDirty(); }

    public BlockPos getLockerRoomPos() { return lockerRoomPos; }
    public void setLockerRoomPos(BlockPos pos) { this.lockerRoomPos = pos.immutable(); setDirty(); }

    public void setCheckpointPos(Checkpoint cp, BlockPos pos) {
        checkpointPositions.put(cp, pos.immutable());
        setDirty();
    }

    public BlockPos getCheckpointPos(Checkpoint cp) {
        BlockPos p = checkpointPositions.get(cp);
        if (p != null && !p.equals(BlockPos.ZERO)) return p;
        return !ugOrigin.equals(BlockPos.ZERO) ? ugOrigin.offset(32, 1, 48) : origin.offset(0, 1, 1);
    }

    public List<BlockPos> getGalleryGlassPositions() { return galleryGlassPositions; }
    public List<BlockPos> getDeconWeldBoltPositions() { return deconWeldBoltPositions; }
    public Set<BlockPos> getCutWeldBolts() { return cutWeldBolts; }
    public int getDeconBoltsCutCount() { return cutWeldBolts.size(); }
    public List<BlockPos> getDeconCeilingLampPositions() { return deconCeilingLampPositions; }
    public List<BlockPos> getStrobePositions() { return strobePositions; }
    public List<BlockPos> getGuardMarkerPositions() { return guardMarkerPositions; }
    public List<BlockPos> getWestSporeSpawnPoints() { return westSporeSpawnPoints; }
    public List<BlockPos> getEastGuardSpawnPoints() { return eastGuardSpawnPoints; }
    public List<BlockPos> getCryoPodPositions() { return cryoPodPositions; }
    public List<BlockPos> getLockerPositions() { return lockerPositions; }

    public Set<UUID> getReadyPlayers() { return readyPlayers; }
    public Set<UUID> getWokenPlayers() { return wokenPlayers; }
    public Map<UUID, Role> getClaimedKits() { return claimedKits; }
    public Set<UUID> getSeedZeroGranted() { return seedZeroGranted; }
    public Set<UUID> getCoreT0Granted() { return coreT0Granted; }
    public Set<UUID> getParticipants() { return participants; }
    public Set<UUID> getWearingCryoSuit() { return wearingCryoSuit; }
    public Set<UUID> getCarryingBackCase() { return carryingBackCase; }

    public void setWearingCryoSuit(UUID uuid, boolean wearing) {
        boolean changed = wearing ? wearingCryoSuit.add(uuid) : wearingCryoSuit.remove(uuid);
        if (changed) setDirty();
    }
    public boolean isWearingCryoSuit(UUID uuid) { return wearingCryoSuit.contains(uuid); }

    public void setCarryingBackCase(UUID uuid, boolean carrying) {
        boolean changed = carrying ? carryingBackCase.add(uuid) : carryingBackCase.remove(uuid);
        if (changed) setDirty();
    }
    public boolean isCarryingBackCase(UUID uuid) { return carryingBackCase.contains(uuid); }

    public boolean markReady(UUID uuid, boolean ready) {
        boolean changed = ready ? readyPlayers.add(uuid) : readyPlayers.remove(uuid);
        if (changed) setDirty();
        return changed;
    }

    public boolean isReady(UUID uuid) { return readyPlayers.contains(uuid); }
    public void markWoken(UUID uuid) { if (wokenPlayers.add(uuid)) setDirty(); }
    public boolean hasWoken(UUID uuid) { return wokenPlayers.contains(uuid); }
    public void markKitClaimed(UUID uuid, Role role) { claimedKits.put(uuid, role); setDirty(); }
    public boolean hasClaimedKit(UUID uuid) { return claimedKits.containsKey(uuid); }
    @Nullable public Role getClaimedRole(UUID uuid) { return claimedKits.get(uuid); }
    public void markSeedZeroGranted(UUID uuid) { if (seedZeroGranted.add(uuid)) setDirty(); }
    public boolean hasSeedZeroGranted(UUID uuid) { return seedZeroGranted.contains(uuid); }
    public void markCoreT0Granted(UUID uuid) { if (coreT0Granted.add(uuid)) setDirty(); }
    public boolean hasCoreT0Granted(UUID uuid) { return coreT0Granted.contains(uuid); }
    public void addParticipant(UUID uuid) { if (participants.add(uuid)) setDirty(); }

    @Nullable public UUID getHostUuid() { return hostUuid; }
    public void setHostUuid(@Nullable UUID hostUuid) { this.hostUuid = hostUuid; setDirty(); }

    public int getLobbyTicks() { return lobbyTicks; }
    public void setLobbyTicks(int lobbyTicks) { this.lobbyTicks = lobbyTicks; }
    public int getWakeupTicks() { return wakeupTicks; }
    public void setWakeupTicks(int wakeupTicks) { this.wakeupTicks = wakeupTicks; }
    public int getBriefingTicks() { return briefingTicks; }
    public void setBriefingTicks(int briefingTicks) { this.briefingTicks = briefingTicks; }

    public int getMeltdownDurationTicks() { return meltdownDurationTicks; }
    public void setMeltdownDurationTicks(int ticks) {
        this.meltdownDurationTicks = Mth.clamp(ticks, MIN_MELTDOWN_TICKS, MAX_MELTDOWN_TICKS);
        this.meltdownTicksRemaining = this.meltdownDurationTicks;
        setDirty();
    }

    public int getMeltdownTicksRemaining() { return meltdownTicksRemaining; }
    public void setMeltdownTicksRemaining(int ticks) {
        this.meltdownTicksRemaining = Math.max(0, ticks);
        if (ticks % 20 == 0 || ticks <= 20) setDirty();
    }

    public boolean isBreachAlertSent() { return breachAlertSent; }
    public void setBreachAlertSent(boolean v) { this.breachAlertSent = v; setDirty(); }
    public boolean isGalleryTriggered() { return galleryTriggered; }
    public void setGalleryTriggered(boolean v) { this.galleryTriggered = v; setDirty(); }
    public int getGalleryBeatTimer() { return galleryBeatTimer; }
    public void setGalleryBeatTimer(int v) { this.galleryBeatTimer = v; }
    public boolean isGalleryGlassCracked() { return galleryGlassCracked; }
    public void setGalleryGlassCracked(boolean v) { this.galleryGlassCracked = v; setDirty(); }
    public boolean isGalleryGateSlammed() { return galleryGateSlammed; }
    public void setGalleryGateSlammed(boolean v) { this.galleryGateSlammed = v; setDirty(); }
    public boolean isDeconTriggered() { return deconTriggered; }
    public void setDeconTriggered(boolean v) { this.deconTriggered = v; setDirty(); }
    public int getDeconLightWaveTicks() { return deconLightWaveTicks; }
    public void setDeconLightWaveTicks(int v) { this.deconLightWaveTicks = v; }
    public boolean isDeconHacked() { return deconHacked; }
    public void setDeconHacked(boolean v) { this.deconHacked = v; setDirty(); }
    public boolean isDeconBypassActive() { return deconBypassActive; }
    public void setDeconBypassActive(boolean v) { this.deconBypassActive = v; setDirty(); }
    public int getDeconBypassTicks() { return deconBypassTicks; }
    public void setDeconBypassTicks(int v) {
        this.deconBypassTicks = v;
        if (v % 20 == 0 || v >= 240) setDirty();
    }
    public boolean isDeconUnlocked() { return deconUnlocked; }
    public void setDeconUnlocked(boolean v) { this.deconUnlocked = v; setDirty(); }
    public boolean isLiftTriggered() { return liftTriggered; }
    public void setLiftTriggered(boolean v) { this.liftTriggered = v; setDirty(); }
    public int getLiftSequenceTicks() { return liftSequenceTicks; }
    public void setLiftSequenceTicks(int v) { this.liftSequenceTicks = v; }
    public boolean isLiftWarped() { return liftWarped; }
    public void setLiftWarped(boolean v) { this.liftWarped = v; setDirty(); }
    public boolean isLiftWarningSent() { return liftWarningSent; }
    public void setLiftWarningSent(boolean v) { this.liftWarningSent = v; setDirty(); }
    public boolean isSurfaceLocked() { return surfaceLocked; }
    public void setSurfaceLocked(boolean v) { this.surfaceLocked = v; setDirty(); }
    public boolean isFinal10sSent() { return final10sSent; }
    public void setFinal10sSent(boolean v) { this.final10sSent = v; setDirty(); }
    public boolean isDetonationTriggered() { return detonationTriggered; }
    public void setDetonationTriggered(boolean v) { this.detonationTriggered = v; setDirty(); }
    public int getWhiteoutDelayTicks() { return whiteoutDelayTicks; }
    public void setWhiteoutDelayTicks(int v) { this.whiteoutDelayTicks = v; setDirty(); }
    public boolean isCraterShellStarted() { return craterShellStarted; }
    public void setCraterShellStarted(boolean v) { this.craterShellStarted = v; setDirty(); }
    public boolean isCraterShellFinished() { return craterShellFinished; }
    public void setCraterShellFinished(boolean v) { this.craterShellFinished = v; setDirty(); }
    public boolean isPartnerDisconnected() { return partnerDisconnected; }
    public void setPartnerDisconnected(boolean v) { this.partnerDisconnected = v; setDirty(); }

    public int getSurfaceStage() { return surfaceStage; }
    public void advanceSurfaceStage(int nextStage) {
        int clamped = Math.max(0, Math.min(2, nextStage));
        if (clamped > this.surfaceStage) {
            this.surfaceStage = clamped;
            setDirty();
        }
    }
    public boolean isSurfaceBattleSpawned() { return surfaceBattleSpawned; }
    public void setSurfaceBattleSpawned(boolean v) { this.surfaceBattleSpawned = v; setDirty(); }
    public int getSurfaceGuardsSpawnedCount() { return surfaceGuardsSpawnedCount; }
    public void setSurfaceGuardsSpawnedCount(int v) { this.surfaceGuardsSpawnedCount = Math.max(0, v); setDirty(); }

    public boolean markMilestoneFirstT3() { if (milestoneFirstT3) return false; milestoneFirstT3 = true; setDirty(); return true; }
    public boolean markMilestoneReturnCrater() { if (milestoneReturnCrater) return false; milestoneReturnCrater = true; setDirty(); return true; }
    public boolean markMilestoneLostCities() { if (milestoneLostCities) return false; milestoneLostCities = true; setDirty(); return true; }
    public boolean markMilestoneSite02() { if (milestoneSite02) return false; milestoneSite02 = true; setDirty(); return true; }

    public void markBoltCut(BlockPos pos) {
        if (cutWeldBolts.add(pos.immutable())) setDirty();
    }

    // -------------------------------------------------------------------------
    // NBT Serialization
    // -------------------------------------------------------------------------

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putBoolean("StartChoicePending", startChoicePending);
        tag.putBoolean("PrologueChosen", prologueChosen);
        tag.putBoolean("CoopMode", coopMode);
        tag.putString("CallsignKey", callsignKey);
        tag.putString("CallsignDisplay", callsignDisplay);
        tag.putBoolean("PdaAiTransferred", pdaAiTransferred);
        tag.putBoolean("CasePickedUp", casePickedUp);

        tag.putString("State", state.name());
        tag.putString("Checkpoint", checkpoint.name());
        tag.putString("Dim", dimensionId.toString());
        tag.putBoolean("Placed", structurePlaced);
        tag.putLong("Origin", origin.asLong());
        tag.putInt("SurfaceY", surfaceY);
        tag.putLong("UgOrigin", ugOrigin.asLong());
        tag.putBoolean("HasBounds", hasBounds);
        if (hasBounds) {
            tag.putDouble("MinX", sectorBounds.minX);
            tag.putDouble("MinY", sectorBounds.minY);
            tag.putDouble("MinZ", sectorBounds.minZ);
            tag.putDouble("MaxX", sectorBounds.maxX);
            tag.putDouble("MaxY", sectorBounds.maxY);
            tag.putDouble("MaxZ", sectorBounds.maxZ);
        }
        tag.putLong("CraterCenter", craterCenter.asLong());
        tag.putLong("CraterVault", craterVaultPos.asLong());
        tag.putLong("SurfaceSpawn", surfaceSpawn.asLong());
        tag.putLong("SurfaceExit", surfaceExitPos.asLong());
        tag.putLong("CoreT5", coreT5Pos.asLong());
        tag.putLong("GalleryGate", galleryGatePos.asLong());
        tag.putLong("DeconGate", deconGatePos.asLong());
        tag.putLong("DeconCtrl", deconControllerPos.asLong());
        tag.putLong("SurfaceGate", surfaceGatePos.asLong());
        tag.putLong("LiftBottom", liftBottomAnchor.asLong());
        tag.putLong("LiftTop", liftTopAnchor.asLong());
        tag.putLong("LiftHatch", liftHatchPos.asLong());
        tag.putLong("LiftBarrier", liftEntryBarrierAnchor.asLong());
        tag.putLong("DecoyBeacon", decoyBeaconPos.asLong());
        tag.putLong("SeedPedestal", seedZeroPedestalPos.asLong());
        tag.putLong("LockerRoom", lockerRoomPos.asLong());

        CompoundTag cps = new CompoundTag();
        for (var e : checkpointPositions.entrySet()) {
            cps.putLong(e.getKey().name(), e.getValue().asLong());
        }
        tag.put("Checkpoints", cps);

        writePosList(tag, "GalleryGlass", galleryGlassPositions);
        writePosList(tag, "DeconBolts", deconWeldBoltPositions);
        writePosList(tag, "CutBolts", cutWeldBolts);
        writePosList(tag, "DeconLamps", deconCeilingLampPositions);
        writePosList(tag, "Strobes", strobePositions);
        writePosList(tag, "GuardMarkers", guardMarkerPositions);
        writePosList(tag, "WestSpore", westSporeSpawnPoints);
        writePosList(tag, "EastGuards", eastGuardSpawnPoints);
        writePosList(tag, "CryoPods", cryoPodPositions);
        writePosList(tag, "Lockers", lockerPositions);

        writeChunkQueue(tag, "BuildQueue", pendingBuildChunks);
        tag.putInt("BuildTotal", buildTotalCount);
        tag.putInt("BuildDone", buildDoneCount);
        writeChunkQueue(tag, "RuinQueue", pendingRuinChunks);
        tag.putInt("RuinTotal", ruinTotalCount);
        tag.putInt("RuinDone", ruinDoneCount);

        writeUuidSet(tag, "Ready", readyPlayers);
        writeUuidSet(tag, "Woken", wokenPlayers);
        writeUuidSet(tag, "SeedZero", seedZeroGranted);
        writeUuidSet(tag, "CoreT0", coreT0Granted);
        writeUuidSet(tag, "Participants", participants);
        writeUuidSet(tag, "WearingCryo", wearingCryoSuit);
        writeUuidSet(tag, "BackCase", carryingBackCase);

        CompoundTag kits = new CompoundTag();
        for (var e : claimedKits.entrySet()) {
            kits.putString(e.getKey().toString(), e.getValue().name());
        }
        tag.put("ClaimedKits", kits);

        CompoundTag csMap = new CompoundTag();
        for (var e : playerCallsigns.entrySet()) {
            csMap.putString(e.getKey().toString(), e.getValue());
        }
        tag.put("PlayerCallsigns", csMap);
        tag.putBoolean("LobbyCompleted", lobbyCompleted);
        if (!preClearedChunks.isEmpty()) {
            long[] arr = new long[preClearedChunks.size()];
            int pi = 0;
            for (Long ck : preClearedChunks) arr[pi++] = ck;
            tag.putLongArray("PreClearedChunks", arr);
        }

        if (hostUuid != null) tag.putUUID("Host", hostUuid);
        tag.putInt("MeltdownDur", meltdownDurationTicks);
        tag.putInt("MeltdownRem", meltdownTicksRemaining);
        tag.putBoolean("BreachAlert", breachAlertSent);
        tag.putBoolean("GalleryTrig", galleryTriggered);
        tag.putInt("GalleryTimer", galleryBeatTimer);
        tag.putBoolean("GalleryCrack", galleryGlassCracked);
        tag.putBoolean("GallerySlam", galleryGateSlammed);
        tag.putBoolean("DeconTrig", deconTriggered);
        tag.putInt("DeconWave", deconLightWaveTicks);
        tag.putBoolean("DeconHacked", deconHacked);
        tag.putBoolean("DeconBypassAct", deconBypassActive);
        tag.putInt("DeconBypassTicks", deconBypassTicks);
        tag.putBoolean("DeconUnlocked", deconUnlocked);
        tag.putBoolean("LiftTrig", liftTriggered);
        tag.putInt("LiftSeq", liftSequenceTicks);
        tag.putBoolean("LiftWarped", liftWarped);
        tag.putBoolean("LiftWarn", liftWarningSent);
        tag.putBoolean("SurfaceLocked", surfaceLocked);
        tag.putBoolean("Final10", final10sSent);
        tag.putBoolean("Detonated", detonationTriggered);
        tag.putInt("WhiteoutDelay", whiteoutDelayTicks);
        tag.putBoolean("CraterStart", craterShellStarted);
        tag.putBoolean("CraterDone", craterShellFinished);
        tag.putBoolean("PartnerDC", partnerDisconnected);
        tag.putInt("SurfaceStage", surfaceStage);
        tag.putBoolean("SurfaceBattleSpawned", surfaceBattleSpawned);
        tag.putInt("SurfaceGuardsCount", surfaceGuardsSpawnedCount);
        tag.putBoolean("MsT3", milestoneFirstT3);
        tag.putBoolean("MsCrater", milestoneReturnCrater);
        tag.putBoolean("MsLostCities", milestoneLostCities);
        tag.putBoolean("MsSite02", milestoneSite02);
        return tag;
    }

    public static PrologueSavedData load(CompoundTag tag, HolderLookup.Provider registries) {
        PrologueSavedData d = new PrologueSavedData();
        d.startChoicePending = !tag.contains("StartChoicePending") || tag.getBoolean("StartChoicePending");
        d.prologueChosen = tag.getBoolean("PrologueChosen");
        d.coopMode = tag.getBoolean("CoopMode");
        if (tag.contains("CallsignKey")) d.callsignKey = tag.getString("CallsignKey");
        if (tag.contains("CallsignDisplay")) d.callsignDisplay = tag.getString("CallsignDisplay");
        d.pdaAiTransferred = tag.getBoolean("PdaAiTransferred");
        d.casePickedUp = tag.getBoolean("CasePickedUp");

        if (tag.contains("State")) {
            try { d.state = State.valueOf(tag.getString("State")); } catch (IllegalArgumentException ignored) {}
        }
        d.checkpoint = Checkpoint.fromName(tag.getString("Checkpoint"));
        if (tag.contains("Dim")) {
            ResourceLocation parsed = ResourceLocation.tryParse(tag.getString("Dim"));
            if (parsed != null) d.dimensionId = parsed;
        }
        d.structurePlaced = tag.getBoolean("Placed");
        d.origin = BlockPos.of(tag.getLong("Origin")).immutable();
        d.surfaceY = tag.contains("SurfaceY") ? tag.getInt("SurfaceY") : 64;
        d.ugOrigin = BlockPos.of(tag.getLong("UgOrigin")).immutable();
        d.hasBounds = tag.getBoolean("HasBounds");
        if (d.hasBounds) {
            d.sectorBounds = new AABB(
                    tag.getDouble("MinX"), tag.getDouble("MinY"), tag.getDouble("MinZ"),
                    tag.getDouble("MaxX"), tag.getDouble("MaxY"), tag.getDouble("MaxZ"));
        }
        d.craterCenter = BlockPos.of(tag.getLong("CraterCenter")).immutable();
        d.craterVaultPos = BlockPos.of(tag.getLong("CraterVault")).immutable();
        d.surfaceSpawn = BlockPos.of(tag.getLong("SurfaceSpawn")).immutable();
        d.surfaceExitPos = BlockPos.of(tag.getLong("SurfaceExit")).immutable();
        d.coreT5Pos = BlockPos.of(tag.getLong("CoreT5")).immutable();
        d.galleryGatePos = BlockPos.of(tag.getLong("GalleryGate")).immutable();
        d.deconGatePos = BlockPos.of(tag.getLong("DeconGate")).immutable();
        d.deconControllerPos = BlockPos.of(tag.getLong("DeconCtrl")).immutable();
        d.surfaceGatePos = BlockPos.of(tag.getLong("SurfaceGate")).immutable();
        d.liftBottomAnchor = BlockPos.of(tag.getLong("LiftBottom")).immutable();
        d.liftTopAnchor = BlockPos.of(tag.getLong("LiftTop")).immutable();
        d.liftHatchPos = BlockPos.of(tag.getLong("LiftHatch")).immutable();
        d.liftEntryBarrierAnchor = BlockPos.of(tag.getLong("LiftBarrier")).immutable();
        d.decoyBeaconPos = BlockPos.of(tag.getLong("DecoyBeacon")).immutable();
        d.seedZeroPedestalPos = BlockPos.of(tag.getLong("SeedPedestal")).immutable();
        d.lockerRoomPos = BlockPos.of(tag.getLong("LockerRoom")).immutable();

        CompoundTag cps = tag.getCompound("Checkpoints");
        for (String key : cps.getAllKeys()) {
            try {
                d.checkpointPositions.put(Checkpoint.valueOf(key), BlockPos.of(cps.getLong(key)).immutable());
            } catch (IllegalArgumentException ignored) {}
        }

        readPosList(tag, "GalleryGlass", d.galleryGlassPositions);
        readPosList(tag, "DeconBolts", d.deconWeldBoltPositions);
        readPosList(tag, "CutBolts", d.cutWeldBolts);
        readPosList(tag, "DeconLamps", d.deconCeilingLampPositions);
        readPosList(tag, "Strobes", d.strobePositions);
        readPosList(tag, "GuardMarkers", d.guardMarkerPositions);
        readPosList(tag, "WestSpore", d.westSporeSpawnPoints);
        readPosList(tag, "EastGuards", d.eastGuardSpawnPoints);
        readPosList(tag, "CryoPods", d.cryoPodPositions);
        readPosList(tag, "Lockers", d.lockerPositions);

        readChunkQueue(tag, "BuildQueue", d.pendingBuildChunks, registries);
        d.buildTotalCount = tag.getInt("BuildTotal");
        d.buildDoneCount = tag.getInt("BuildDone");
        readChunkQueue(tag, "RuinQueue", d.pendingRuinChunks, registries);
        d.ruinTotalCount = tag.getInt("RuinTotal");
        d.ruinDoneCount = tag.getInt("RuinDone");

        readUuidSet(tag, "Ready", d.readyPlayers);
        readUuidSet(tag, "Woken", d.wokenPlayers);
        readUuidSet(tag, "SeedZero", d.seedZeroGranted);
        readUuidSet(tag, "CoreT0", d.coreT0Granted);
        readUuidSet(tag, "Participants", d.participants);
        readUuidSet(tag, "WearingCryo", d.wearingCryoSuit);
        readUuidSet(tag, "BackCase", d.carryingBackCase);

        CompoundTag kits = tag.getCompound("ClaimedKits");
        for (String key : kits.getAllKeys()) {
            try {
                d.claimedKits.put(UUID.fromString(key), Role.valueOf(kits.getString(key)));
            } catch (IllegalArgumentException ignored) {}
        }

        CompoundTag csMap = tag.getCompound("PlayerCallsigns");
        for (String key : csMap.getAllKeys()) {
            try {
                d.playerCallsigns.put(UUID.fromString(key), normalizeCallsignKey(csMap.getString(key)));
            } catch (IllegalArgumentException ignored) {}
        }
        d.lobbyCompleted = tag.getBoolean("LobbyCompleted");
        if (tag.contains("PreClearedChunks")) {
            for (long ck : tag.getLongArray("PreClearedChunks")) {
                d.preClearedChunks.add(ck);
            }
        }

        if (tag.hasUUID("Host")) d.hostUuid = tag.getUUID("Host");
        int dur = tag.contains("MeltdownDur") ? tag.getInt("MeltdownDur") : DEFAULT_MELTDOWN_TICKS;
        d.meltdownDurationTicks = Mth.clamp(dur, MIN_MELTDOWN_TICKS, MAX_MELTDOWN_TICKS);
        d.meltdownTicksRemaining = tag.contains("MeltdownRem") ? tag.getInt("MeltdownRem") : d.meltdownDurationTicks;
        d.breachAlertSent = tag.getBoolean("BreachAlert");
        d.galleryTriggered = tag.getBoolean("GalleryTrig");
        d.galleryBeatTimer = tag.contains("GalleryTimer") ? tag.getInt("GalleryTimer") : -1;
        d.galleryGlassCracked = tag.getBoolean("GalleryCrack");
        d.galleryGateSlammed = tag.getBoolean("GallerySlam");
        d.deconTriggered = tag.getBoolean("DeconTrig");
        d.deconLightWaveTicks = tag.getInt("DeconWave");
        d.deconHacked = tag.getBoolean("DeconHacked");
        d.deconBypassActive = tag.getBoolean("DeconBypassAct");
        d.deconBypassTicks = tag.getInt("DeconBypassTicks");
        d.deconUnlocked = tag.getBoolean("DeconUnlocked");
        d.liftTriggered = tag.getBoolean("LiftTrig");
        d.liftSequenceTicks = tag.getInt("LiftSeq");
        d.liftWarped = tag.getBoolean("LiftWarped");
        d.liftWarningSent = tag.getBoolean("LiftWarn");
        d.surfaceLocked = tag.getBoolean("SurfaceLocked");
        d.final10sSent = tag.getBoolean("Final10");
        d.detonationTriggered = tag.getBoolean("Detonated");
        d.whiteoutDelayTicks = tag.contains("WhiteoutDelay") ? tag.getInt("WhiteoutDelay") : -1;
        d.craterShellStarted = tag.getBoolean("CraterStart");
        d.craterShellFinished = tag.getBoolean("CraterDone");
        d.partnerDisconnected = tag.getBoolean("PartnerDC");
        d.surfaceStage = tag.getInt("SurfaceStage");
        d.surfaceBattleSpawned = tag.getBoolean("SurfaceBattleSpawned");
        d.surfaceGuardsSpawnedCount = tag.getInt("SurfaceGuardsCount");
        d.milestoneFirstT3 = tag.getBoolean("MsT3");
        d.milestoneReturnCrater = tag.getBoolean("MsCrater");
        d.milestoneLostCities = tag.getBoolean("MsLostCities");
        d.milestoneSite02 = tag.getBoolean("MsSite02");
        return d;
    }

    private static void writeChunkQueue(CompoundTag root, String key, Map<Long, Deque<ChunkBlockEdit>> map) {
        if (map.isEmpty()) return;
        CompoundTag qTag = new CompoundTag();
        List<BlockState> palette = new ArrayList<>();
        Map<BlockState, Integer> paletteIdx = new HashMap<>();
        CompoundTag chunksTag = new CompoundTag();

        for (var entry : map.entrySet()) {
            Deque<ChunkBlockEdit> q = entry.getValue();
            if (q == null || q.isEmpty()) continue;
            long[] positions = new long[q.size()];
            int[] states = new int[q.size()];
            int i = 0;
            for (ChunkBlockEdit edit : q) {
                positions[i] = edit.pos().asLong();
                states[i] = paletteIdx.computeIfAbsent(edit.state(), s -> {
                    int idx = palette.size();
                    palette.add(s);
                    return idx;
                });
                i++;
            }
            CompoundTag ct = new CompoundTag();
            ct.putLongArray("P", positions);
            ct.putIntArray("S", states);
            chunksTag.put(Long.toString(entry.getKey()), ct);
        }

        ListTag palList = new ListTag();
        for (BlockState s : palette) {
            palList.add(NbtUtils.writeBlockState(s));
        }
        qTag.put("Palette", palList);
        qTag.put("Chunks", chunksTag);
        root.put(key, qTag);
    }

    private static void readChunkQueue(CompoundTag root, String key, Map<Long, Deque<ChunkBlockEdit>> out,
                                       HolderLookup.Provider registries) {
        if (!root.contains(key, Tag.TAG_COMPOUND)) return;
        CompoundTag qTag = root.getCompound(key);
        ListTag palList = qTag.getList("Palette", Tag.TAG_COMPOUND);
        if (palList.isEmpty()) return;
        var blockLookup = registries.lookupOrThrow(Registries.BLOCK);
        List<BlockState> palette = new ArrayList<>(palList.size());
        for (int i = 0; i < palList.size(); i++) {
            palette.add(NbtUtils.readBlockState(blockLookup, palList.getCompound(i)));
        }
        CompoundTag chunksTag = qTag.getCompound("Chunks");
        for (String ckStr : chunksTag.getAllKeys()) {
            try {
                long ck = Long.parseLong(ckStr);
                CompoundTag ct = chunksTag.getCompound(ckStr);
                long[] positions = ct.getLongArray("P");
                int[] states = ct.getIntArray("S");
                int n = Math.min(positions.length, states.length);
                if (n == 0) continue;
                Deque<ChunkBlockEdit> q = new ArrayDeque<>(n);
                for (int i = 0; i < n; i++) {
                    int si = states[i];
                    BlockState st = (si >= 0 && si < palette.size()) ? palette.get(si) : Blocks.AIR.defaultBlockState();
                    q.addLast(new ChunkBlockEdit(BlockPos.of(positions[i]).immutable(), st));
                }
                out.put(ck, q);
            } catch (NumberFormatException ignored) {}
        }
    }

    private static void writePosList(CompoundTag tag, String key, Iterable<BlockPos> list) {
        ListTag lt = new ListTag();
        for (BlockPos p : list) {
            lt.add(LongTag.valueOf(p.asLong()));
        }
        tag.put(key, lt);
    }

    private static void readPosList(CompoundTag tag, String key, java.util.Collection<BlockPos> out) {
        if (!tag.contains(key, Tag.TAG_LIST)) return;
        ListTag lt = tag.getList(key, Tag.TAG_LONG);
        for (int i = 0; i < lt.size(); i++) {
            out.add(BlockPos.of(((LongTag) lt.get(i)).getAsLong()).immutable());
        }
    }

    private static void writeUuidSet(CompoundTag tag, String key, Set<UUID> set) {
        ListTag lt = new ListTag();
        for (UUID u : set) {
            lt.add(StringTag.valueOf(u.toString()));
        }
        tag.put(key, lt);
    }

    private static void readUuidSet(CompoundTag tag, String key, Set<UUID> out) {
        if (!tag.contains(key, Tag.TAG_LIST)) return;
        ListTag lt = tag.getList(key, Tag.TAG_STRING);
        for (int i = 0; i < lt.size(); i++) {
            try { out.add(UUID.fromString(lt.getString(i))); } catch (IllegalArgumentException ignored) {}
        }
    }
}
