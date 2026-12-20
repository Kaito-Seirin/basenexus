package com.basenexus.block;

import com.basenexus.BaseNexusMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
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


public class PowerPylonBlockEntity extends BlockEntity implements GeoBlockEntity, IMultiblockMaster {
    private static final RawAnimation ANIM_IDLE = RawAnimation.begin().thenLoop("animation.power_pylon.idle");
    public static final double PYLON_LINK_RANGE = 24.0D;
    public static final int CAPACITY = 25_000;
    public static final int TRANSFER_RATE = 10_000;

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private final List<BlockPos> dummyPositions = new ArrayList<>();
    private boolean disassembling = false;

    private static final class PylonEnergyStorage extends EnergyStorage {
        private final Runnable onChanged;

        PylonEnergyStorage(Runnable onChanged) {
            super(CAPACITY, TRANSFER_RATE, TRANSFER_RATE);
            this.onChanged = onChanged;
        }

        @Override
        public int receiveEnergy(int toReceive, boolean simulate) {
            int res = super.receiveEnergy(toReceive, simulate);
            if (!simulate && res > 0) onChanged.run();
            return res;
        }

        @Override
        public int extractEnergy(int toExtract, boolean simulate) {
            int res = super.extractEnergy(toExtract, simulate);
            if (!simulate && res > 0) onChanged.run();
            return res;
        }

        void setStoredEnergy(int amount) {
            this.energy = Math.max(0, Math.min(this.capacity, amount));
        }
    }

    private final PylonEnergyStorage storage = new PylonEnergyStorage(this::setChanged);

    public PowerPylonBlockEntity(BlockPos pos, BlockState state) {
        super(BaseNexusMod.POWER_PYLON_BE.get(), pos, state);
    }

