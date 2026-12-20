package com.basenexus.block;

import com.basenexus.BaseNexusMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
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

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private final List<BlockPos> dummyPositions = new ArrayList<>();
    private final List<BlockPos> cachedDropTargets = new ArrayList<>();
    private boolean disassembling = false;
    private long lastTargetScanTick = -100L;

    private final class PoleEnergyStorage extends EnergyStorage {
        PoleEnergyStorage(int capacity, int throughput) {
            super(capacity, throughput, throughput);
        }

        @Override
        public int receiveEnergy(int maxReceive, boolean simulate) {
            int acc = super.receiveEnergy(maxReceive, simulate);
            if (!simulate && acc > 0) setChanged();
            return acc;
        }

        @Override
        public int extractEnergy(int maxExtract, boolean simulate) {
            int ext = super.extractEnergy(maxExtract, simulate);
            if (!simulate && ext > 0) setChanged();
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
        player.displayClientMessage(Component.literal(
                "§b[" + tier.defaultDisplayName + "] §fЗаряд: §e" + es.getEnergyStored()
                        + "/" + es.getMaxEnergyStored() + " FE §7| Пропуск: §a" + tier.throughput + " FE/t"
                        + " §7| Линий: §b" + getLinkedPoles().size() + " §7| Отводов: §e" + cachedDropTargets.size()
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
                    || nbe instanceof NexusDummyBlockEntity) {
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
        if (nbe instanceof BaseCoreBlockEntity
                || nbe instanceof DroneHangarBlockEntity
                || nbe instanceof SensorRadarBlockEntity
                || nbe instanceof SupplyDepotBlockEntity
                || nbe instanceof ShieldGateBlockEntity
                || nbe instanceof HoloTacticalTableBlockEntity
                || nbe instanceof TelemetryMonitorBlockEntity
                || nbe instanceof EnergyFloorPlateBlockEntity
                || nbe instanceof EnergyCableBlockEntity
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
        int rate = be.getTier().throughput;

        if (sl.getGameTime() - be.lastTargetScanTick >= 40L) {
            be.refreshDropTargets(sl);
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

        if (energy.getEnergyStored() <= 0) return;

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

    private boolean hasReceivingCoreOnly(ServerLevel sl) {
        return cachedDropTargets.size() == 1 && sl.getBlockEntity(cachedDropTargets.get(0)) instanceof BaseCoreBlockEntity;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("Energy", ensureEnergy().getEnergyStored());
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
