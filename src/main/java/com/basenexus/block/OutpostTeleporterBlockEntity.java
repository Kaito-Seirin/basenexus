package com.basenexus.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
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
 * Outpost Teleporter Pad BlockEntity:
 * - Pairable across the same dimension via {@code networkId}.
 * - Requires {@link #TELEPORT_FE_COST} FE per jump, 3s ({@link #SPINUP_TICKS}) spinup, and cooldown on both pads.
 * - Automatically siphons FE from an adjacent/nearby Outpost Crystal or Base Core if within 8 blocks.
 * - Zero client imports; registration snippet for BaseNexusMod.java is posted separately.
 */
public class OutpostTeleporterBlockEntity extends BlockEntity implements GeoBlockEntity {
    public static final int TELEPORT_FE_COST = 5_000;
    public static final int SPINUP_TICKS = 60;       // 3 seconds
    public static final int COOLDOWN_TICKS = 200;    // 10 seconds
    public static final int MAX_ENERGY = 50_000;
    public static final int MAX_RECEIVE = 2_000;
    public static final String DEFAULT_NETWORK_ID = "alpha";

    private static final RawAnimation IDLE_ANIM = RawAnimation.begin().thenLoop("animation.outpost_teleporter.idle");
    private static final RawAnimation ACTIVE_ANIM = RawAnimation.begin().thenLoop("animation.outpost_teleporter.active");

    private static final Map<Level, Set<BlockPos>> REGISTRY = Collections.synchronizedMap(new WeakHashMap<>());

    /**
     * Late-bound BlockEntityType holder populated by BaseNexusMod registration snippet
     * (so this class compiles cleanly before coordinator wires BaseNexusMod.java).
     */
    @Nullable
    private static BlockEntityType<OutpostTeleporterBlockEntity> registeredType;

    public static void setRegisteredType(BlockEntityType<OutpostTeleporterBlockEntity> type) {
        registeredType = type;
    }

    private static BlockEntityType<OutpostTeleporterBlockEntity> resolveType() {
        if (registeredType == null) {
            throw new IllegalStateException("OutpostTeleporterBlockEntity type not registered yet! Call OutpostTeleporterBlockEntity.setRegisteredType(...) during mod init.");
        }
        return registeredType;
    }

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    private String networkId = DEFAULT_NETWORK_ID;
    private int energyStored = 0;
    private int spinupTicks = 0;
    private int cooldownTicks = 0;
    @Nullable
    private UUID pendingPlayerUuid;
    @Nullable
    private BlockPos pairedPos;
    private int tickCounter = 0;

    private final IEnergyStorage energyStorage = new IEnergyStorage() {
        @Override
        public int receiveEnergy(int maxReceive, boolean simulate) {
            if (maxReceive <= 0) return 0;
            int accepted = Math.min(MAX_ENERGY - energyStored, Math.min(MAX_RECEIVE, maxReceive));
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

    public OutpostTeleporterBlockEntity(BlockPos pos, BlockState state) {
        super(resolveType(), pos, state);
    }

    public OutpostTeleporterBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null) {
            REGISTRY.computeIfAbsent(level, k -> Collections.synchronizedSet(new HashSet<>())).add(worldPosition.immutable());
        }
    }

    @Override
    public void setRemoved() {
        if (level != null) {
            Set<BlockPos> set = REGISTRY.get(level);
            if (set != null) set.remove(worldPosition);
        }
        super.setRemoved();
    }

    public static List<OutpostTeleporterBlockEntity> getAllInLevel(Level level) {
        Set<BlockPos> set = REGISTRY.get(level);
        if (set == null || set.isEmpty()) return List.of();
        List<OutpostTeleporterBlockEntity> out = new ArrayList<>();
        synchronized (set) {
            for (BlockPos p : set) {
                if (level.isLoaded(p) && level.getBlockEntity(p) instanceof OutpostTeleporterBlockEntity tp && !tp.isRemoved()) {
                    out.add(tp);
                }
            }
        }
        return out;
    }

    @Nullable
    public OutpostTeleporterBlockEntity findPairedTeleporter(Level level) {
        if (networkId == null || networkId.isEmpty()) return null;
        if (pairedPos != null && !pairedPos.equals(worldPosition) && level.isLoaded(pairedPos)
                && level.getBlockEntity(pairedPos) instanceof OutpostTeleporterBlockEntity cached
                && !cached.isRemoved() && networkId.equalsIgnoreCase(cached.networkId)) {
            return cached;
        }
        OutpostTeleporterBlockEntity best = null;
        double bestDistSq = Double.MAX_VALUE;
        for (OutpostTeleporterBlockEntity candidate : getAllInLevel(level)) {
            if (candidate == this || candidate.worldPosition.equals(worldPosition)) continue;
            if (!networkId.equalsIgnoreCase(candidate.networkId)) continue;
            double d = candidate.worldPosition.distSqr(worldPosition);
            if (d < bestDistSq) {
                bestDistSq = d;
                best = candidate;
            }
        }
        pairedPos = best != null ? best.worldPosition.immutable() : null;
        return best;
    }

    public IEnergyStorage getEnergyStorage() {
        return energyStorage;
    }

    public String getNetworkId() {
        return networkId;
    }

    public void setNetworkId(String raw) {
        String clean = sanitizeNetworkId(raw);
        if (!clean.equals(this.networkId)) {
            this.networkId = clean;
            this.pairedPos = null;
            markDirtyAndSync();
        }
    }

    private static String sanitizeNetworkId(String raw) {
        if (raw == null) return DEFAULT_NETWORK_ID;
        String trimmed = raw.trim();
        if (trimmed.isEmpty()) return DEFAULT_NETWORK_ID;
        return trimmed.length() > 24 ? trimmed.substring(0, 24) : trimmed;
    }

    @Nullable
    public BlockPos getPairedPos() {
        return pairedPos;
    }

    public boolean isPaired() {
        return pairedPos != null;
    }

    public int getEnergyStored() {
        return energyStored;
    }

    public int getMaxEnergy() {
        return MAX_ENERGY;
    }

    public int getSpinupTicks() {
        return spinupTicks;
    }

    public int getCooldownTicks() {
        return cooldownTicks;
    }

    public void reportStatus(ServerPlayer sp) {
        if (level == null) return;
        OutpostTeleporterBlockEntity pair = findPairedTeleporter(level);
        Component pairText = pair != null
                ? Component.literal(pair.worldPosition.toShortString())
                : Component.translatable("message.basenexus.teleporter.unpaired");
        sp.displayClientMessage(Component.translatable("message.basenexus.teleporter.status",
                networkId, energyStored, MAX_ENERGY, pairText), true);
    }

    public boolean tryTriggerTeleport(ServerPlayer sp) {
        if (!(level instanceof ServerLevel sl)) return false;
        if (spinupTicks > 0) {
            sp.displayClientMessage(Component.translatable("message.basenexus.teleporter.spinning_up",
                    Math.max(1, (spinupTicks + 19) / 20)), true);
            return false;
        }
        if (cooldownTicks > 0) {
            sp.displayClientMessage(Component.translatable("message.basenexus.teleporter.cooldown",
                    Math.max(1, (cooldownTicks + 19) / 20)), true);
            return false;
        }
        OutpostTeleporterBlockEntity pair = findPairedTeleporter(sl);
        if (pair == null) {
            sp.displayClientMessage(Component.translatable("message.basenexus.teleporter.unpaired"), true);
            return false;
        }
        if (!sp.isCreative() && energyStored < TELEPORT_FE_COST) {
            sp.displayClientMessage(Component.translatable("message.basenexus.teleporter.no_energy",
                    energyStored, TELEPORT_FE_COST), true);
            return false;
        }
        this.pendingPlayerUuid = sp.getUUID();
        this.spinupTicks = SPINUP_TICKS;
        this.pairedPos = pair.worldPosition.immutable();
        markDirtyAndSync();
        sl.playSound(null, worldPosition, SoundEvents.PORTAL_TRIGGER, SoundSource.BLOCKS, 0.8F, 1.3F);
        sp.displayClientMessage(Component.translatable("message.basenexus.teleporter.spinup_started",
                SPINUP_TICKS / 20, networkId), true);
        return true;
    }

    public static void tickServer(Level level, BlockPos pos, BlockState state, OutpostTeleporterBlockEntity tp) {
        if (!(level instanceof ServerLevel sl)) return;
        tp.tickCounter++;

        boolean sync = false;
        if (tp.cooldownTicks > 0) {
            tp.cooldownTicks--;
            if (tp.cooldownTicks % 20 == 0) sync = true;
        }

        // Refresh pairing & draw FE from nearby Outpost Crystal automatically
        if (tp.tickCounter % 40 == 0) {
            BlockPos prevPair = tp.pairedPos;
            tp.findPairedTeleporter(sl);
            if (!Objects.equals(prevPair, tp.pairedPos)) {
                sync = true;
            }
            if (tp.energyStored < MAX_ENERGY) {
                OutpostNodeBlockEntity node = InfectedCoreRegistry.findNearestActiveOutpost(sl, pos, 10.0D);
                if (node != null && !node.isCorrupted()) {
                    int drawn = node.getEnergyStorage().extractEnergy(Math.min(2000, MAX_ENERGY - tp.energyStored), false);
                    if (drawn > 0) {
                        tp.energyStored += drawn;
                        sync = true;
                    }
                }
            }
        }

        if (tp.spinupTicks > 0) {
            ServerPlayer player = tp.pendingPlayerUuid != null ? sl.getServer().getPlayerList().getPlayer(tp.pendingPlayerUuid) : null;
            if (player == null || !player.isAlive() || player.level() != sl
                    || player.distanceToSqr(pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D) > 9.0D) {
                tp.spinupTicks = 0;
                tp.pendingPlayerUuid = null;
                tp.markDirtyAndSync();
                if (player != null) {
                    player.displayClientMessage(Component.translatable("message.basenexus.teleporter.cancelled"), true);
                }
                return;
            }

            tp.spinupTicks--;
            if (tp.spinupTicks % 4 == 0) {
                double cx = pos.getX() + 0.5D;
                double cy = pos.getY() + 0.5D;
                double cz = pos.getZ() + 0.5D;
                sl.sendParticles(ParticleTypes.PORTAL, cx, cy + 0.6D, cz, 8, 0.35D, 0.6D, 0.35D, 0.12D);
                sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, cx, cy + 0.25D, cz, 3, 0.4D, 0.15D, 0.4D, 0.04D);
            }
            if (tp.spinupTicks > 0 && tp.spinupTicks % 15 == 0) {
                float progress = 1.0F - (tp.spinupTicks / (float) SPINUP_TICKS);
                sl.playSound(null, pos, SoundEvents.NOTE_BLOCK_CHIME.value(), SoundSource.BLOCKS, 0.9F, 0.8F + progress * 0.9F);
            }
            if (tp.spinupTicks == 0) {
                tp.executeTeleport(sl, player);
                sync = true;
            }
        }

        if (sync) {
            tp.markDirtyAndSync();
        }
    }

    private void executeTeleport(ServerLevel sl, ServerPlayer player) {
        this.pendingPlayerUuid = null;
        OutpostTeleporterBlockEntity pair = findPairedTeleporter(sl);
        if (pair == null) {
            player.displayClientMessage(Component.translatable("message.basenexus.teleporter.unpaired"), true);
            return;
        }
        if (!player.isCreative()) {
            if (energyStored < TELEPORT_FE_COST) {
                player.displayClientMessage(Component.translatable("message.basenexus.teleporter.no_energy",
                        energyStored, TELEPORT_FE_COST), true);
                return;
            }
            energyStored -= TELEPORT_FE_COST;
        }

        BlockPos dst = pair.worldPosition;
        sl.sendParticles(ParticleTypes.END_ROD, worldPosition.getX() + 0.5D, worldPosition.getY() + 0.8D, worldPosition.getZ() + 0.5D, 24, 0.4D, 0.8D, 0.4D, 0.08D);
        sl.playSound(null, worldPosition, SoundEvents.ENDERMAN_TELEPORT, SoundSource.BLOCKS, 1.1F, 1.05F);

        player.teleportTo(sl, dst.getX() + 0.5D, dst.getY() + 0.35D, dst.getZ() + 0.5D, player.getYRot(), player.getXRot());

        sl.sendParticles(ParticleTypes.END_ROD, dst.getX() + 0.5D, dst.getY() + 0.8D, dst.getZ() + 0.5D, 24, 0.4D, 0.8D, 0.4D, 0.08D);
        sl.playSound(null, dst, SoundEvents.ENDERMAN_TELEPORT, SoundSource.BLOCKS, 1.1F, 1.2F);

        this.cooldownTicks = COOLDOWN_TICKS;
        pair.cooldownTicks = Math.max(pair.cooldownTicks, COOLDOWN_TICKS);
        pair.markDirtyAndSync();
        markDirtyAndSync();
        player.displayClientMessage(Component.translatable("message.basenexus.teleporter.arrived", networkId), true);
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
        tag.putString("NetworkId", networkId);
        tag.putInt("Energy", energyStored);
        tag.putInt("SpinupTicks", spinupTicks);
        tag.putInt("CooldownTicks", cooldownTicks);
        if (pairedPos != null) tag.putLong("PairedPos", pairedPos.asLong());
        if (pendingPlayerUuid != null) tag.putUUID("PendingPlayer", pendingPlayerUuid);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        networkId = sanitizeNetworkId(tag.getString("NetworkId"));
        energyStored = Mth.clamp(tag.getInt("Energy"), 0, MAX_ENERGY);
        spinupTicks = Math.max(0, tag.getInt("SpinupTicks"));
        cooldownTicks = Math.max(0, tag.getInt("CooldownTicks"));
        pairedPos = tag.contains("PairedPos") ? BlockPos.of(tag.getLong("PairedPos")) : null;
        pendingPlayerUuid = tag.hasUUID("PendingPlayer") ? tag.getUUID("PendingPlayer") : null;
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Nullable
    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "outpost_teleporter_ctrl", 4, state ->
                state.setAndContinue(spinupTicks > 0 ? ACTIVE_ANIM : IDLE_ANIM)));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }
}
