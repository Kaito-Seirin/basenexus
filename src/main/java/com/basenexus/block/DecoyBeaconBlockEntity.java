package com.basenexus.block;

import com.basenexus.BaseNexusMod;
import com.basenexus.compat.ModIntegrations;
import com.basenexus.config.BaseNexusConfig;
import net.minecraft.core.BlockPos;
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
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.energy.IEnergyStorage;
import software.bernie.geckolib.animatable.GeoBlockEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

import javax.annotation.Nullable;
import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

public class DecoyBeaconBlockEntity extends BlockEntity implements GeoBlockEntity {
    public static final int MAX_ENERGY = 50_000;
    public static final int MAX_RECEIVE = 1_000;
    public static final int FE_PER_TICK = 40;
    public static final double LURE_RADIUS = 64.0D;

    private static final WeakHashMap<Level, Set<BlockPos>> ACTIVE_DECOYS = new WeakHashMap<>();

    private static final RawAnimation ANIM_IDLE = RawAnimation.begin().thenLoop("animation.decoy_beacon.idle");
    private static final RawAnimation ANIM_ACTIVE = RawAnimation.begin().thenLoop("animation.decoy_beacon.active");

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private int energyStored = 0;
    private boolean enabled = true;
    private boolean broadcasting = false;
    private int lastLuredCount = 0;

    private final IEnergyStorage energyStorage = new IEnergyStorage() {
        @Override
        public int receiveEnergy(int maxReceive, boolean simulate) {
            int accepted = Math.min(MAX_RECEIVE, Math.min(MAX_ENERGY - energyStored, Math.max(0, maxReceive)));
            if (!simulate && accepted > 0) {
                energyStored += accepted;
                setChanged();
            }
            return accepted;
        }

        @Override
        public int extractEnergy(int maxExtract, boolean simulate) {
            return 0;
        }

        @Override
        public int getEnergyStored() {
            return energyStored;
        }

        @Override
        public int getMaxEnergyStored() {
            return MAX_ENERGY;
        }

        @Override
        public boolean canExtract() {
            return false;
        }

        @Override
        public boolean canReceive() {
            return true;
        }
    };

    public DecoyBeaconBlockEntity(BlockPos pos, BlockState state) {
        super(BaseNexusMod.DECOY_BEACON_BE.get(), pos, state);
    }

    public IEnergyStorage getEnergyStorage() {
        return energyStorage;
    }

    public boolean isBroadcasting() {
        return broadcasting;
    }

    public void toggleActive(Player player) {
        enabled = !enabled;
        if (!enabled) {
            broadcasting = false;
            lastLuredCount = 0;
            unregisterDecoy();
        } else if (level instanceof ServerLevel sl && energyStored >= FE_PER_TICK) {
            lastLuredCount = lureHostiles(sl, worldPosition);
        }
        player.displayClientMessage(Component.literal(enabled
                ? "§b[Маяк-приманка] §aВКЛ §7(FE: " + energyStored + "/" + MAX_ENERGY + " | §eПриманено врагов: §f" + lastLuredCount + "§7)"
                : "§b[Маяк-приманка] §7ВЫКЛ"), true);
        markDirtyAndSync();
    }

