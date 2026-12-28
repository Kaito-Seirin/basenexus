package com.basenexus.block;

import com.basenexus.compat.TaczTurretsCompat;
import com.basenexus.entity.NexusDroneEntity;
import com.basenexus.network.NexusPackets;
import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.network.PacketDistributor;
import org.slf4j.Logger;

import javax.annotation.Nullable;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Очередь дронов-строителей BaseNexus (Swarm Construction AI):
 * - Каждая задача несет jobId и blueprintBounds (полная совместимость с сохранением NBT).
 * - При 1 активном чертеже 2/3/4+ дрона разбирают РАЗНЫЕ блоки параллельно (анти-дублирование claimedTasks)
 *   и получают реальный бонус скорости сварки (+20% за каждого дополнительного дрона на том же jobId).
 * - При 2+ чертежах в очереди дроны распределяются по jobId и автоматически сходятся, когда один чертёж готов.
 */
public final class DroneBuildQueue {
    private static final Logger LOGGER = LogUtils.getLogger();
    public static final int DEFAULT_BUILD_TICKS = 14;
    public static final int MAX_QUEUE_SIZE = 1024;
    private static final long CONTAINER_SCAN_COOLDOWN_TICKS = 100L;
    private static final long CONTAINER_MISS_REFRESH_MIN_TICKS = 20L;
    public static final UUID LEGACY_JOB_ID = new UUID(0L, 0L);
    public static final float SWARM_SPEED_BONUS_PER_EXTRA_DRONE = 0.20F;

    public static final class BuildTask {
        public final BlockPos pos;
        public final BlockState state;
        public final boolean replaceSolid; // true for Upgrade-in-Place
        public int progress;
        public float progressFrac; // fractional carry for swarm speed multipliers (+20% per extra drone)
        public final int required;
        public int stallRetries;
        public final UUID jobId;
        @Nullable
        public final AABB blueprintBounds;

        public BuildTask(BlockPos pos, BlockState state, int required, boolean replaceSolid) {
            this(pos, state, required, replaceSolid, LEGACY_JOB_ID, null);
        }

        public BuildTask(BlockPos pos, BlockState state, int required, boolean replaceSolid,
                         UUID jobId, @Nullable AABB blueprintBounds) {
            this.pos = pos.immutable();
            this.state = state;
            this.replaceSolid = replaceSolid;
            this.progress = 0;
            this.progressFrac = 0.0F;
            this.required = Math.max(4, required);
            this.stallRetries = 0;
            this.jobId = jobId != null ? jobId : LEGACY_JOB_ID;
            this.blueprintBounds = blueprintBounds;
        }
    }

    private final Deque<BuildTask> queue = new ArrayDeque<>();
    private final Map<UUID, BlockPos> claimedTasks = new HashMap<>();
    private final Map<UUID, UUID> droneAssignedJob = new HashMap<>();
    private final List<BlockPos> cachedContainers = new ArrayList<>();
    private long lastAutoCableScanTick = -200L;
    private long lastContainerScanTick = -200L;
    private boolean queueCapWarned = false;

    public static UUID newJobId() {
        return UUID.randomUUID();
    }

    public boolean enqueue(BlockPos pos, BlockState state, int ticks) {
        return enqueue(pos, state, ticks, false);
    }

    public boolean enqueue(BlockPos pos, BlockState state, int ticks, boolean replaceSolid) {
        return enqueueWithScaffold(null, pos, state, ticks, replaceSolid, LEGACY_JOB_ID, null);
    }

    public boolean enqueue(BlockPos pos, BlockState state, int ticks, boolean replaceSolid,
                           UUID jobId, @Nullable AABB blueprintBounds) {
        return enqueueWithScaffold(null, pos, state, ticks, replaceSolid, jobId, blueprintBounds);
    }

    public boolean enqueueWithScaffold(@Nullable ServerLevel sl, BlockPos pos, BlockState state, int ticks, boolean replaceSolid) {
        return enqueueWithScaffold(sl, pos, state, ticks, replaceSolid, LEGACY_JOB_ID, null);
    }

