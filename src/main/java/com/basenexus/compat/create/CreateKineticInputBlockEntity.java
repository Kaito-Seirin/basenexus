package com.basenexus.compat.create;

import com.basenexus.block.BaseCoreBlockEntity;
import com.basenexus.block.BaseCoreRegistry;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.energy.EnergyStorage;
import net.neoforged.neoforge.energy.IEnergyStorage;
import software.bernie.geckolib.animatable.GeoBlockEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.PlayState;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

import javax.annotation.Nullable;

public class CreateKineticInputBlockEntity extends KineticBlockEntity implements GeoBlockEntity {
    private static final RawAnimation ANIM_RUN = RawAnimation.begin().thenLoop("animation.kinetic_input.run");
    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    private final EnergyStorage energyStorage = new EnergyStorage(16_000, 2_000, 2_000) {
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
    };

    @Nullable
    private BlockPos corePos;
    private float lastRpm = 0.0F;
    private int lastFePerTick = 0;

    public CreateKineticInputBlockEntity(BlockEntityType<?> typeIn, BlockPos pos, BlockState state) {
        super(typeIn, pos, state);
    }

    public IEnergyStorage getEnergyStorage() {
        return energyStorage;
    }

    @Override
    public float calculateStressApplied() {
        float impact = 16.0F;
        this.lastStressApplied = impact;
        return impact;
    }

    public static int rpmToFePerTick(float absRpm) {
        if (absRpm <= 0.05F) return 0;
        if (absRpm <= 16.0F) return Math.max(1, Math.round(20.0F * (absRpm / 16.0F)));
        if (absRpm <= 32.0F) return Math.round(20.0F + (absRpm - 16.0F) / 16.0F * 60.0F);
        if (absRpm <= 64.0F) return Math.round(80.0F + (absRpm - 32.0F) / 32.0F * 240.0F);
        if (absRpm <= 128.0F) return Math.round(320.0F + (absRpm - 64.0F) / 64.0F * 880.0F);
        return Math.round(1200.0F + (absRpm - 128.0F) * 10.0F);
    }

    public void sendStatusMessage(Player player) {
        String coreStatus = getLinkedCore() != null ? "§aПривязан к Ядру" : "§cЯдро не найдено";
        player.displayClientMessage(Component.literal("§6[Кинетический ввод Create] " + coreStatus
                + " §7| §fRPM: §e" + Math.round(Math.abs(getSpeed()))
                + " §7| §a+" + lastFePerTick + " FE/тик"
                + " §7| §eБуфер: " + energyStorage.getEnergyStored() + "/" + energyStorage.getMaxEnergyStored()), true);
    }

    public void linkToCore(BaseCoreBlockEntity core) {
        this.corePos = core.getBlockPos().immutable();
        setChanged();
    }

    @Nullable
    public BaseCoreBlockEntity getLinkedCore() {
        if (level == null) return null;
        if (corePos != null && level.isLoaded(corePos) && level.getBlockEntity(corePos) instanceof BaseCoreBlockEntity c && !c.isRemoved()) {
            if (worldPosition.distSqr(c.getBlockPos()) <= 256.0D) {
                return c;
            }
        }
        return BaseCoreRegistry.findNearestCore(level, worldPosition, 16.0D);
    }

    public float getLastRpm() {
        return Math.abs(getSpeed()) > 0.05F ? getSpeed() : lastRpm;
    }

    public int getLastFePerTick() {
        return lastFePerTick;
    }

    @Override
    public void tick() {
        super.tick();
        if (!(level instanceof ServerLevel sl)) return;

        float rpm = getSpeed();
        int fe = rpmToFePerTick(Math.abs(rpm));
        boolean changed = Math.abs(rpm - lastRpm) > 0.1F || fe != lastFePerTick;
        lastRpm = rpm;
        lastFePerTick = fe;

        if (fe > 0) {
            energyStorage.receiveEnergy(fe, false);
        }

        // Push buffered energy to linked Core or adjacent IEnergyStorage (e.g. Create C&A connectors)
        if (energyStorage.getEnergyStored() > 0) {
            BaseCoreBlockEntity core = getLinkedCore();
            if (core != null) {
                int toSend = Math.min(energyStorage.getEnergyStored(), 2000);
                int accepted = core.receiveEnergy(toSend);
                if (accepted > 0) {
                    energyStorage.extractEnergy(accepted, false);
                    if (sl.getGameTime() % 10L == 0L
                            && sl.getNearestPlayer(worldPosition.getX() + 0.5, worldPosition.getY() + 0.5, worldPosition.getZ() + 0.5, 24.0D, false) != null) {
                        double tx = core.getBlockPos().getX() + 0.5D;
                        double tz = core.getBlockPos().getZ() + 0.5D;
                        double sx = worldPosition.getX() + 0.5D;
                        double sz = worldPosition.getZ() + 0.5D;
                        for (int i = 1; i <= 3; i++) {
                            double t = i / 4.0D;
                            sl.sendParticles(ParticleTypes.ELECTRIC_SPARK,
                                    sx + (tx - sx) * t, worldPosition.getY() + 0.25D, sz + (tz - sz) * t,
                                    1, 0.05, 0.02, 0.05, 0.01);
                        }
                    }
                }
            }
            if (energyStorage.getEnergyStored() > 0) {
                for (Direction dir : Direction.values()) {
                    BlockPos adj = worldPosition.relative(dir);
                    if (!sl.isLoaded(adj)) continue;
                    IEnergyStorage target = sl.getCapability(Capabilities.EnergyStorage.BLOCK, adj, dir.getOpposite());
                    if (target != null && target.canReceive()) {
                        int canPush = Math.min(energyStorage.getEnergyStored(), 2000);
                        int pushed = target.receiveEnergy(canPush, false);
                        if (pushed > 0) {
                            energyStorage.extractEnergy(pushed, false);
                        }
                    }
                    if (energyStorage.getEnergyStored() <= 0) break;
                }
            }
        }

        if (changed) {
            setChanged();
            sl.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "ctrl", 2, s -> {
            float spd = Math.abs(getLastRpm());
            if (spd < 0.05F) return PlayState.STOP;
            s.setControllerSpeed(Math.max(0.25F, Math.min(4.0F, spd / 64.0F)));
            return s.setAndContinue(ANIM_RUN);
        }));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }

    @Override
    protected void write(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.write(tag, registries, clientPacket);
        if (corePos != null) {
            tag.putInt("CoreX", corePos.getX());
            tag.putInt("CoreY", corePos.getY());
            tag.putInt("CoreZ", corePos.getZ());
        }
        tag.putFloat("LastRpm", lastRpm);
        tag.putInt("LastFe", lastFePerTick);
        tag.putInt("StoredFe", energyStorage.getEnergyStored());
    }

    @Override
    protected void read(CompoundTag tag, HolderLookup.Provider registries, boolean clientPacket) {
        super.read(tag, registries, clientPacket);
        if (tag.contains("CoreX")) {
            corePos = new BlockPos(tag.getInt("CoreX"), tag.getInt("CoreY"), tag.getInt("CoreZ"));
        }
        lastRpm = tag.getFloat("LastRpm");
        lastFePerTick = tag.getInt("LastFe");
        if (tag.contains("StoredFe")) {
            int stored = tag.getInt("StoredFe");
            energyStorage.extractEnergy(energyStorage.getEnergyStored(), false);
            energyStorage.receiveEnergy(stored, false);
        }
    }
}
