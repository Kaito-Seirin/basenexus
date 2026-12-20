package com.basenexus.compat.create;

import com.basenexus.block.BaseCoreBlockEntity;
import com.basenexus.block.BaseCoreRegistry;
import com.basenexus.config.BaseNexusConfig;
import com.simibubi.create.content.kinetics.base.KineticBlockEntity;
import com.simibubi.create.content.kinetics.fan.EncasedFanBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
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

    private static final class KineticEnergyStorage extends EnergyStorage {
        private final Runnable onChanged;

        KineticEnergyStorage(Runnable onChanged) {
            super(16_000, 2_000, 2_000);
            this.onChanged = onChanged;
        }

        @Override
        public boolean canReceive() {
            return false;
        }

        @Override
        public int receiveEnergy(int maxReceive, boolean simulate) {
            return 0;
        }

        @Override
        public int extractEnergy(int maxExtract, boolean simulate) {
            int ext = super.extractEnergy(maxExtract, simulate);
            if (!simulate && ext > 0) onChanged.run();
            return ext;
        }

        int addGeneratedEnergy(int amount) {
            if (amount <= 0) return 0;
            int accepted = Math.min(this.capacity - this.energy, amount);
            if (accepted > 0) {
                this.energy += accepted;
                onChanged.run();
            }
            return accepted;
        }

        void setStoredEnergy(int amount) {
            this.energy = Math.max(0, Math.min(this.capacity, amount));
        }
    }

    private final KineticEnergyStorage energyStorage = new KineticEnergyStorage(this::setChanged);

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
        int base;
        if (absRpm <= 16.0F) base = Math.max(1, Math.round(20.0F * (absRpm / 16.0F)));
        else if (absRpm <= 32.0F) base = Math.round(20.0F + (absRpm - 16.0F) / 16.0F * 60.0F);
        else if (absRpm <= 64.0F) base = Math.round(80.0F + (absRpm - 32.0F) / 32.0F * 240.0F);
        else if (absRpm <= 128.0F) base = Math.round(320.0F + (absRpm - 64.0F) / 64.0F * 880.0F);
        else base = Math.round(1200.0F + (absRpm - 128.0F) * 10.0F);

        // #3 Kinetic Overclock bonus at high RPM (128+ = +25%, 224+ = +45%)
        float ocMult = absRpm >= 224.0F ? 1.45F : (absRpm >= 128.0F ? 1.25F : 1.0F);
        return Math.max(1, Math.round(base * ocMult * BaseNexusConfig.KINETIC_FE_MULTIPLIER.get().floatValue()));
    }

    private boolean hasAdjacentCoolingFan(boolean requireActiveSpeed) {
        if (level == null) return false;
        for (Direction dir : Direction.values()) {
            BlockPos adj = worldPosition.relative(dir);
            if (level.isLoaded(adj) && level.getBlockEntity(adj) instanceof EncasedFanBlockEntity fan) {
                if (!requireActiveSpeed || Math.abs(fan.getSpeed()) >= 16.0F) {
                    return true;
                }
            }
        }
        return false;
    }

    public void sendStatusMessage(Player player) {
        float absRpm = Math.abs(getSpeed());
        String ocStr = absRpm >= 224.0F ? " §d[Разгон +45%]" : (absRpm >= 128.0F ? " §b[Разгон +25%]" : "");
        BaseCoreBlockEntity core = getLinkedCore();
        String coreStatus = core != null ? "§aПривязан к Ядру" : "§cЯдро не найдено";
        String fanStatus;
        if (hasAdjacentCoolingFan(true)) {
            boolean activelyCooling = core != null && core.getOverheatProgress() > 0.0F;
            fanStatus = activelyCooling ? " §b| §3Вентилятор: ОХЛАЖДЕНИЕ" : " §b| §3Вентилятор: OK";
        } else if (hasAdjacentCoolingFan(false)) {
            fanStatus = " §7| Вентилятор: <16 RPM";
        } else {
            fanStatus = " §7| Вентилятор: нет";
        }
        player.displayClientMessage(Component.literal("§6[Кинетический ввод Create] " + coreStatus
                + " §7| §fRPM: §e" + Math.round(absRpm) + ocStr
                + " §7| §a+" + lastFePerTick + " FE/тик"
                + " §7| §eБуфер: " + energyStorage.getEnergyStored() + "/" + energyStorage.getMaxEnergyStored()
                + fanStatus), true);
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
            energyStorage.addGeneratedEnergy(fe);
        }

        // #3 Create Encased Fan active cooling for linked Core overheat
        if (sl.getGameTime() % 5L == 0L && hasAdjacentCoolingFan(true)) {
            BaseCoreBlockEntity core = getLinkedCore();
            if (core != null && core.getOverheatProgress() > 0.0F) {
                core.coolOverheat(1.25F);
                sl.sendParticles(ParticleTypes.SNOWFLAKE, worldPosition.getX() + 0.5, worldPosition.getY() + 0.8, worldPosition.getZ() + 0.5, 2, 0.25, 0.2, 0.25, 0.02);
                sl.sendParticles(ParticleTypes.CLOUD, worldPosition.getX() + 0.5, worldPosition.getY() + 1.0, worldPosition.getZ() + 0.5, 2, 0.2, 0.15, 0.2, 0.03);
                if (sl.getGameTime() % 20L == 0L) {
                    sl.playSound(null, worldPosition, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.35F, 1.5F);
                }
            }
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
            energyStorage.setStoredEnergy(stored);
        }
    }
}