    public boolean enqueueWithScaffold(@Nullable ServerLevel sl, BlockPos pos, BlockState state, int ticks,
                                       boolean replaceSolid, UUID jobId, @Nullable AABB blueprintBounds) {
        if (queue.size() >= MAX_QUEUE_SIZE) {
            if (!queueCapWarned) {
                queueCapWarned = true;
                LOGGER.warn("DroneBuildQueue reached soft cap {} — delaying further enqueues until tasks drain.", MAX_QUEUE_SIZE);
            }
            return false;
        }
        queueCapWarned = false;
        BlockPos imm = pos.immutable();
        for (BuildTask existing : queue) {
            if (existing.pos.equals(imm)) {
                return false;
            }
        }
        queue.addLast(new BuildTask(imm, state, ticks, replaceSolid, jobId, blueprintBounds));
        // Automatically place glowing temporary construction scaffolding around above-ground tasks!
        if (sl != null && sl.isLoaded(imm) && sl.getBlockState(imm).isAir()
                && !(state.getBlock() instanceof UndergroundCableBlock)) {
            sl.setBlock(imm, com.basenexus.BaseNexusMod.CONSTRUCTION_SCAFFOLD_BLOCK.get().defaultBlockState(), 3);
        }
        return true;
    }

    /**
     * Enqueues a multi-block blueprint batch under a shared jobId and computed AABB so builder drones
     * coordinate in parallel with swarm welding bonus or split across concurrent blueprints.
     */
    public UUID enqueueBlueprintWithScaffold(@Nullable ServerLevel sl, Collection<RtsBlueprints.BlockEntry> entries,
                                             int ticks, boolean replaceSolid) {
        UUID jobId = newJobId();
        AABB bounds = computeBounds(entries);
        int droppedForCap = 0;
        for (RtsBlueprints.BlockEntry entry : entries) {
            if (queue.size() >= MAX_QUEUE_SIZE) {
                droppedForCap++;
                continue;
            }
            enqueueWithScaffold(sl, entry.pos(), entry.state(), ticks, replaceSolid && entry.structural(), jobId, bounds);
        }
        if (droppedForCap > 0) {
            LOGGER.warn("Blueprint job {} truncated {} block(s) at DroneBuildQueue cap {} (queued={}).",
                    jobId, droppedForCap, MAX_QUEUE_SIZE, queue.size());
        }
        return jobId;
    }

    @Nullable
    public static AABB computeBounds(Collection<RtsBlueprints.BlockEntry> entries) {
        if (entries == null || entries.isEmpty()) return null;
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (RtsBlueprints.BlockEntry e : entries) {
            BlockPos p = e.pos();
            if (p.getX() < minX) minX = p.getX();
            if (p.getY() < minY) minY = p.getY();
            if (p.getZ() < minZ) minZ = p.getZ();
            if (p.getX() > maxX) maxX = p.getX();
            if (p.getY() > maxY) maxY = p.getY();
            if (p.getZ() > maxZ) maxZ = p.getZ();
        }
        return new AABB(minX, minY, minZ, maxX + 1.0D, maxY + 1.0D, maxZ + 1.0D);
    }

    public List<BlockPos> getQueuedPositions() {
        List<BlockPos> list = new ArrayList<>(queue.size() + turretQueue.size());
        for (BuildTask task : queue) {
            list.add(task.pos);
        }
        for (TurretTask tt : turretQueue) {
            list.add(tt.pos);
        }
        return list;
    }

    public Set<UUID> getActiveJobIds() {
        Set<UUID> ids = new LinkedHashSet<>();
        for (BuildTask task : queue) {
            ids.add(task.jobId);
        }
        return Collections.unmodifiableSet(ids);
    }

    public int getActiveJobCount() {
        return getActiveJobIds().size();
    }

    /**
     * Counts distinct builder drones currently claiming a block belonging to the given jobId.
     */
    public int getActiveDronesOnJob(UUID jobId) {
        if (jobId == null || claimedTasks.isEmpty()) return 0;
        int count = 0;
        for (Map.Entry<UUID, BlockPos> entry : claimedTasks.entrySet()) {
            BuildTask task = findTaskAt(entry.getValue());
            if (task != null && jobId.equals(task.jobId)) {
                count++;
            }
        }
        return count;
    }

    /**
     * Real welding speed bonus: +20% per extra builder drone working on the same jobId.
     */
    public float getSwarmSpeedMultiplier(UUID jobId) {
        int workers = getActiveDronesOnJob(jobId);
        if (workers <= 1) return 1.0F;
        return 1.0F + SWARM_SPEED_BONUS_PER_EXTRA_DRONE * (workers - 1);
    }

    public int getClaimedTaskCount() {
        return claimedTasks.size();
    }

    public int size() {
        return queue.size() + turretQueue.size();
    }

    public boolean isEmpty() {
        return queue.isEmpty() && turretQueue.isEmpty();
    }

    @Nullable
    public BuildTask peek() {
        return queue.peekFirst();
    }

    public void clear() {
        queue.clear();
        claimedTasks.clear();
        droneAssignedJob.clear();
        cachedContainers.clear();
        turretQueue.clear();
        queueCapWarned = false;
        lastContainerScanTick = -200L;
    }