    private void registerDecoy() {
        if (level == null || level.isClientSide) return;
        ACTIVE_DECOYS.computeIfAbsent(level, k -> Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<>()))
                .add(worldPosition.immutable());
    }

    private void unregisterDecoy() {
        if (level == null) return;
        Set<BlockPos> set = ACTIVE_DECOYS.get(level);
        if (set != null) set.remove(worldPosition);
    }

    @Nullable
    public static BlockPos findNearestActiveDecoy(ServerLevel sl, BlockPos near, double maxDist) {
        Set<BlockPos> set = ACTIVE_DECOYS.get(sl);
        if (set == null || set.isEmpty()) return null;
        double bestDistSq = maxDist * maxDist;
        BlockPos best = null;
        for (BlockPos p : set) {
            if (!sl.isLoaded(p)) continue;
            double dSq = p.distSqr(near);
            if (dSq <= bestDistSq && sl.getBlockEntity(p) instanceof DecoyBeaconBlockEntity beacon && beacon.isBroadcasting()) {
                bestDistSq = dSq;
                best = p;
            }
        }
        return best;
    }

    @Override
    public void setRemoved() {
        unregisterDecoy();
        super.setRemoved();
    }

    public static void tickServer(Level level, BlockPos pos, BlockState state, DecoyBeaconBlockEntity beacon) {
        if (!(level instanceof ServerLevel sl)) return;

        boolean shouldBroadcast = beacon.enabled
                && BaseNexusConfig.ENABLE_STEALTH_SIGNATURE.get()
                && beacon.energyStored >= FE_PER_TICK;

        if (!shouldBroadcast) {
            beacon.lastLuredCount = 0;
            if (beacon.broadcasting) {
                beacon.broadcasting = false;
                beacon.unregisterDecoy();
                beacon.markDirtyAndSync();
            }
            return;
        }

        beacon.energyStored -= FE_PER_TICK;
        if (!beacon.broadcasting) {
            beacon.broadcasting = true;
            beacon.registerDecoy();
            beacon.markDirtyAndSync();
        } else if (sl.getGameTime() % 100L == 0L) {
            beacon.registerDecoy();
        }

        if (sl.getGameTime() % 20L == 0L) {
            sl.sendParticles(ParticleTypes.SONIC_BOOM, pos.getX() + 0.5D, pos.getY() + 1.1D, pos.getZ() + 0.5D, 1, 0, 0, 0, 0);
            double ringRadius = 2.0D + ((sl.getGameTime() / 20L) % 4L) * 1.5D;
            int ringPoints = 24;
            for (int i = 0; i < ringPoints; i++) {
                double angle = (Math.PI * 2.0D * i) / ringPoints;
                double rx = pos.getX() + 0.5D + Math.cos(angle) * ringRadius;
                double rz = pos.getZ() + 0.5D + Math.sin(angle) * ringRadius;
                sl.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, rx, pos.getY() + 0.15D, rz, 1, 0.02D, 0.02D, 0.02D, 0.0D);
            }
            sl.playSound(null, pos, SoundEvents.BEACON_AMBIENT, SoundSource.BLOCKS, 0.85F, 0.65F);
            sl.playSound(null, pos, SoundEvents.NOTE_BLOCK_DIDGERIDOO.value(), SoundSource.BLOCKS, 0.75F, 0.55F);

            beacon.lastLuredCount = lureHostiles(sl, pos);
        }
    }

    private static int lureHostiles(ServerLevel sl, BlockPos pos) {
        int lured = 0;
        AABB scan = new AABB(pos).inflate(LURE_RADIUS);
        double cx = pos.getX() + 0.5D;
        double cy = pos.getY();
        double cz = pos.getZ() + 0.5D;
        for (Mob mob : sl.getEntitiesOfClass(Mob.class, scan)) {
            if (!mob.isAlive()) continue;
            if (mob instanceof Enemy || ModIntegrations.isSporeEntity(mob) || ModIntegrations.isHordeEntity(mob)) {
                if (mob.getTarget() != null && mob.getTarget().distanceToSqr(mob) > 8.0D * 8.0D) {
                    mob.setTarget(null);
                }
                mob.getNavigation().moveTo(cx, cy, cz, 1.2D);
                lured++;
            }
        }
        return lured;
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "decoy_ctrl", 4, state ->
                state.setAndContinue(broadcasting ? ANIM_ACTIVE : ANIM_IDLE)));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }

    public void markDirtyAndSync() {
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("Energy", energyStored);
        tag.putBoolean("Enabled", enabled);
        tag.putBoolean("Broadcasting", broadcasting);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        energyStored = Math.max(0, Math.min(MAX_ENERGY, tag.getInt("Energy")));
        enabled = !tag.contains("Enabled") || tag.getBoolean("Enabled");
        broadcasting = tag.getBoolean("Broadcasting");
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = super.getUpdateTag(registries);
        saveAdditional(tag, registries);
        return tag;
    }

    @Nullable
    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
