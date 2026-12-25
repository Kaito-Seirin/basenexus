package com.basenexus.block;

import com.basenexus.compat.TaczTurretsCompat;
import com.basenexus.entity.NexusDroneEntity;
import com.basenexus.network.NexusPackets;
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
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.network.PacketDistributor;

import javax.annotation.Nullable;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Очередь дронов-строителей BaseNexus v8.0.
 * - Поддерживает обычную постройку и Upgrade-in-Place (замену стен T1->T2->T3 с возвратом старого блока на склад).
 * - В Survival берёт реальные блоки из SupplyDepotBlockEntity (Create Vault, Sophisticated Storage, сундуки)
 *   или инвентаря союзника. Если ресурса нет — задача откладывается в конец очереди, не блокируя стройку!
 */
public final class DroneBuildQueue {
    public static final int DEFAULT_BUILD_TICKS = 14;

    public static final class BuildTask {
        public final BlockPos pos;
        public final BlockState state;
        public final boolean replaceSolid; // true for Upgrade-in-Place
        public int progress;
        public final int required;
        public int stallRetries;

        public BuildTask(BlockPos pos, BlockState state, int required, boolean replaceSolid) {
            this.pos = pos;
            this.state = state;
            this.replaceSolid = replaceSolid;
            this.progress = 0;
            this.required = Math.max(4, required);
            this.stallRetries = 0;
        }
    }

    private final Deque<BuildTask> queue = new ArrayDeque<>();
    private final Map<UUID, BlockPos> claimedTasks = new HashMap<>();

    public boolean enqueue(BlockPos pos, BlockState state, int ticks) {
        return enqueue(pos, state, ticks, false);
    }

    public boolean enqueue(BlockPos pos, BlockState state, int ticks, boolean replaceSolid) {
        return enqueueWithScaffold(null, pos, state, ticks, replaceSolid);
    }

    public boolean enqueueWithScaffold(@Nullable ServerLevel sl, BlockPos pos, BlockState state, int ticks, boolean replaceSolid) {
        if (queue.size() >= 512) return false;
        BlockPos imm = pos.immutable();
        for (BuildTask existing : queue) {
            if (existing.pos.equals(imm)) {
                return false;
            }
        }
        queue.addLast(new BuildTask(imm, state, ticks, replaceSolid));
        // Automatically place glowing temporary construction scaffolding around above-ground tasks!
        if (sl != null && sl.isLoaded(imm) && sl.getBlockState(imm).isAir()
                && !(state.getBlock() instanceof UndergroundCableBlock)) {
            sl.setBlock(imm, com.basenexus.BaseNexusMod.CONSTRUCTION_SCAFFOLD_BLOCK.get().defaultBlockState(), 3);
        }
        return true;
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
        turretQueue.clear();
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
        turretQueue.clear();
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
            tt.putInt("Req", task.required);
            tt.putInt("Retries", task.stallRetries);
            list.add(tt);
        }
        tag.put("DroneBuildQueue", list);
        saveTurretQueue(tag);
    }

    public void load(CompoundTag tag, HolderLookup.Provider registries) {
        queue.clear();
        claimedTasks.clear();
        loadTurretQueue(tag);
        if (!tag.contains("DroneBuildQueue", Tag.TAG_LIST)) return;
        ListTag list = tag.getList("DroneBuildQueue", Tag.TAG_COMPOUND);
        for (int i = 0; i < list.size(); i++) {
            CompoundTag tt = list.getCompound(i);
            BlockPos p = new BlockPos(tt.getInt("X"), tt.getInt("Y"), tt.getInt("Z"));
            BlockState st = NbtUtils.readBlockState(BuiltInRegistries.BLOCK.asLookup(), tt.getCompound("State"));
            BuildTask task = new BuildTask(p, st, tt.getInt("Req"), tt.getBoolean("Rep"));
            task.progress = tt.getInt("Prog");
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
     */
    @Nullable
    public BuildTask claimTaskForDrone(UUID droneId) {
        BlockPos existingPos = claimedTasks.get(droneId);
        if (existingPos != null) {
            BuildTask existing = findTaskAt(existingPos);
            if (existing != null) {
                return existing;
            }
            claimedTasks.remove(droneId);
        }
        for (BuildTask candidate : queue) {
            if (!claimedTasks.containsValue(candidate.pos)) {
                claimedTasks.put(droneId, candidate.pos);
                return candidate;
            }
        }
        return null;
    }

    public void releaseClaim(UUID droneId) {
        claimedTasks.remove(droneId);
    }

    /**
     * Advances a specific builder drone's claimed task independently, enabling true N-x parallel construction.
     */
    public boolean advanceClaimedTask(ServerLevel level, BlockPos corePos, UUID droneId, int step) {
        BlockPos claimedPos = claimedTasks.get(droneId);
        if (claimedPos == null) return false;
        BuildTask task = findTaskAt(claimedPos);
        if (task == null) {
            claimedTasks.remove(droneId);
            return false;
        }
        task.progress += Math.max(1, step);
        if (task.progress < task.required) {
            return true;
        }
        queue.remove(task);
        claimedTasks.remove(droneId);
        BaseCoreBlockEntity core = level.getBlockEntity(corePos) instanceof BaseCoreBlockEntity c ? c : null;
        boolean creativeNearby = hasNearbyCreativeAlly(level, corePos, core, 64.0D);
        completeBuildTask(level, corePos, core, creativeNearby, task);
        return true;
    }

    private void pruneStaleClaims(ServerLevel level) {
        if (claimedTasks.isEmpty()) return;
        Iterator<Map.Entry<UUID, BlockPos>> it = claimedTasks.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, BlockPos> entry = it.next();
            if (findTaskAt(entry.getValue()) == null) {
                it.remove();
                continue;
            }
            var entity = level.getEntity(entry.getKey());
            if (!(entity instanceof NexusDroneEntity drone) || !drone.isAlive()
                    || drone.getRole() != NexusDroneEntity.Role.BUILDER) {
                it.remove();
            }
        }
    }

    public void tick(ServerLevel level, BlockPos corePos) {
        BaseCoreBlockEntity core = level.getBlockEntity(corePos) instanceof BaseCoreBlockEntity c ? c : null;
        boolean creativeNearby = hasNearbyCreativeAlly(level, corePos, core, 64.0D);

        if (level.getGameTime() % 100L == 0L && queue.size() < 64 && core != null && !core.isInoperable()) {
            AutoCableRouter.scanAndRouteUnconnected(level, core, creativeNearby);
        }

        pruneStaleClaims(level);

        BuildTask task = queue.peekFirst();
        if (task == null) {
            tickTurretQueue(level, corePos);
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

    private static boolean consumeFromNearbyContainers(ServerLevel level, BlockPos center, Item target, int radius) {
        for (int dx = -radius; dx <= radius; dx += 1) {
            for (int dy = -4; dy <= 4; dy++) {
                for (int dz = -radius; dz <= radius; dz += 1) {
                    BlockPos check = center.offset(dx, dy, dz);
                    if (!level.isLoaded(check)) continue;
                    BlockEntity be = level.getBlockEntity(check);
                    if (be instanceof Container c) {
                        for (int i = 0; i < c.getContainerSize(); i++) {
                            ItemStack s = c.getItem(i);
                            if (!s.isEmpty() && s.is(target)) {
                                s.shrink(1);
                                c.setChanged();
                                return true;
                            }
                        }
                    }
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