    public IEnergyStorage getEnergyStorage() {
        return storage;
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null) {
            BaseCoreRegistry.registerPylon(level, worldPosition);
        }
    }

    @Override
    public void setRemoved() {
        if (level != null) {
            BaseCoreRegistry.unregisterPylon(level, worldPosition);
        }
        super.setRemoved();
    }

    public void assembleMultiblock() {
        if (level instanceof ServerLevel sl) {
            MultiblockHelper.assembleBox(sl, worldPosition, dummyPositions, 0, 0, 3, 0);
            setChanged();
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

    private static final VoxelShape MAST_SHAPE = Block.box(2, 0, 2, 14, 16, 14);
    private static final VoxelShape TOP_SHAPE = Block.box(0, 0, 2, 16, 16, 14);

    @Override
    public VoxelShape getDummyShape(BlockPos dummyPos, BlockState state, BlockGetter lvl, CollisionContext ctx) {
        return (dummyPos.getY() - worldPosition.getY() >= 3) ? TOP_SHAPE : MAST_SHAPE;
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
        if (level != null && !level.isClientSide && player instanceof ServerPlayer) {
            sendStatusMessage(player);
        }
        return InteractionResult.sidedSuccess(level != null && level.isClientSide);
    }

    @Nullable
    public static BaseCoreBlockEntity findReachableCore(Level level, BlockPos from) {
        if (level == null) return null;
        // 1. Direct check within core's native cable range
        BaseCoreBlockEntity bestDirect = null;
        double bestDirectSq = Double.MAX_VALUE;
        for (BaseCoreBlockEntity core : BaseCoreRegistry.getCores(level)) {
            if (core.isRemoved() || core.isDestroyed()) continue;
            double r = core.getCableRange();
            double d = from.distSqr(core.getBlockPos());
            if (d <= r * r && d < bestDirectSq) {
                bestDirectSq = d;
                bestDirect = core;
            }
        }
        if (bestDirect != null) return bestDirect;

        // 2. Relay via Power Pylon network (BFS across pylons within PYLON_LINK_RANGE)
        List<PowerPylonBlockEntity> allPylons = BaseCoreRegistry.getPylons(level);
        if (allPylons.isEmpty()) return null;

        double maxSq = PYLON_LINK_RANGE * PYLON_LINK_RANGE;
        ArrayDeque<PowerPylonBlockEntity> queue = new ArrayDeque<>();
        Set<BlockPos> visited = new HashSet<>();

        for (PowerPylonBlockEntity p : allPylons) {
            if (p.isRemoved()) continue;
            if (from.distSqr(p.getBlockPos()) <= maxSq && visited.add(p.getBlockPos())) {
                queue.add(p);
            }
        }

        while (!queue.isEmpty()) {
            PowerPylonBlockEntity cur = queue.poll();
            BlockPos cp = cur.getBlockPos();
            for (BaseCoreBlockEntity core : BaseCoreRegistry.getCores(level)) {
                if (core.isRemoved() || core.isDestroyed()) continue;
                double coreReach = Math.max(PYLON_LINK_RANGE, core.getCableRange());
                if (cp.distSqr(core.getBlockPos()) <= coreReach * coreReach) {
                    return core;
                }
            }
            for (PowerPylonBlockEntity next : allPylons) {
                if (next.isRemoved()) continue;
                if (cp.distSqr(next.getBlockPos()) <= maxSq && visited.add(next.getBlockPos())) {
                    queue.add(next);
                }
            }
        }
        return null;
    }

    @Nullable
    public static PowerPylonBlockEntity findNearestPylon(Level level, BlockPos from, double maxRange) {
        if (level == null) return null;
        double maxSq = maxRange * maxRange;
        PowerPylonBlockEntity best = null;
        double bestSq = Double.MAX_VALUE;
        for (PowerPylonBlockEntity p : BaseCoreRegistry.getPylons(level)) {
            if (p.isRemoved()) continue;
            double d = from.distSqr(p.getBlockPos());
            if (d <= maxSq && d < bestSq) {
                bestSq = d;
                best = p;
            }
        }
        return best;
    }

    public void sendStatusMessage(Player player) {
        int links = 0;
        if (level != null) {
            double maxSq = PYLON_LINK_RANGE * PYLON_LINK_RANGE;
            for (PowerPylonBlockEntity other : BaseCoreRegistry.getPylons(level)) {
                if (other != this && worldPosition.distSqr(other.getBlockPos()) <= maxSq) links++;
            }
            for (BaseCoreBlockEntity core : BaseCoreRegistry.getCores(level)) {
                if (worldPosition.distSqr(core.getBlockPos()) <= maxSq) links++;
            }
        }
        player.displayClientMessage(Component.literal("§b[ЛЭП Энергостолб] §fБуфер: §a"
                + storage.getEnergyStored() + "§7/§f" + CAPACITY + " FE §7| §fСвязей: §e" + links), true);
    }

    public static void tickServer(Level level, BlockPos pos, BlockState state, PowerPylonBlockEntity be) {
        if (!(level instanceof ServerLevel sl)) return;
        if (be.storage.getEnergyStored() <= 0) return;

        int available = Math.min(be.storage.getEnergyStored(), TRANSFER_RATE);
        double maxSq = PYLON_LINK_RANGE * PYLON_LINK_RANGE;

        // 1. Direct delivery to nearest BaseCore within pylon link range
        BaseCoreBlockEntity nearestCore = null;
        double bestCoreDist = Double.MAX_VALUE;
        for (BaseCoreBlockEntity core : BaseCoreRegistry.getCores(sl)) {
            if (core.isDestroyed()) continue;
            double d = pos.distSqr(core.getBlockPos());
            if (d <= maxSq && d < bestCoreDist) {
                bestCoreDist = d;
                nearestCore = core;
            }
        }
        if (nearestCore != null && available > 0) {
            int acc = nearestCore.receiveEnergy(available);
            if (acc > 0) {
                be.storage.extractEnergy(acc, false);
                available -= acc;
            }
        }

        // 2. Relay FE to next pylon closer to a Core (or equalize with neighbors)
        if (available > 0) {
            BaseCoreBlockEntity anyCore = ShieldGateBlockEntity.findNearestCore(sl, pos, 256.0D);
            double myCoreDist = anyCore != null ? pos.distSqr(anyCore.getBlockPos()) : Double.MAX_VALUE;
            PowerPylonBlockEntity bestNext = null;
            double bestNextDist = myCoreDist;

            for (PowerPylonBlockEntity other : BaseCoreRegistry.getPylons(sl)) {
                if (other == be || other.isRemoved()) continue;
                if (pos.distSqr(other.getBlockPos()) > maxSq) continue;
                if (anyCore != null) {
                    double d = other.getBlockPos().distSqr(anyCore.getBlockPos());
                    if (d < bestNextDist) {
                        bestNextDist = d;
                        bestNext = other;
                    }
                }
            }
            if (bestNext != null) {
                int acc = bestNext.storage.receiveEnergy(available, false);
                if (acc > 0) {
                    be.storage.extractEnergy(acc, false);
                    available -= acc;
                }
            }
        }

        // 3. Push to adjacent EnergyCables
        if (available > 0) {
            for (Direction dir : Direction.values()) {
                BlockPos adj = pos.relative(dir);
                if (!sl.isLoaded(adj)) continue;
                if (sl.getBlockEntity(adj) instanceof EnergyCableBlockEntity cable) {
                    int acc = cable.getEnergyStorage().receiveEnergy(available, false);
                    if (acc > 0) {
                        be.storage.extractEnergy(acc, false);
                        available -= acc;
                        if (available <= 0) break;
                    }
                }
            }
        }
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "ctrl", 5, s -> s.setAndContinue(ANIM_IDLE)));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        MultiblockHelper.saveDummies(tag, dummyPositions);
        tag.putInt("Energy", storage.getEnergyStored());
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        MultiblockHelper.loadDummies(tag, dummyPositions);
        int e = tag.getInt("Energy");
        if (e > 0) storage.setStoredEnergy(e);
    }
}
