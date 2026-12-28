package com.basenexus.block;

import com.basenexus.BaseNexusMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.energy.EnergyStorage;
import net.neoforged.neoforge.energy.IEnergyStorage;
import software.bernie.geckolib.animatable.GeoBlockEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

import javax.annotation.Nullable;
import java.util.*;

/**
 * Физический узел воздушных линий электропередач (3 тира: LV, MV, HV).
 * Соединяется воздушными проводами с другими опорами и с постройками/кабелями/ядром/башнями.
 */
public class PowerRelayPoleBlockEntity extends BlockEntity implements GeoBlockEntity, IMultiblockMaster {
    private static final Map<Level, Set<BlockPos>> ACTIVE_POLES = Collections.synchronizedMap(new WeakHashMap<>());
    private static final VoxelShape MAST_SHAPE = Block.box(3, 0, 3, 13, 16, 13);
    private static final VoxelShape BASE_SHAPE = Block.box(1, 0, 1, 15, 16, 15);

    private static final int OVERLOAD_TRIP_TICKS = 300; // >15s sustained overload
    private static final int TRIP_COOLDOWN_TICKS = 200; // 10s disabled cooldown

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private final List<BlockPos> dummyPositions = new ArrayList<>();
    private final List<BlockPos> cachedDropTargets = new ArrayList<>();
    private boolean disassembling = false;
    private long lastTargetScanTick = -100L;
    private int receivedThisTick = 0;
    private int extractedThisTick = 0;
    private int overloadTicks = 0;
    private int trippedCooldownTicks = 0;
    private long lastOverloadWarnTick = -200L;

    private final class PoleEnergyStorage extends EnergyStorage {
        PoleEnergyStorage(int capacity, int throughput) {
            super(capacity, throughput, throughput);
        }

        @Override
        public boolean canReceive() {
            return trippedCooldownTicks <= 0 && super.canReceive();
        }

        @Override
        public boolean canExtract() {
            return trippedCooldownTicks <= 0 && super.canExtract();
        }

        @Override
        public int receiveEnergy(int maxReceive, boolean simulate) {
            if (trippedCooldownTicks > 0) return 0;
            int acc = super.receiveEnergy(maxReceive, simulate);
            if (!simulate && acc > 0) {
                receivedThisTick += acc;
                setChanged();
            }
            return acc;
        }

        @Override
        public int extractEnergy(int maxExtract, boolean simulate) {
            if (trippedCooldownTicks > 0) return 0;
            int ext = super.extractEnergy(maxExtract, simulate);
            if (!simulate && ext > 0) {
                extractedThisTick += ext;
                setChanged();
            }
            return ext;
        }

        void setStoredEnergy(int amount) {
            this.energy = Math.max(0, Math.min(this.capacity, amount));
        }
    }

    @Nullable
    private PoleEnergyStorage energy;

    public PowerRelayPoleBlockEntity(BlockPos pos, BlockState state) {
        super(BaseNexusMod.POWER_RELAY_POLE_BE.get(), pos, state);
    }

    public PoleTier getTier() {
        if (getBlockState().getBlock() instanceof PowerRelayPoleBlock poleBlock) {
            return poleBlock.getTier();
        }
        return PoleTier.MV;
    }

    public int getOverloadPct() {
        if (trippedCooldownTicks > 0) return 100;
        return Math.min(100, (overloadTicks * 100) / OVERLOAD_TRIP_TICKS);
    }

    public int getTrippedCooldownTicks() {
        return trippedCooldownTicks;
    }