    public void clear(@Nullable ServerLevel sl) {
        if (sl != null) {
            for (BuildTask task : queue) {
                if (sl.isLoaded(task.pos) && sl.getBlockState(task.pos).getBlock() instanceof ConstructionScaffoldBlock) {
                    sl.removeBlock(task.pos, false);
                }
            }
        }
        queue.clear();
        claimedTasks.clear();
        droneAssignedJob.clear();
        cachedContainers.clear();
        turretQueue.clear();
        queueCapWarned = false;
        lastContainerScanTick = -200L;
    }

    public void save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (BuildTask task : queue) {
            CompoundTag tt = new CompoundTag();
            tt.putInt("X", task.pos.getX());
            tt.putInt("Y", task.pos.getY());
            tt.putInt("Z", task.pos.getZ());
            tt.put("State", NbtUtils.writeBlockState(task.state));
            tt.putBoolean("Rep", task.replaceSolid);
            tt.putInt("Prog", task.progress);
            tt.putFloat("ProgFrac", task.progressFrac);
            tt.putInt("Req", task.required);
            tt.putInt("Retries", task.stallRetries);
            tt.putUUID("JobId", task.jobId);
            if (task.blueprintBounds != null) {
                tt.putBoolean("HasBounds", true);
                tt.putDouble("BMinX", task.blueprintBounds.minX);
                tt.putDouble("BMinY", task.blueprintBounds.minY);
                tt.putDouble("BMinZ", task.blueprintBounds.minZ);
                tt.putDouble("BMaxX", task.blueprintBounds.maxX);
                tt.putDouble("BMaxY", task.blueprintBounds.maxY);
                tt.putDouble("BMaxZ", task.blueprintBounds.maxZ);
            }
            list.add(tt);
        }
        tag.put("DroneBuildQueue", list);
        saveTurretQueue(tag);
    }

    public void load(CompoundTag tag, HolderLookup.Provider registries) {
        queue.clear();
        claimedTasks.clear();
        droneAssignedJob.clear();
        cachedContainers.clear();
        queueCapWarned = false;
        lastContainerScanTick = -200L;
        loadTurretQueue(tag);
        if (!tag.contains("DroneBuildQueue", Tag.TAG_LIST)) return;
        ListTag list = tag.getList("DroneBuildQueue", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag tt = list.getCompound(i);
            BlockPos p = new BlockPos(tt.getInt("X"), tt.getInt("Y"), tt.getInt("Z"));
            BlockState st = NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(), tt.getCompound("State"));
            UUID jobId = tt.hasUUID("JobId") ? tt.getUUID("JobId") : LEGACY_JOB_ID;
            AABB bounds = null;
            if (tt.getBoolean("HasBounds")) {
                bounds = new AABB(
                        tt.getDouble("BMinX"), tt.getDouble("BMinY"), tt.getDouble("BMinZ"),
                        tt.getDouble("BMaxX"), tt.getDouble("BMaxY"), tt.getDouble("BMaxZ")
                );
            }
            BuildTask task = new BuildTask(p, st, tt.getInt("Req"), tt.getBoolean("Rep"), jobId, bounds);
            task.progress = tt.getInt("Prog");
            task.progressFrac = tt.contains("ProgFrac", Tag.TAG_FLOAT) ? tt.getFloat("ProgFrac") : 0.0F;
            task.stallRetries = tt.getInt("Retries");
            queue.addLast(task);
        }
    }

    @Nullable
    private BuildTask findTaskAt(BlockPos pos) {
        for (BuildTask task : queue) {
            if (task.pos.equals(pos)) {
                return task;
            }
        }
        return null;
    }

    /**
     * Claims a distinct BuildTask for the given builder drone UUID so N drones build N different blocks in parallel.
     * - When 1 blueprint jobId is active: all builder drones converge on it, taking distinct non-overlapping blocks.
     * - When 2+ blueprint jobIds are queued: drones balance across active jobIds and auto-converge when a job finishes.
     */
    @Nullable
    public BuildTask claimTaskForDrone(UUID droneId) {
        BlockPos existingPos = claimedTasks.get(droneId);
        if (existingPos != null) {
            BuildTask existing = findTaskAt(existingPos);
            if (existing != null) {
                droneAssignedJob.put(droneId, existing.jobId);
                return existing;
            }
            claimedTasks.remove(droneId);
        }

        // Gather claimed positions and active jobIds that still have unclaimed blocks
        Set<BlockPos> occupied = new LinkedHashSet<>(claimedTasks.values());
        Map<UUID, BuildTask> firstUnclaimedByJob = new LinkedHashMap<>();
        for (BuildTask candidate : queue) {
            if (occupied.contains(candidate.pos)) continue;
            firstUnclaimedByJob.putIfAbsent(candidate.jobId, candidate);
        }
        if (firstUnclaimedByJob.isEmpty()) {
            // Fewer unclaimed blocks than active builder drones: allow idle drone to co-weld an active block
            // so BOTH drones stay visually & mathematically active with the +20% swarm welding speed bonus!
            BuildTask assist = queue.peekFirst();
            if (assist != null) {
                claimedTasks.put(droneId, assist.pos);
                droneAssignedJob.put(droneId, assist.jobId);
                return assist;
            }
            droneAssignedJob.remove(droneId);
            return null;
        }

        // Single active blueprint: converge immediately!
        if (firstUnclaimedByJob.size() == 1) {
            Map.Entry<UUID, BuildTask> only = firstUnclaimedByJob.entrySet().iterator().next();
            BuildTask chosen = only.getValue();
            claimedTasks.put(droneId, chosen.pos);
            droneAssignedJob.put(droneId, chosen.jobId);
            return chosen;
        }

        // Multiple active blueprints: balance drones across jobs by current active worker count
        Map<UUID, Integer> workersByJob = new HashMap<>();
        for (UUID jid : firstUnclaimedByJob.keySet()) {
            workersByJob.put(jid, 0);
        }
        for (Map.Entry<UUID, BlockPos> entry : claimedTasks.entrySet()) {
            if (entry.getKey().equals(droneId)) continue;
            BuildTask t = findTaskAt(entry.getValue());
            if (t != null && workersByJob.containsKey(t.jobId)) {
                workersByJob.merge(t.jobId, 1, Integer::sum);
            }
        }

        int minWorkers = Integer.MAX_VALUE;
        UUID bestJob = null;
        for (UUID jid : firstUnclaimedByJob.keySet()) {
            int w = workersByJob.getOrDefault(jid, 0);
            if (w < minWorkers) {
                minWorkers = w;
                bestJob = jid;
            }
        }

        // Stick with drone's previous jobId if it still has unclaimed tasks and isn't lagging behind another job
        UUID prevJob = droneAssignedJob.get(droneId);
        if (prevJob != null && firstUnclaimedByJob.containsKey(prevJob)
                && workersByJob.getOrDefault(prevJob, 0) <= minWorkers) {
            bestJob = prevJob;
        }

        BuildTask chosen = bestJob != null ? firstUnclaimedByJob.get(bestJob) : null;
        if (chosen == null) {
            return null;
        }
        claimedTasks.put(droneId, chosen.pos);
        droneAssignedJob.put(droneId, chosen.jobId);
        return chosen;
    }

    public void releaseClaim(UUID droneId) {
        claimedTasks.remove(droneId);
        droneAssignedJob.remove(droneId);
    }

    /**
     * Advances a specific builder drone's claimed task independently (integer overload).
     */
    public boolean advanceClaimedTask(ServerLevel level, BlockPos corePos, UUID droneId, int step) {
        return advanceClaimedTask(level, corePos, droneId, (float) Math.max(1, step));
    }

    /**
     * Advances a specific builder drone's claimed task independently with fractional swarm welding carry.
     */
    public boolean advanceClaimedTask(ServerLevel level, BlockPos corePos, UUID droneId, float step) {
        BlockPos claimedPos = claimedTasks.get(droneId);
        if (claimedPos == null) return false;
        BuildTask task = findTaskAt(claimedPos);
        if (task == null) {
            claimedTasks.remove(droneId);
            droneAssignedJob.remove(droneId);
            return false;
        }
        float totalAdvance = Math.max(0.25F, step) + task.progressFrac;
        int whole = (int) totalAdvance;
        task.progress += whole;
        task.progressFrac = totalAdvance - whole;

        if (task.progress < task.required) {
            return true;
        }
        queue.remove(task);
        if (queue.size() < MAX_QUEUE_SIZE) {
            queueCapWarned = false;
        }
        // Clear primary drone AND any co-welding drones sharing this completed block so they immediately advance!
        claimedTasks.remove(droneId);
        claimedTasks.entrySet().removeIf(e -> task.pos.equals(e.getValue()));
        // Keep droneAssignedJob if more blocks remain for that jobId; clear otherwise so it auto-converges
        boolean jobHasMore = false;
        for (BuildTask remaining : queue) {
            if (task.jobId.equals(remaining.jobId)) {
                jobHasMore = true;
                break;
            }
        }
        if (!jobHasMore) {
            droneAssignedJob.values().removeIf(jid -> task.jobId.equals(jid));
        }
        BaseCoreBlockEntity core = level.getBlockEntity(corePos) instanceof BaseCoreBlockEntity c ? c : null;
        boolean creativeNearby = hasNearbyCreativeAlly(level, corePos, core, 64.0D);
        completeBuildTask(level, corePos, core, creativeNearby, task);
        return true;
    }

    private void pruneStaleClaims(ServerLevel level) {
        if (claimedTasks.isEmpty() && droneAssignedJob.isEmpty()) return;
        Iterator<Map.Entry<UUID, BlockPos>> it = claimedTasks.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, BlockPos> entry = it.next();
            if (findTaskAt(entry.getValue()) == null) {
                droneAssignedJob.remove(entry.getKey());
                it.remove();
                continue;
            }
            var entity = level.getEntity(entry.getKey());
            if (!(entity instanceof NexusDroneEntity drone) || !drone.isAlive()
                    || drone.getRole() != NexusDroneEntity.Role.BUILDER) {
                droneAssignedJob.remove(entry.getKey());
                it.remove();
            }
        }
        if (!droneAssignedJob.isEmpty()) {
            Set<UUID> activeJobs = getActiveJobIds();
            droneAssignedJob.entrySet().removeIf(e -> !activeJobs.contains(e.getValue()));
        }
    }

    public void tick(ServerLevel level, BlockPos corePos) {
        BaseCoreBlockEntity core = level.getBlockEntity(corePos) instanceof BaseCoreBlockEntity c ? c : null;
        boolean creativeNearby = hasNearbyCreativeAlly(level, corePos, core, 64.0D);

        long now = level.getGameTime();
        if (now - lastAutoCableScanTick >= 100L && queue.size() < 64 && core != null && !core.isInoperable()) {
            lastAutoCableScanTick = now;
            AutoCableRouter.scanAndRouteUnconnected(level, core, creativeNearby);
        }

        pruneStaleClaims(level);
        tickTurretQueue(level, corePos);

        BuildTask task = queue.peekFirst();
        if (task == null) {
            return;
        }

        // When active builder drones have claimed tasks, each drone advances its own claimed task in parallel.
        if (!claimedTasks.isEmpty()) {
            return;
        }

        // Fallback when no physical builder drones are active: advance head task from Hangar count
        int hangarBuilders = DroneHangarBlockEntity.countDockedBuilders(level, corePos, 96.0D);
        int step = creativeNearby ? 3 : Math.max(1, Math.min(4, hangarBuilders));

        task.progress += step;
        if (task.progress < task.required) {
            return;
        }
        queue.pollFirst();
        completeBuildTask(level, corePos, core, creativeNearby, task);
    }

    private void completeBuildTask(ServerLevel level, BlockPos corePos, @Nullable BaseCoreBlockEntity core,
                                   boolean creativeNearby, BuildTask task) {

        BlockState existingState = level.getBlockState(task.pos);
        boolean isScaffold = existingState.getBlock() instanceof ConstructionScaffoldBlock;
        if (!task.replaceSolid && !existingState.canBeReplaced() && !isScaffold) {
            syncQueueToNearbyAllies(level, corePos);
            return;
        }
        if (task.replaceSolid && existingState.getBlock() == task.state.getBlock()) {
            syncQueueToNearbyAllies(level, corePos);
            return;
        }
        // Protect block entities (chests, turrets, cores, shafts) during Upgrade-in-Place!
        if (task.replaceSolid && level.getBlockEntity(task.pos) != null) {
            syncQueueToNearbyAllies(level, corePos);
            return;
        }

        double depotRange = core != null ? Math.max(32.0D, core.getShieldRadius() + 16.0D) : 32.0D;
        Item needed = task.state.getBlock().asItem();
        boolean hasMaterial = needed == null || needed == Items.AIR
                || creativeNearby
                || SupplyDepotBlockEntity.consumeItemAcrossDepots(level, corePos, depotRange, needed)
                || consumeFromNearbyContainers(level, corePos, needed, 14)
                || consumeFromNearbyAllyPlayers(level, corePos, core, needed, 48.0D);

        if (hasMaterial) {
            // Return old replaced block to SupplyDepot on Upgrade-in-Place (never return temporary scaffold!)
            if (task.replaceSolid && !existingState.isAir() && !existingState.canBeReplaced() && !isScaffold && !creativeNearby) {
                Item oldItem = existingState.getBlock().asItem();
                if (oldItem != null && oldItem != Items.AIR) {
                    SupplyDepotBlockEntity.returnItemToDepots(level, corePos, depotRange, new ItemStack(oldItem));
                }
            }
            BlockState toPlace = task.state;
            if (toPlace.getBlock() instanceof UndergroundCableBlock) {
                toPlace = toPlace.setValue(UndergroundCableBlock.RISER, UndergroundCableBlock.shouldBeRiser(level, task.pos));
            }
            level.setBlock(task.pos, toPlace, 3);
            BlockEntity placedBe = level.getBlockEntity(task.pos);
            if (placedBe instanceof ShieldGateBlockEntity gate) {
                BaseCoreBlockEntity targetCore = core != null ? core : ShieldGateBlockEntity.findNearestCore(level, task.pos, 64.0D);
                if (targetCore != null) {
                    gate.linkToCore(targetCore);
                }
                gate.rebuildGateFrame();
            } else if (placedBe instanceof PowerRelayPoleBlockEntity pole) {
                pole.assembleMultiblock();
            } else if (placedBe instanceof PowerPylonBlockEntity pylon) {
                pylon.assembleMultiblock();
            } else if (placedBe instanceof RelicGeneratorBlockEntity relic) {
                relic.assembleMultiblock();
            } else if (placedBe instanceof SporeVivariumBlockEntity vivarium) {
                vivarium.assembleMultiblock();
            } else if (placedBe instanceof DecontaminationChamberBlockEntity chamber) {
                chamber.assembleMultiblock(level);
            } else if (placedBe instanceof DroneHangarBlockEntity hangar) {
                hangar.assembleMultiblock();
            } else if (placedBe instanceof SensorRadarBlockEntity radar) {
                radar.assembleMultiblock();
            } else if (placedBe instanceof HoloTacticalTableBlockEntity table) {
                table.assembleMultiblock();
            } else if (placedBe instanceof CoreCoolingUnitBlockEntity cooler) {
                cooler.assembleMultiblock();
            }
            level.playSound(null, task.pos, SoundEvents.STONE_PLACE, SoundSource.BLOCKS, 0.6F, 1.2F);
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK,
                    task.pos.getX() + 0.5, task.pos.getY() + 0.5, task.pos.getZ() + 0.5,
                    6, 0.25, 0.25, 0.25, 0.04);
        } else {
            // Re-queue at back so missing one block never stalls the rest of the structure!
            task.progress = 0;
            task.progressFrac = 0.0F;
            task.stallRetries++;
            if (task.stallRetries <= 12) {
                queue.addLast(task);
            }
        }
        syncQueueToNearbyAllies(level, corePos);
    }

    private void syncQueueToNearbyAllies(ServerLevel level, BlockPos corePos) {
        BaseCoreBlockEntity core = level.getBlockEntity(corePos) instanceof BaseCoreBlockEntity c ? c : null;
        List<BlockPos> remaining = getQueuedPositions();
        NexusPackets.DroneQueueSyncPayload pkt = new NexusPackets.DroneQueueSyncPayload(corePos, remaining);
        for (ServerPlayer sp : level.getEntitiesOfClass(ServerPlayer.class, new AABB(corePos).inflate(96.0D))) {
            if (core == null || core.isOwnerOrAlly(sp.getUUID()) || sp.isCreative()) {
                PacketDistributor.sendToPlayer(sp, pkt);
            }
        }
    }

    public static boolean hasNearbyCreativeAlly(ServerLevel level, BlockPos center, @Nullable BaseCoreBlockEntity core, double radius) {
        for (ServerPlayer sp : level.getEntitiesOfClass(ServerPlayer.class, new AABB(center).inflate(radius))) {
            if (sp.isCreative() && (core == null || core.isOwnerOrAlly(sp.getUUID()))) {
                return true;
            }
        }
        return false;
    }

    private static boolean consumeFromNearbyAllyPlayers(ServerLevel level, BlockPos center, @Nullable BaseCoreBlockEntity core, Item target, double radius) {
        for (ServerPlayer sp : level.getEntitiesOfClass(ServerPlayer.class, new AABB(center).inflate(radius))) {
            if (core != null && !core.isOwnerOrAlly(sp.getUUID())) continue;
            var inv = sp.getInventory();
            for (int i = 0; i < inv.getContainerSize(); i++) {
                ItemStack s = inv.getItem(i);
                if (!s.isEmpty() && s.is(target)) {
                    s.shrink(1);
                    inv.setChanged();
                    return true;
                }
            }
        }
        return false;
    }

    private boolean consumeFromNearbyContainers(ServerLevel level, BlockPos center, Item target, int radius) {
        long now = level.getGameTime();
        if (cachedContainers.isEmpty() || now - lastContainerScanTick >= CONTAINER_SCAN_COOLDOWN_TICKS) {
            refreshContainerCache(level, center, radius, now);
        }
        if (tryConsumeFromCachedContainers(level, target)) {
            return true;
        }
        // On cache miss, allow a throttled single refresh (1s floor) in case a player placed a new chest
        if (now - lastContainerScanTick >= CONTAINER_MISS_REFRESH_MIN_TICKS) {
            refreshContainerCache(level, center, radius, now);
            return tryConsumeFromCachedContainers(level, target);
        }
        return false;
    }

    private void refreshContainerCache(ServerLevel level, BlockPos center, int radius, long now) {
        lastContainerScanTick = now;
        cachedContainers.clear();
        int minCx = (center.getX() - radius) >> 4;
        int maxCx = (center.getX() + radius) >> 4;
        int minCz = (center.getZ() - radius) >> 4;
        int maxCz = (center.getZ() + radius) >> 4;
        int cy = center.getY();
        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) continue;
                for (Map.Entry<BlockPos, BlockEntity> entry : chunk.getBlockEntities().entrySet()) {
                    BlockEntity be = entry.getValue();
                    if (be == null || be.isRemoved() || !(be instanceof Container)) continue;
                    BlockPos bp = entry.getKey();
                    if (Math.abs(bp.getX() - center.getX()) > radius
                            || Math.abs(bp.getZ() - center.getZ()) > radius
                            || Math.abs(bp.getY() - cy) > 4) {
                        continue;
                    }
                    cachedContainers.add(bp.immutable());
                }
            }
        }
    }

    private boolean tryConsumeFromCachedContainers(ServerLevel level, Item target) {
        Iterator<BlockPos> it = cachedContainers.iterator();
        while (it.hasNext()) {
            BlockPos bp = it.next();
            if (!level.isLoaded(bp)) continue;
            BlockEntity be = level.getBlockEntity(bp);
            if (be == null || be.isRemoved() || !(be instanceof Container c)) {
                it.remove();
                continue;
            }
            for (int i = 0; i < c.getContainerSize(); i++) {
                ItemStack s = c.getItem(i);
                if (!s.isEmpty() && s.is(target)) {
                    s.shrink(1);
                    c.setChanged();
                    return true;
                }
            }
        }
        return false;
    }

    // === RTS Turret Placement Tasks ===

    public static final class TurretTask {
        public final BlockPos pos;
        public final ResourceLocation turretId;
        public final ResourceLocation gunItemId;
        public final String gunId;
        @Nullable
        public final UUID ownerId;
        public int progress;
        public final int required;
        public int stallRetries;

        public TurretTask(BlockPos pos, ResourceLocation turretId, ResourceLocation gunItemId,
                          String gunId, @Nullable UUID ownerId, int required) {
            this.pos = pos.immutable();
            this.turretId = turretId;
            this.gunItemId = gunItemId;
            this.gunId = gunId != null ? gunId : "";
            this.ownerId = ownerId;
            this.progress = 0;
            this.required = Math.max(8, required);
            this.stallRetries = 0;
        }
    }

    private final Deque<TurretTask> turretQueue = new ArrayDeque<>();

    public boolean enqueueTurret(BlockPos pos, ResourceLocation turretId, ResourceLocation gunItemId,
                                 String gunId, @Nullable UUID ownerId, int ticks) {
        if (turretQueue.size() >= 64) return false;
        BlockPos imm = pos.immutable();
        for (TurretTask existing : turretQueue) {
            if (existing.pos.equals(imm)) return false;
        }
        turretQueue.addLast(new TurretTask(imm, turretId, gunItemId, gunId, ownerId, ticks));
        return true;
    }

    private void tickTurretQueue(ServerLevel level, BlockPos corePos) {
        TurretTask task = turretQueue.peekFirst();
        if (task == null) return;
        BaseCoreBlockEntity core = level.getBlockEntity(corePos) instanceof BaseCoreBlockEntity c ? c : null;
        boolean creativeNearby = hasNearbyCreativeAlly(level, corePos, core, 64.0D);
        int hangarBuilders = DroneHangarBlockEntity.countDockedBuilders(level, corePos, 96.0D);
        int step = creativeNearby ? 3 : Math.max(1, Math.min(4, hangarBuilders));

        task.progress += step;
        if (task.progress < task.required) return;
        turretQueue.pollFirst();

        ItemStack gunStack;
        boolean ready;
        if (creativeNearby) {
            gunStack = TaczTurretsCompat.buildGunStack(task.gunItemId, task.gunId);
            ready = true;
        } else {
            double depotRange = core != null ? Math.max(32.0D, core.getShieldRadius() + 16.0D) : 32.0D;
            Item turretItem = TaczTurretsCompat.findMatchingTurretItem(task.turretId);
            boolean hasTurret = turretItem == null
                    || SupplyDepotBlockEntity.consumeItemAcrossDepots(level, corePos, depotRange, turretItem)
                    || consumeFromNearbyContainers(level, corePos, turretItem, 14)
                    || consumeFromNearbyAllyPlayers(level, corePos, core, turretItem, 48.0D);
            gunStack = hasTurret
                    ? consumeMatchingGun(level, corePos, core, depotRange, task.gunItemId, task.gunId)
                    : ItemStack.EMPTY;
            ready = hasTurret && !gunStack.isEmpty();
            if (hasTurret && gunStack.isEmpty() && turretItem != null) {
                SupplyDepotBlockEntity.returnItemToDepots(level, corePos, depotRange, new ItemStack(turretItem));
            }
        }

        if (ready && TaczTurretsCompat.spawnAndEquipTurret(level, task.pos, task.turretId, gunStack, task.ownerId, core)) {
            level.playSound(null, task.pos, SoundEvents.ANVIL_PLACE, SoundSource.BLOCKS, 0.7F, 1.1F);
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK,
                    task.pos.getX() + 0.5, task.pos.getY() + 0.5, task.pos.getZ() + 0.5,
                    12, 0.35, 0.35, 0.35, 0.05);
        } else if (!ready) {
            task.progress = 0;
            task.stallRetries++;
            if (task.stallRetries <= 12) {
                turretQueue.addLast(task);
            }
        }
        syncQueueToNearbyAllies(level, corePos);
    }

    private static ItemStack consumeMatchingGun(ServerLevel level, BlockPos corePos, @Nullable BaseCoreBlockEntity core,
                                              double depotRange, ResourceLocation gunItemId, String gunId) {
        for (SupplyDepotBlockEntity depot : SupplyDepotBlockEntity.findDepotsNear(level, corePos, depotRange)) {
            for (IItemHandler handler : depot.collectHandlers(level)) {
                for (int s = 0; s < handler.getSlots(); s++) {
                    ItemStack peek = handler.getStackInSlot(s);
                    if (TaczTurretsCompat.matchesGun(peek, gunItemId, gunId)) {
                        ItemStack ext = handler.extractItem(s, 1, false);
                        if (!ext.isEmpty()) return ext;
                    }
                }
            }
        }
        for (ServerPlayer sp : level.getEntitiesOfClass(ServerPlayer.class, new AABB(corePos).inflate(48.0D))) {
            if (core != null && !core.isOwnerOrAlly(sp.getUUID())) continue;
            var inv = sp.getInventory();
            for (int i = 0; i < inv.getContainerSize(); i++) {
                ItemStack s = inv.getItem(i);
                if (TaczTurretsCompat.matchesGun(s, gunItemId, gunId)) {
                    ItemStack taken = s.split(1);
                    inv.setChanged();
                    return taken;
                }
            }
        }
        return ItemStack.EMPTY;
    }

    private void saveTurretQueue(CompoundTag tag) {
        ListTag list = new ListTag();
        for (TurretTask tt : turretQueue) {
            CompoundTag ct = new CompoundTag();
            ct.putInt("X", tt.pos.getX());
            ct.putInt("Y", tt.pos.getY());
            ct.putInt("Z", tt.pos.getZ());
            ct.putString("Turret", tt.turretId.toString());
            ct.putString("GunItem", tt.gunItemId.toString());
            ct.putString("GunId", tt.gunId);
            if (tt.ownerId != null) ct.putUUID("Owner", tt.ownerId);
            ct.putInt("Prog", tt.progress);
            ct.putInt("Req", tt.required);
            list.add(ct);
        }
        tag.put("DroneTurretQueue", list);
    }

    private void loadTurretQueue(CompoundTag tag) {
        turretQueue.clear();
        if (!tag.contains("DroneTurretQueue", Tag.TAG_LIST)) return;
        ListTag list = tag.getList("DroneTurretQueue", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag ct = list.getCompound(i);
            BlockPos p = new BlockPos(ct.getInt("X"), ct.getInt("Y"), ct.getInt("Z"));
            ResourceLocation tid = ResourceLocation.tryParse(ct.getString("Turret"));
            ResourceLocation gidItem = ResourceLocation.tryParse(ct.getString("GunItem"));
            if (tid == null || gidItem == null) continue;
            UUID owner = ct.hasUUID("Owner") ? ct.getUUID("Owner") : null;
            TurretTask tt = new TurretTask(p, tid, gidItem, ct.getString("GunId"), owner, ct.getInt("Req"));
            tt.progress = ct.getInt("Prog");
            turretQueue.addLast(tt);
        }
    }
}