    public void forceOverloadTrip(ServerLevel sl) {
        this.trippedCooldownTicks = TRIP_COOLDOWN_TICKS;
        this.overloadTicks = 0;
        this.receivedThisTick = 0;
        this.extractedThisTick = 0;
        double topY = worldPosition.getY() + getTier().fallbackAnchorY;
        sl.playSound(null, worldPosition, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 0.7F, 1.5F);
        sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, worldPosition.getX() + 0.5D, topY, worldPosition.getZ() + 0.5D, 25, 0.4, 0.4, 0.4, 0.12);
        sl.sendParticles(ParticleTypes.LARGE_SMOKE, worldPosition.getX() + 0.5D, topY, worldPosition.getZ() + 0.5D, 12, 0.25, 0.25, 0.25, 0.03);
        if (!isSuppressedForPrologue(sl, worldPosition)) {
            SelfDestructSequence.broadcastVoice(sl, worldPosition, 64.0D, "basenexus.sd.voice.err_pole_overload");
        }
        setChanged();
        sl.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    private PoleEnergyStorage ensureEnergy() {
        if (energy == null) {
            PoleTier tier = getTier();
            energy = new PoleEnergyStorage(tier.capacity, tier.throughput);
        }
        return energy;
    }

    public IEnergyStorage getEnergyStorage() {
        return ensureEnergy();
    }

    public double getWireRange() {
        return getTier().wireRange;
    }

    public double getDropRange() {
        return getTier() == PoleTier.HV ? 24.0D : 16.0D;
    }

    public List<BlockPos> getCachedDropTargets() {
        return cachedDropTargets;
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null) {
            ACTIVE_POLES.computeIfAbsent(level, k -> Collections.synchronizedSet(new HashSet<>())).add(worldPosition.immutable());
        }
    }

    @Override
    public void setRemoved() {
        if (level != null) {
            Set<BlockPos> set = ACTIVE_POLES.get(level);
            if (set != null) set.remove(worldPosition);
        }
        super.setRemoved();
    }

    public void assembleMultiblock() {
        if (!(level instanceof ServerLevel sl)) return;
        PoleTier tier = getTier();
        MultiblockHelper.disassembleBox(sl, dummyPositions);
        if (tier.baseRadiusXZ > 0) {
            // 3x3 base (y=0..baseHeightMaxY) + central mast (y=baseHeightMaxY+1..maxYOffset)
            for (int dx = -tier.baseRadiusXZ; dx <= tier.baseRadiusXZ; dx++) {
                for (int dy = 0; dy <= tier.baseHeightMaxY; dy++) {
                    for (int dz = -tier.baseRadiusXZ; dz <= tier.baseRadiusXZ; dz++) {
                        if (dx == 0 && dy == 0 && dz == 0) continue;
                        placeDummyAt(sl, worldPosition.offset(dx, dy, dz));
                    }
                }
            }
            for (int dy = tier.baseHeightMaxY + 1; dy <= tier.maxYOffset; dy++) {
                placeDummyAt(sl, worldPosition.offset(0, dy, 0));
            }
        } else {
            for (int dy = 1; dy <= tier.maxYOffset; dy++) {
                placeDummyAt(sl, worldPosition.offset(0, dy, 0));
            }
        }
        setChanged();
    }

    private void placeDummyAt(ServerLevel sl, BlockPos dp) {
        BlockState bs = sl.getBlockState(dp);
        if (bs.isAir() || bs.canBeReplaced() || bs.getBlock() instanceof NexusDummyBlock) {
            sl.setBlock(dp, BaseNexusMod.NEXUS_DUMMY_BLOCK.get().defaultBlockState(), Block.UPDATE_ALL);
            if (sl.getBlockEntity(dp) instanceof NexusDummyBlockEntity dummy) {
                dummy.setMasterPos(worldPosition);
            }
            dummyPositions.add(dp.immutable());
        }
    }

    public void disassembleMultiblock() {
        if (!(level instanceof ServerLevel sl) || disassembling) return;
        disassembling = true;
        try {
            MultiblockHelper.disassembleBox(sl, dummyPositions);
        } finally {
            disassembling = false;
        }
    }

    @Override
    public VoxelShape getDummyShape(BlockPos dummyPos, BlockState state, BlockGetter lvl, CollisionContext ctx) {
        return dummyPos.getY() <= worldPosition.getY() + getTier().baseHeightMaxY ? BASE_SHAPE : MAST_SHAPE;
    }

    @Override
    public void onDummyBroken(BlockPos dummyPos) {
        if (disassembling || !(level instanceof ServerLevel sl)) return;
        if (dummyPositions.contains(dummyPos)) {
            disassembleMultiblock();
            sl.destroyBlock(worldPosition, true);
        }
    }

    @Override
    public InteractionResult onDummyUseWithoutItem(Player player, BlockHitResult hit) {
        if (level != null && !level.isClientSide) {
            sendStatusMessage(player);
        }
        return InteractionResult.sidedSuccess(level != null && level.isClientSide);
    }

    public void sendStatusMessage(Player player) {
        PoleTier tier = getTier();
        IEnergyStorage es = getEnergyStorage();
        String overloadInfo = "";
        if (trippedCooldownTicks > 0) {
            overloadInfo = " §c| ОТКЛЮЧЕНА (" + ((trippedCooldownTicks + 19) / 20) + "с)";
        } else if (overloadTicks > 0) {
            int pct = Math.min(100, (overloadTicks * 100) / OVERLOAD_TRIP_TICKS);
            overloadInfo = " §c| ПЕРЕГРУЗКА " + pct + "%";
        }
        player.displayClientMessage(Component.literal(
                "§b[" + tier.defaultDisplayName + "] §fЗаряд: §e" + es.getEnergyStored()
                        + "/" + es.getMaxEnergyStored() + " FE §7| Пропуск: §a" + tier.throughput + " FE/t"
                        + " §7| Линий: §b" + getLinkedPoles().size() + " §7| Отводов: §e" + cachedDropTargets.size()
                        + overloadInfo
        ), true);
    }

    public static List<BlockPos> getAllPoles(Level level) {
        Set<BlockPos> set = ACTIVE_POLES.get(level);
        if (set == null || set.isEmpty()) return List.of();
        synchronized (set) {
            return new ArrayList<>(set);
        }
    }

    public List<BlockPos> getLinkedPoles() {
        if (level == null) return List.of();
        double myRange = getWireRange();
        List<BlockPos> links = new ArrayList<>();
        for (BlockPos otherPos : getAllPoles(level)) {
            if (otherPos.equals(worldPosition) || !level.isLoaded(otherPos)) continue;
            if (level.getBlockEntity(otherPos) instanceof PowerRelayPoleBlockEntity other) {
                double maxRange = Math.min(myRange, other.getWireRange());
                if (otherPos.distSqr(worldPosition) <= maxRange * maxRange) {
                    links.add(otherPos);
                }
            }
        }
        return links;
    }

    private void refreshDropTargets(ServerLevel sl) {
        lastTargetScanTick = sl.getGameTime();
        List<BlockPos> found = new ArrayList<>();
        int r = (int) Math.ceil(getDropRange());
        double maxSq = getDropRange() * getDropRange();
        BlockPos min = worldPosition.offset(-r, -6, -r);
        BlockPos max = worldPosition.offset(r, 6, r);
        for (BlockPos bp : BlockPos.betweenClosed(min, max)) {
            if (bp.equals(worldPosition) || !sl.isLoaded(bp)) continue;
            if (bp.distSqr(worldPosition) > maxSq) continue;
            BlockEntity nbe = sl.getBlockEntity(bp);
            if (nbe == null || nbe instanceof PowerRelayPoleBlockEntity || nbe instanceof PowerPylonBlockEntity
                    || nbe instanceof NexusDummyBlockEntity || nbe instanceof EnergyCableBlockEntity) {
                continue;
            }
            if (isConnectableTarget(sl, bp, nbe)) {
                found.add(bp.immutable());
                if (found.size() >= 16) break;
            }
        }
        if (!found.equals(cachedDropTargets)) {
            cachedDropTargets.clear();
            cachedDropTargets.addAll(found);
            setChanged();
            sl.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    private static boolean isConnectableTarget(ServerLevel sl, BlockPos bp, BlockEntity nbe) {
        if (nbe instanceof EnergyCableBlockEntity) return false;
        if (nbe instanceof BaseCoreBlockEntity
                || nbe instanceof DroneHangarBlockEntity
                || nbe instanceof SensorRadarBlockEntity
                || nbe instanceof SupplyDepotBlockEntity
                || nbe instanceof ShieldGateBlockEntity
                || nbe instanceof HoloTacticalTableBlockEntity
                || nbe instanceof TelemetryMonitorBlockEntity
                || nbe instanceof EnergyFloorPlateBlockEntity
                || nbe instanceof NexusCapacitorBlockEntity
                || nbe instanceof EnergyCollectorBlockEntity
                || nbe instanceof RelicGeneratorBlockEntity) {
            return true;
        }
        Block b = sl.getBlockState(bp).getBlock();
        if (b instanceof TurretPedestalBlock) return true;
        IEnergyStorage cap = sl.getCapability(Capabilities.EnergyStorage.BLOCK, bp, Direction.UP);
        return cap != null;
    }

    public static void tickServer(Level level, BlockPos pos, BlockState state, PowerRelayPoleBlockEntity be) {
        if (!(level instanceof ServerLevel sl)) return;
        PoleEnergyStorage energy = be.ensureEnergy();
        PoleTier tier = be.getTier();
        int rate = tier.throughput;

        if (sl.getGameTime() - be.lastTargetScanTick >= 40L) {
            be.refreshDropTargets(sl);
        }

        if (be.trippedCooldownTicks > 0) {
            be.trippedCooldownTicks--;
            be.receivedThisTick = 0;
            be.extractedThisTick = 0;
            if (be.trippedCooldownTicks % 10 == 0) {
                double topY = pos.getY() + tier.fallbackAnchorY;
                sl.sendParticles(ParticleTypes.SMOKE, pos.getX() + 0.5D, topY, pos.getZ() + 0.5D, 3, 0.15, 0.15, 0.15, 0.02);
                sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, pos.getX() + 0.5D, topY, pos.getZ() + 0.5D, 2, 0.2, 0.2, 0.2, 0.03);
            }
            if (be.trippedCooldownTicks == 0) {
                be.setChanged();
            }
            return;
        }

        // 1. Pull FE from adjacent blocks AND nearby generators/cores (via overhead drop-lines)
        if (energy.getEnergyStored() < energy.getMaxEnergyStored()) {
            for (Direction dir : Direction.values()) {
                BlockPos adj = pos.relative(dir);
                if (!sl.isLoaded(adj)) continue;
                BlockEntity adjBe = sl.getBlockEntity(adj);
                if (adjBe instanceof PowerRelayPoleBlockEntity || adjBe instanceof EnergyCableBlockEntity
                        || adjBe instanceof NexusDummyBlockEntity) {
                    continue;
                }
                IEnergyStorage src = sl.getCapability(Capabilities.EnergyStorage.BLOCK, adj, dir.getOpposite());
                if (src != null && src.canExtract()) {
                    int want = Math.min(rate, energy.getMaxEnergyStored() - energy.getEnergyStored());
                    int pulled = src.extractEnergy(want, false);
                    if (pulled > 0) energy.receiveEnergy(pulled, false);
                }
            }
            for (BlockPos targetPos : be.cachedDropTargets) {
                if (energy.getEnergyStored() >= energy.getMaxEnergyStored()) break;
                if (!sl.isLoaded(targetPos)) continue;
                BlockEntity tbe = sl.getBlockEntity(targetPos);
                if (tbe instanceof EnergyCollectorBlockEntity || tbe instanceof RelicGeneratorBlockEntity
                        || (tbe instanceof BaseCoreBlockEntity core && !core.isInoperable() && !be.hasReceivingCoreOnly(sl))) {
                    IEnergyStorage src = sl.getCapability(Capabilities.EnergyStorage.BLOCK, targetPos, Direction.UP);
                    if (src != null && src.canExtract()) {
                        // Only pull from Core if another pole or consumer needs power (avoid draining core pointlessly)
                        if (tbe instanceof BaseCoreBlockEntity && energy.getEnergyStored() > energy.getMaxEnergyStored() / 2) {
                            continue;
                        }
                        int want = Math.min(rate / 2, energy.getMaxEnergyStored() - energy.getEnergyStored());
                        int pulled = src.extractEnergy(want, false);
                        if (pulled > 0) energy.receiveEnergy(pulled, false);
                    }
                }
            }
        }

        if (energy.getEnergyStored() > 0) {
            // 2. Push FE to adjacent blocks (cables/machines/pedestals)
            for (Direction dir : Direction.values()) {
                if (energy.getEnergyStored() <= 0) break;
                BlockPos adj = pos.relative(dir);
                if (!sl.isLoaded(adj)) continue;
                BlockEntity adjBe = sl.getBlockEntity(adj);
                if (adjBe instanceof PowerRelayPoleBlockEntity || adjBe instanceof NexusDummyBlockEntity) continue;
                IEnergyStorage target = sl.getCapability(Capabilities.EnergyStorage.BLOCK, adj, dir.getOpposite());
                if (target != null && target.canReceive()) {
                    int toSend = Math.min(rate, energy.getEnergyStored());
                    int acc = target.receiveEnergy(toSend, false);
                    if (acc > 0) energy.extractEnergy(acc, false);
                }
            }

            // 3. Push FE via drop-lines to connected buildings (hangar, radar, depot, pedestal, gates, cables, core)
            for (BlockPos targetPos : be.cachedDropTargets) {
                if (energy.getEnergyStored() <= 0) break;
                if (!sl.isLoaded(targetPos)) continue;
                BlockEntity tbe = sl.getBlockEntity(targetPos);
                if (tbe instanceof EnergyCollectorBlockEntity || tbe instanceof RelicGeneratorBlockEntity) continue;
                IEnergyStorage target = sl.getCapability(Capabilities.EnergyStorage.BLOCK, targetPos, Direction.UP);
                if (target != null && target.canReceive()) {
                    int toSend = Math.min(rate, energy.getEnergyStored());
                    int acc = target.receiveEnergy(toSend, false);
                    if (acc > 0) energy.extractEnergy(acc, false);
                }
            }

            // 4. Equalize FE across overhead wires to neighboring poles
            if (sl.getGameTime() % 2L == 0L && energy.getEnergyStored() > 20) {
                for (BlockPos otherPos : be.getLinkedPoles()) {
                    if (!sl.isLoaded(otherPos)) continue;
                    if (sl.getBlockEntity(otherPos) instanceof PowerRelayPoleBlockEntity other) {
                        PoleEnergyStorage otherEnergy = other.ensureEnergy();
                        int diff = energy.getEnergyStored() - otherEnergy.getEnergyStored();
                        if (diff > 20) {
                            int send = Math.min(Math.min(rate, other.getTier().throughput), diff / 2);
                            int acc = otherEnergy.receiveEnergy(send, false);
                            if (acc > 0) energy.extractEnergy(acc, false);
                        }
                    }
                }
            }
        }

        // 5. Real Pole Overload detection for LV (power_pole_wooden) and MV (power_relay_pole) — NEVER HV
        int tickFlow = Math.max(be.receivedThisTick, be.extractedThisTick);
        be.receivedThisTick = 0;
        be.extractedThisTick = 0;

        int overloadThreshold = (int) Math.ceil(rate * 1.15D);
        if ((tier == PoleTier.LV || tier == PoleTier.MV) && tickFlow > overloadThreshold) {
            be.overloadTicks++;
            double topY = pos.getY() + tier.fallbackAnchorY;
            if (sl.getGameTime() % 4L == 0L) {
                sl.sendParticles(ParticleTypes.SMOKE, pos.getX() + 0.5D, topY, pos.getZ() + 0.5D, 3, 0.18, 0.18, 0.18, 0.02);
                sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, pos.getX() + 0.5D, topY, pos.getZ() + 0.5D, 4, 0.22, 0.22, 0.22, 0.04);
            }
            if (sl.getGameTime() - be.lastOverloadWarnTick >= 200L) {
                be.lastOverloadWarnTick = sl.getGameTime();
                be.warnNearbyAllies(sl, pos, "§cПерегрузка опоры ЛЭП — замените на СН/ВН!");
            }
            if (be.overloadTicks > OVERLOAD_TRIP_TICKS) {
                be.trippedCooldownTicks = TRIP_COOLDOWN_TICKS;
                be.overloadTicks = 0;
                sl.sendParticles(ParticleTypes.SMOKE, pos.getX() + 0.5D, topY, pos.getZ() + 0.5D, 14, 0.35, 0.35, 0.35, 0.04);
                sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, pos.getX() + 0.5D, topY, pos.getZ() + 0.5D, 18, 0.4, 0.4, 0.4, 0.08);
                sl.playSound(null, pos, SoundEvents.REDSTONE_TORCH_BURNOUT, SoundSource.BLOCKS, 0.9F, 0.85F);
                sl.playSound(null, pos, BaseNexusMod.SHIELD_DISABLE_SOUND.get(), SoundSource.BLOCKS, 0.4F, 0.9F);
                be.lastOverloadWarnTick = sl.getGameTime();
                be.warnNearbyAllies(sl, pos, "§cПерегрузка опоры ЛЭП — передача отключена на 10с! Замените на СН/ВН!");
                if (!isSuppressedForPrologue(sl, pos)) {
                    SelfDestructSequence.broadcastVoice(sl, pos, 64.0D, "basenexus.sd.voice.err_pole_overload");
                }
                be.setChanged();
            }
        } else if (be.overloadTicks > 0) {
            be.overloadTicks = Math.max(0, be.overloadTicks - 2);
        }
    }

    private static boolean isSuppressedForPrologue(ServerLevel sl, BlockPos pos) {
        if (com.basenexus.prologue.PrologueSavedData.isPrologueActive(sl)) return true;
        BaseCoreBlockEntity core = BaseCoreRegistry.findNearestCore(sl, pos, 64.0D);
        return core != null && core.isPrologueSiteCore(sl);
    }

    private void warnNearbyAllies(ServerLevel sl, BlockPos pos, String message) {
        if (isSuppressedForPrologue(sl, pos)) return;
        BaseCoreBlockEntity core = BaseCoreRegistry.findNearestCore(sl, pos, 64.0D);
        Component msg = Component.literal(message);
        for (Player p : sl.getEntitiesOfClass(Player.class, new AABB(pos).inflate(28.0D))) {
            if (core == null || core.isOwnerOrAlly(p.getUUID())) {
                p.displayClientMessage(msg, true);
            }
        }
    }

    private boolean hasReceivingCoreOnly(ServerLevel sl) {
        return cachedDropTargets.size() == 1 && sl.getBlockEntity(cachedDropTargets.get(0)) instanceof BaseCoreBlockEntity;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("Energy", ensureEnergy().getEnergyStored());
        tag.putInt("OverloadTicks", overloadTicks);
        tag.putInt("TrippedCooldown", trippedCooldownTicks);
        MultiblockHelper.saveDummies(tag, dummyPositions);
        net.minecraft.nbt.ListTag dropList = new net.minecraft.nbt.ListTag();
        for (BlockPos p : cachedDropTargets) {
            dropList.add(new net.minecraft.nbt.IntArrayTag(new int[]{p.getX(), p.getY(), p.getZ()}));
        }
        tag.put("DropTargets", dropList);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("Energy")) {
            ensureEnergy().setStoredEnergy(tag.getInt("Energy"));
        }
        overloadTicks = tag.getInt("OverloadTicks");
        trippedCooldownTicks = tag.getInt("TrippedCooldown");
        MultiblockHelper.loadDummies(tag, dummyPositions);
        cachedDropTargets.clear();
        if (tag.contains("DropTargets", net.minecraft.nbt.Tag.TAG_LIST)) {
            net.minecraft.nbt.ListTag list = tag.getList("DropTargets", net.minecraft.nbt.Tag.TAG_INT_ARRAY);
            for (int i = 0; i < list.size(); i++) {
                int[] arr = list.getIntArray(i);
                if (arr.length == 3) {
                    cachedDropTargets.add(new BlockPos(arr[0], arr[1], arr[2]));
                }
            }
        }
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        saveAdditional(tag, registries);
        return tag;
    }

    @Nullable
    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "pole_ctrl", 5, state -> {
            String animName = "animation." + getTier().id + ".idle";
            return state.setAndContinue(RawAnimation.begin().thenLoop(animName));
        }));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }
}
