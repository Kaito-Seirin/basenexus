package com.basenexus.entity;

import com.basenexus.BaseNexusMod;
import com.basenexus.compat.EasyNpcCompat;
import com.basenexus.world.DropPodDirector;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Reusable GeckoLib orbital/shaft drop-pod entity supporting 3 visual variants
 * ({@code aegis}, {@code rust}, {@code supply}) and 4 operational modes
 * ({@code SITE02_SHAFT}, {@code SUPPORT_SQUAD}, {@code LOOT_POD}, {@code CAVERN_CHAIN}).
 *
 * ZERO client imports and ZERO {@code level.explode()} terrain griefing!
 */
public class DropPodEntity extends Entity implements GeoEntity {
    public static final String VARIANT_AEGIS = "aegis";
    public static final String VARIANT_RUST = "rust";
    public static final String VARIANT_SUPPLY = "supply";

    public enum PodState {
        FALLING,
        IMPACT,
        OPENED;

        public static PodState byOrdinal(int idx) {
            PodState[] vals = values();
            return idx >= 0 && idx < vals.length ? vals[idx] : FALLING;
        }
    }

    public enum PodMode {
        SITE02_SHAFT,
        SUPPORT_SQUAD,
        LOOT_POD,
        CAVERN_CHAIN; // V28: appended last so ordinals 0-2 & existing saves never shift!

        public static PodMode byOrdinal(int idx) {
            PodMode[] vals = values();
            return idx >= 0 && idx < vals.length ? vals[idx] : LOOT_POD;
        }
    }

    private static final EntityDataAccessor<String> DATA_VARIANT =
            SynchedEntityData.defineId(DropPodEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Integer> DATA_POD_STATE =
            SynchedEntityData.defineId(DropPodEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_POD_MODE =
            SynchedEntityData.defineId(DropPodEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> DATA_IS_CARGO =
            SynchedEntityData.defineId(DropPodEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> DATA_LOOTED =
            SynchedEntityData.defineId(DropPodEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Float> DATA_TARGET_Y =
            SynchedEntityData.defineId(DropPodEntity.class, EntityDataSerializers.FLOAT);
    // V28 chained cavern drop synced data
    private static final EntityDataAccessor<Float> DATA_WINCH_Y =
            SynchedEntityData.defineId(DropPodEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Integer> DATA_BREACH_IDX =
            SynchedEntityData.defineId(DropPodEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_WHIP_TICKS =
            SynchedEntityData.defineId(DropPodEntity.class, EntityDataSerializers.INT);

    private static final RawAnimation DESCENT_ANIM = RawAnimation.begin().thenLoop("descent");
    private static final RawAnimation IMPACT_ANIM = RawAnimation.begin().thenPlay("impact");
    private static final RawAnimation OPEN_HOLD_ANIM = RawAnimation.begin().thenPlayAndHold("open_hold");

    private static final ResourceKey<LootTable> ORBITAL_SALVAGE_LOOT = ResourceKey.create(
            Registries.LOOT_TABLE,
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "chests/orbital_salvage_pod"));

    // Custom 48 kHz mono SFX (zero looping vanilla glide SFX, zero music overlap!)
    private static final SoundEvent DROP_POD_SLAM_SFX = sfx("drop_pod_slam");
    private static final SoundEvent DROP_POD_WIND_RUSH_SFX = sfx("drop_pod_wind_rush");
    private static final SoundEvent DROP_CHAIN_WINCH_SFX = sfx("drop_chain_winch_loop");
    private static final SoundEvent CHAIN_WHIP_SNAP_SFX = sfx("chain_whip_snap");
    private static final SoundEvent CAVERN_FLOOR_SMASH_SFX = sfx("cavern_floor_smash");
    private static final SoundEvent CAVERN_BREACH_RUMBLE_SFX = sfx("cavern_breach_rumble");
    private static final SoundEvent SHOCKWAVE_BOOM_SFX = sfx("shockwave_boom");
    private static final SoundEvent STEAM_VENT_HISS_SFX = sfx("steam_vent_hiss");
    private static final SoundEvent CRYO_UNSEAL_SFX = sfx("cryo_unseal");
    private static final SoundEvent LANTERN_CREAK_SFX = sfx("lantern_creak_loop");

    private static final int IMPACT_DURATION_TICKS = 12;        // 0.6s shock compression
    private static final int POST_LOOT_DESPAWN_TICKS = 1200;    // 60s opened husk after looting
    private static final int NON_CARGO_DESPAWN_TICKS = 6000;    // 5 min for player/squad pods

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    private float startY = 0.0F;
    private int descentDurationTicks = 85;
    private int elapsedFallTicks = 0;
    private int impactTimer = 0;
    private int openedTimer = 0;
    private int supplyRole = 0; // 0 = ammo/repair, 1 = capacitor/shield
    private boolean squadSpawned = false;

    // V28 CAVERN_CHAIN state
    private int[] breachYs = new int[0];
    private int dragTicks = 0;
    private int rampTicks = 0;
    private float virtProg = 0.0F;

    public DropPodEntity(EntityType<? extends DropPodEntity> type, Level level) {
        super(type, level);
        this.blocksBuilding = true;
        this.noPhysics = true;
    }

    private static SoundEvent sfx(String path) {
        return SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, path));
    }

    public static String normalizeVariant(String raw, String fallback) {
        if (raw == null || raw.isBlank()) return fallback;
        return switch (raw.trim().toLowerCase(Locale.ROOT)) {
            case VARIANT_AEGIS -> VARIANT_AEGIS;
            case VARIANT_RUST -> VARIANT_RUST;
            case VARIANT_SUPPLY -> VARIANT_SUPPLY;
            default -> fallback;
        };
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(DATA_VARIANT, VARIANT_AEGIS);
        builder.define(DATA_POD_STATE, PodState.FALLING.ordinal());
        builder.define(DATA_POD_MODE, PodMode.LOOT_POD.ordinal());
        builder.define(DATA_IS_CARGO, false);
        builder.define(DATA_LOOTED, false);
        builder.define(DATA_TARGET_Y, 64.0F);
        builder.define(DATA_WINCH_Y, 120.0F);
        builder.define(DATA_BREACH_IDX, 0);
        builder.define(DATA_WHIP_TICKS, 0);
    }

    public String getVariant() { return entityData.get(DATA_VARIANT); }
    public void setVariant(String variant) { entityData.set(DATA_VARIANT, normalizeVariant(variant, VARIANT_AEGIS)); }

    public PodState getPodState() { return PodState.byOrdinal(entityData.get(DATA_POD_STATE)); }
    public void setPodState(PodState state) { entityData.set(DATA_POD_STATE, state.ordinal()); }

    public PodMode getPodMode() { return PodMode.byOrdinal(entityData.get(DATA_POD_MODE)); }
    public void setPodMode(PodMode mode) { entityData.set(DATA_POD_MODE, mode.ordinal()); }

    public boolean isCargo() { return entityData.get(DATA_IS_CARGO); }
    public void setCargo(boolean cargo) { entityData.set(DATA_IS_CARGO, cargo); }

    public boolean isLooted() { return entityData.get(DATA_LOOTED); }
    public void setLooted(boolean looted) { entityData.set(DATA_LOOTED, looted); }

    public float getTargetY() { return entityData.get(DATA_TARGET_Y); }
    public void setTargetY(float targetY) { entityData.set(DATA_TARGET_Y, targetY); }

    public float getWinchY() { return entityData.get(DATA_WINCH_Y); }
    public void setWinchY(float winchY) { entityData.set(DATA_WINCH_Y, winchY); }

    public int getBreachIdx() { return entityData.get(DATA_BREACH_IDX); }
    public void setBreachIdx(int idx) { entityData.set(DATA_BREACH_IDX, idx); }

    public int getWhipTicks() { return entityData.get(DATA_WHIP_TICKS); }
    public void setWhipTicks(int ticks) { entityData.set(DATA_WHIP_TICKS, Math.max(0, ticks)); }

    public int getOpenedTimer() { return openedTimer; }

    public void setSupplyRole(int supplyRole) { this.supplyRole = supplyRole; }

    public void configureDrop(String variant, PodMode mode, boolean cargo, float startY, float targetY, int descentTicks) {
        setVariant(variant);
        setPodMode(mode);
        setCargo(cargo);
        setLooted(false);
        setPodState(PodState.FALLING);
        this.startY = startY;
        setTargetY(targetY);
        setWinchY(startY + 3.0F);
        setBreachIdx(0);
        setWhipTicks(0);
        this.breachYs = new int[0];
        this.dragTicks = 0;
        this.rampTicks = 0;
        this.virtProg = 0.0F;
        this.descentDurationTicks = Math.max(20, descentTicks);
        this.elapsedFallTicks = 0;
        this.impactTimer = 0;
        this.openedTimer = 0;
        this.squadSpawned = false;
        this.setPos(getX(), startY, getZ());
    }

    public void configureCavernDrop(String variant, float startY, float targetY, float winchY,
                                    int[] breachFloorYs, int descentTicks) {
        configureDrop(variant, PodMode.CAVERN_CHAIN, false, startY, targetY, descentTicks);
        setWinchY(winchY);
        this.breachYs = breachFloorYs != null ? breachFloorYs.clone() : new int[0];
    }

    @Override
    public void tick() {
        super.tick();
        if (this.startY == 0.0F) {
            this.startY = (float) getY();
        }
        if (level().isClientSide) {
            tickClientParticles();
            return;
        }
        if (!(level() instanceof ServerLevel sl)) return;

        switch (getPodState()) {
            case FALLING -> tickFalling(sl);
            case IMPACT -> tickImpact(sl);
            case OPENED -> tickOpened(sl);
        }
    }

    private void tickFalling(ServerLevel sl) {
        elapsedFallTicks++;
        float targetY = getTargetY();
        PodMode mode = getPodMode();
        float progress;

        if (mode == PodMode.CAVERN_CHAIN) {
            int whip = getWhipTicks();
            if (whip > 0) setWhipTicks(whip - 1);

            float speedScale;
            if (dragTicks > 0) {
                dragTicks--;
                speedScale = 0.28F;
                if (dragTicks == 0) rampTicks = 6;
            } else if (rampTicks > 0) {
                speedScale = Mth.lerp(1.0F - (rampTicks / 6.0F), 0.28F, 1.0F);
                rampTicks--;
            } else {
                speedScale = 1.0F;
            }
            virtProg = Mth.clamp(virtProg + (speedScale / Math.max(20, descentDurationTicks)), 0.0F, 1.0F);
            progress = virtProg;
        } else {
            progress = Mth.clamp((float) elapsedFallTicks / Math.max(1, descentDurationTicks), 0.0F, 1.0F);
        }

        float eased = (mode == PodMode.SITE02_SHAFT || mode == PodMode.CAVERN_CHAIN)
                ? (0.28F * progress + 0.72F * progress * progress)
                : (progress * progress);
        double nextY = Math.max(targetY, Mth.lerp(eased, startY, targetY));
        double dy = nextY - getY();

        setDeltaMovement(0.0D, Math.min(0.0D, dy), 0.0D);
        setPos(getX(), nextY, getZ());
        this.hasImpulse = true;

        for (Entity passenger : getPassengers()) {
            passenger.fallDistance = 0.0F;
        }

        // V28 destructible false cavern floors (max 1 breach per tick!)
        if (mode == PodMode.CAVERN_CHAIN) {
            int bIdx = getBreachIdx();
            if (bIdx < breachYs.length && nextY <= breachYs[bIdx] + 0.55D) {
                breachFloor(sl, bIdx);
            }
        }

        if (elapsedFallTicks % 2 == 0) {
            sendParticlesNearby(sl, ParticleTypes.CAMPFIRE_SIGNAL_SMOKE,
                    getX(), getY() + 2.4D, getZ(), 2, 0.25D, 0.35D, 0.25D, 0.02D);
            sendParticlesNearby(sl, ParticleTypes.FLAME,
                    getX(), getY() + 0.1D, getZ(), 3, 0.35D, 0.2D, 0.35D, 0.015D);
        }
        // Clean finite custom SFX
        if (elapsedFallTicks == 1 || elapsedFallTicks % 28 == 0) {
            sl.playSound(null, blockPosition(), DROP_POD_WIND_RUSH_SFX, SoundSource.AMBIENT, 1.15F, 1.0F);
        }
        if (mode == PodMode.CAVERN_CHAIN && (elapsedFallTicks == 1 || elapsedFallTicks % 32 == 0)) {
            sl.playSound(null, blockPosition(), DROP_CHAIN_WINCH_SFX, SoundSource.BLOCKS, 1.1F, 1.0F);
        }

        if (progress >= 1.0F || getY() <= targetY + 0.05D) {
            triggerImpact(sl, targetY);
        }
    }

    private void breachFloor(ServerLevel sl, int idx) {
        int fy = breachYs[idx];
        boolean isFinal = (idx == breachYs.length - 1);
        setBreachIdx(idx + 1);
        setWhipTicks(18);
        this.dragTicks = 8;
        this.rampTicks = 0;

        int cx = Mth.floor(getX());
        int cz = Mth.floor(getZ());
        BlockState sampleState = Blocks.COBBLED_DEEPSLATE.defaultBlockState();
        int broken = 0;
        int sampledEvents = 0;
        BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();

        // Clear 7x7 false floor (cap 49, idempotent air skip, zero griefing of protected blocks!)
        for (int dx = -3; dx <= 3 && broken < 49; dx++) {
            for (int dz = -3; dz <= 3 && broken < 49; dz++) {
                mp.set(cx + dx, fy, cz + dz);
                if (sl.isEmptyBlock(mp) || DropPodDirector.isProtectedShaftBlock(sl, mp)) continue;
                BlockState st = sl.getBlockState(mp);
                if (sampleState.is(Blocks.COBBLED_DEEPSLATE)) sampleState = st;
                if (sampledEvents < 6 && ((dx + dz) & 1) == 0) {
                    sl.levelEvent(2001, mp.immutable(), Block.getId(st));
                    sampledEvents++;
                }
                sl.setBlock(mp, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                broken++;
            }
        }

        if (broken > 0) {
            BlockPos eventPos = new BlockPos(cx, fy, cz);
            sl.playSound(null, eventPos, CAVERN_FLOOR_SMASH_SFX, SoundSource.BLOCKS, 2.4F, isFinal ? 0.85F : 1.0F);
            sl.playSound(null, eventPos, CHAIN_WHIP_SNAP_SFX, SoundSource.BLOCKS, 1.6F, 1.0F);
            if (isFinal) {
                sl.playSound(null, eventPos, CAVERN_BREACH_RUMBLE_SFX, SoundSource.BLOCKS, 2.5F, 0.95F);
                sl.playSound(null, eventPos, SHOCKWAVE_BOOM_SFX, SoundSource.BLOCKS, 1.9F, 0.9F);
            }

            sendParticlesNearby(sl, new BlockParticleOption(ParticleTypes.BLOCK, sampleState),
                    getX(), fy + 0.4D, getZ(), 36, 2.4D, 0.5D, 2.4D, 0.25D);
            sendParticlesNearby(sl, ParticleTypes.CLOUD,
                    getX(), fy + 0.5D, getZ(), 14, 2.2D, 0.4D, 2.2D, 0.08D);
            sendParticlesNearby(sl, ParticleTypes.ELECTRIC_SPARK,
                    getX(), getY() + 3.2D, getZ(), 8, 0.4D, 1.0D, 0.4D, 0.16D);
        }
    }

    private void triggerImpact(ServerLevel sl, float targetY) {
        setPos(getX(), targetY, getZ());
        setDeltaMovement(Vec3.ZERO);
        setPodState(PodState.IMPACT);
        this.impactTimer = IMPACT_DURATION_TICKS;

        BlockPos landPos = blockPosition();
        BlockState ground = sl.getBlockState(landPos.below());
        if (ground.isAir()) ground = Blocks.DEEPSLATE.defaultBlockState();

        // ZERO level.explode()! Pure VFX + sound + rock debris burst.
        sl.playSound(null, landPos, DROP_POD_SLAM_SFX, SoundSource.BLOCKS, 2.6F, 1.0F);
        sl.playSound(null, landPos, SoundEvents.WARDEN_SONIC_BOOM, SoundSource.BLOCKS, 0.45F, 0.55F);

        sendParticlesNearby(sl, new BlockParticleOption(ParticleTypes.BLOCK, ground),
                getX(), getY() + 0.3D, getZ(), 42, 1.2D, 0.4D, 1.2D, 0.22D);
        sendParticlesNearby(sl, ParticleTypes.CAMPFIRE_SIGNAL_SMOKE,
                getX(), getY() + 0.7D, getZ(), 18, 1.4D, 0.4D, 1.4D, 0.06D);
        sendParticlesNearby(sl, ParticleTypes.CLOUD,
                getX(), getY() + 0.4D, getZ(), 26, 1.8D, 0.35D, 1.8D, 0.09D);
        sendParticlesNearby(sl, ParticleTypes.FLAME,
                getX(), getY() + 0.3D, getZ(), 12, 0.9D, 0.3D, 0.9D, 0.08D);

        // Eject rider safely to a verified collision-free spot with brief damage/fall immunity
        List<Entity> riders = new ArrayList<>(getPassengers());
        ejectPassengers();
        for (Entity rider : riders) {
            rider.fallDistance = 0.0F;
            Vec3 safe = findSafeEjectionPos(sl, targetY);
            if (rider instanceof ServerPlayer sp) {
                sp.teleportTo(sl, safe.x, safe.y, safe.z, sp.getYRot(), sp.getXRot());
                sp.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 60, 4, false, false));
                sp.displayClientMessage(Component.translatable("message.basenexus.drop_pod.landed"), true);
            } else {
                rider.setPos(safe.x, safe.y, safe.z);
            }
        }

        // Open-sky landing scorch ring (5x5 natural ground only, zero base/BE/fluid griefing!)
        if (getPodMode() == PodMode.SUPPORT_SQUAD || getPodMode() == PodMode.LOOT_POD) {
            stampLandingScorchRing(sl, landPos.below());
        }

        // Support squad pods deploy 2 Aegis tactical guards each (2 pods -> 4 guards total!)
        if (!squadSpawned && getPodMode() == PodMode.SUPPORT_SQUAD && !isCargo() && VARIANT_AEGIS.equals(getVariant())) {
            squadSpawned = true;
            EasyNpcCompat.spawnDropPodSquad(sl, landPos, 2);
        }
    }

    private void tickImpact(ServerLevel sl) {
        impactTimer--;
        if (impactTimer % 3 == 0) {
            sendParticlesNearby(sl, ParticleTypes.CLOUD,
                    getX(), getY() + 0.4D, getZ(), 6, 1.2D, 0.25D, 1.2D, 0.03D);
        }
        if (impactTimer <= 0) {
            setPodState(PodState.OPENED);
            openedTimer = 0;
            sl.playSound(null, blockPosition(), SoundEvents.IRON_DOOR_OPEN, SoundSource.BLOCKS, 1.2F, 0.9F);
            sl.playSound(null, blockPosition(), SoundEvents.PISTON_EXTEND, SoundSource.BLOCKS, 1.0F, 0.78F);
            if (getPodMode() == PodMode.CAVERN_CHAIN) {
                sl.playSound(null, blockPosition(), STEAM_VENT_HISS_SFX, SoundSource.BLOCKS, 1.3F, 1.0F);
                sl.playSound(null, blockPosition(), CRYO_UNSEAL_SFX, SoundSource.BLOCKS, 1.1F, 1.0F);
            } else {
                sl.playSound(null, blockPosition(), SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 1.0F, 0.85F);
            }
        }
    }

    private void tickOpened(ServerLevel sl) {
        openedTimer++;
        if (getPodMode() == PodMode.CAVERN_CHAIN) {
            // Post-landing steam vents (first 120t = 6s, twin side nozzles)
            if (openedTimer <= 120 && openedTimer % 4 == 0) {
                float rad = getYRot() * Mth.DEG_TO_RAD;
                double sideX = Math.cos(rad) * 0.95D;
                double sideZ = Math.sin(rad) * 0.95D;
                double vy = getY() + 1.15D;
                for (int sign = -1; sign <= 1; sign += 2) {
                    double vx = getX() + sideX * sign;
                    double vz = getZ() + sideZ * sign;
                    sendParticlesNearby(sl, ParticleTypes.CLOUD, vx, vy, vz, 2, 0.12D, 0.18D, 0.12D, 0.035D);
                    sendParticlesNearby(sl, ParticleTypes.POOF, vx, vy + 0.1D, vz, 1, 0.08D, 0.12D, 0.08D, 0.025D);
                }
            }
            if (openedTimer == 12 || openedTimer == 60) {
                sl.playSound(null, blockPosition(), LANTERN_CREAK_SFX, SoundSource.AMBIENT, 0.55F, 1.0F);
            }
        }

        // Tall drifting beacon smoke plume while cargo/loot pod remains unopened
        if (isCargo() && !isLooted() && openedTimer % 20 == 0) {
            double cx = getX();
            double cy = getY() + 2.6D;
            double cz = getZ();
            for (ServerPlayer sp : sl.players()) {
                if (sp.distanceToSqr(this) > 128.0D * 128.0D) continue;
                sl.sendParticles(sp, ParticleTypes.CAMPFIRE_SIGNAL_SMOKE, true,
                        cx, cy, cz, 2, 0.2D, 0.4D, 0.2D, 0.045D);
                sl.sendParticles(sp, ParticleTypes.END_ROD, true,
                        cx, cy + 4.0D, cz, 1, 0.08D, 2.0D, 0.08D, 0.005D);
            }
        }
        if (isCargo()) {
            if (isLooted() && openedTimer >= POST_LOOT_DESPAWN_TICKS) {
                discard();
            }
        } else if (openedTimer >= NON_CARGO_DESPAWN_TICKS) {
            discard();
        }
    }

    private <T extends net.minecraft.core.particles.ParticleOptions> void sendParticlesNearby(
            ServerLevel sl, T type, double x, double y, double z, int count, double dx, double dy, double dz, double speed) {
        for (ServerPlayer sp : sl.players()) {
            if (sp.distanceToSqr(x, y, z) <= 64.0D * 64.0D) {
                sl.sendParticles(sp, type, true, x, y, z, count, dx, dy, dz, speed);
            }
        }
    }

    private void tickClientParticles() {
        if (getPodState() == PodState.FALLING && tickCount % 2 == 0) {
            level().addParticle(ParticleTypes.SMOKE, getX(), getY() + 2.3D, getZ(), 0.0D, 0.08D, 0.0D);
        }
        if (getPodMode() == PodMode.CAVERN_CHAIN && getPodState() == PodState.FALLING && getWhipTicks() > 10 && tickCount % 2 == 0) {
            double ry = getY() + 3.5D + level().random.nextDouble() * Math.max(1.0D, Math.min(8.0D, getWinchY() - getY() - 3.5D));
            level().addParticle(ParticleTypes.ELECTRIC_SPARK, getX(), ry, getZ(),
                    (level().random.nextDouble() - 0.5D) * 0.2D, 0.04D, (level().random.nextDouble() - 0.5D) * 0.2D);
        }
    }

    @Override
    public InteractionResult interact(Player player, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND) return InteractionResult.PASS;
        if (level().isClientSide) return InteractionResult.SUCCESS;
        if (!(level() instanceof ServerLevel sl) || !(player instanceof ServerPlayer sp)) {
            return InteractionResult.CONSUME;
        }
        if (getPodState() != PodState.OPENED || !isCargo()) {
            return InteractionResult.PASS;
        }
        if (isLooted()) {
            sp.displayClientMessage(Component.translatable("message.basenexus.drop_pod.empty"), true);
            return InteractionResult.CONSUME;
        }

        setLooted(true);
        openedTimer = 0;
        List<ItemStack> loot = buildPodLoot(sl, sp);
        for (ItemStack stack : loot) {
            if (stack.isEmpty()) continue;
            if (!sp.getInventory().add(stack)) {
                ItemEntity ie = new ItemEntity(sl, getX(), getY() + 1.2D, getZ(), stack);
                sl.addFreshEntity(ie);
            }
        }
        sp.inventoryMenu.broadcastChanges();
        sl.playSound(null, blockPosition(), SoundEvents.PISTON_EXTEND, SoundSource.BLOCKS, 1.0F, 0.9F);
        sl.playSound(null, blockPosition(), SoundEvents.NOTE_BLOCK_CHIME.value(), SoundSource.BLOCKS, 0.85F, 1.4F);
        sendParticlesNearby(sl, ParticleTypes.HAPPY_VILLAGER, getX(), getY() + 1.3D, getZ(), 14, 0.5D, 0.5D, 0.5D, 0.04D);
        sp.displayClientMessage(Component.translatable("message.basenexus.drop_pod.looted"), true);
        return InteractionResult.CONSUME;
    }

    private List<ItemStack> buildPodLoot(ServerLevel sl, ServerPlayer sp) {
        List<ItemStack> out = new ArrayList<>();
        if (getPodMode() == PodMode.SUPPORT_SQUAD) {
            if (supplyRole == 0) {
                out.add(new ItemStack(BaseNexusMod.CORE_REPAIR_KIT.get()));
                out.add(new ItemStack(Items.GOLDEN_CARROT, 4));
                out.add(new ItemStack(Items.GOLDEN_APPLE, 2));
                addOptionalItem(out, "tacz:ammo_box", 2);
            } else {
                out.add(new ItemStack(BaseNexusMod.EMERGENCY_SPARK_CAPACITOR.get()));
                out.add(new ItemStack(BaseNexusMod.CRYO_CHARGE.get(), 2));
                out.add(new ItemStack(BaseNexusMod.NEXUS_CAPACITOR_ITEM.get()));
                out.add(new ItemStack(BaseNexusMod.BIO_FILTER_MASK.get()));
            }
            return out;
        }

        // LOOT_POD dedicated orbital salvage table (ZERO Site-01 dogtag leakage!)
        LootTable table = sl.getServer().reloadableRegistries().getLootTable(ORBITAL_SALVAGE_LOOT);
        LootParams params = new LootParams.Builder(sl)
                .withParameter(LootContextParams.ORIGIN, position())
                .withParameter(LootContextParams.THIS_ENTITY, sp)
                .create(LootContextParamSets.CHEST);
        out.addAll(table.getRandomItems(params));
        addOptionalItem(out, "tacz:ammo_box", 1);
        return out;
    }

    private static void stampLandingScorchRing(ServerLevel sl, BlockPos groundCenter) {
        BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                int d2 = dx * dx + dz * dz;
                if (d2 > 5) continue;
                mp.set(groundCenter.getX() + dx, groundCenter.getY(), groundCenter.getZ() + dz);
                if (DropPodDirector.isProtectedShaftBlock(sl, mp)) continue;
                BlockState cur = sl.getBlockState(mp);
                if (!cur.getFluidState().isEmpty()) continue;
                if (!isNaturalScorchable(cur)) continue;
                BlockState scorched = d2 <= 1 ? Blocks.BASALT.defaultBlockState()
                        : (d2 <= 2 ? Blocks.CRACKED_DEEPSLATE_TILES.defaultBlockState()
                        : Blocks.COARSE_DIRT.defaultBlockState());
                sl.setBlock(mp, scorched, Block.UPDATE_CLIENTS);
            }
        }
    }

    private static boolean isNaturalScorchable(BlockState st) {
        return st.is(Blocks.GRASS_BLOCK) || st.is(Blocks.SAND) || st.is(Blocks.RED_SAND)
                || st.is(Blocks.DIRT) || st.is(Blocks.COARSE_DIRT) || st.is(Blocks.GRAVEL)
                || st.is(Blocks.SNOW_BLOCK);
    }

    private static void addOptionalItem(List<ItemStack> out, String id, int count) {
        Item item = BuiltInRegistries.ITEM.getOptional(ResourceLocation.tryParse(id)).orElse(Items.AIR);
        if (item != Items.AIR) {
            out.add(new ItemStack(item, count));
        }
    }

    private Vec3 findSafeEjectionPos(ServerLevel sl, float targetY) {
        double[] radii = {1.65D, 2.45D};
        float baseYaw = getYRot() * Mth.DEG_TO_RAD;
        for (double r : radii) {
            for (int step = 0; step < 8; step++) {
                double angle = baseYaw + step * (Math.PI * 0.25D);
                double ex = getX() - Math.sin(angle) * r;
                double ez = getZ() + Math.cos(angle) * r;
                BlockPos bp = BlockPos.containing(ex, targetY + 0.1D, ez);
                if (!sl.isLoaded(bp)) continue;
                boolean headClear = sl.getBlockState(bp).getCollisionShape(sl, bp).isEmpty()
                        && sl.getBlockState(bp.above()).getCollisionShape(sl, bp.above()).isEmpty();
                boolean floorSolid = !sl.getBlockState(bp.below()).getCollisionShape(sl, bp.below()).isEmpty();
                if (!headClear || !floorSolid) continue;
                AABB probe = new AABB(ex - 0.35D, targetY + 0.1D, ez - 0.35D, ex + 0.35D, targetY + 1.8D, ez + 0.35D);
                boolean hitsPod = !sl.getEntitiesOfClass(DropPodEntity.class, probe, p -> p != this).isEmpty();
                if (!hitsPod) {
                    return new Vec3(ex, targetY + 0.05D, ez);
                }
            }
        }
        return new Vec3(getX(), targetY + 2.95D, getZ());
    }

    @Override
    protected void removePassenger(Entity passenger) {
        super.removePassenger(passenger);
        if (!level().isClientSide && getPodState() == PodState.FALLING) {
            passenger.fallDistance = 0.0F;
            if (passenger instanceof LivingEntity le) {
                le.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 160, 0, false, true));
                le.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 120, 4, false, false));
            }
        }
    }

    @Override
    protected void positionRider(Entity passenger, Entity.MoveFunction callback) {
        callback.accept(passenger, getX(), getY() + 0.90D, getZ());
    }

    @Override
    protected boolean canAddPassenger(Entity passenger) {
        return getPassengers().isEmpty() && getPodState() == PodState.FALLING;
    }

    @Override
    public boolean dismountsUnderwater() {
        return false;
    }

    @Override
    public boolean isPickable() {
        return !isRemoved();
    }

    @Override
    public boolean isAttackable() {
        return false;
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        return false;
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        setVariant(tag.getString("Variant"));
        setPodState(PodState.byOrdinal(tag.getInt("PodState")));
        setPodMode(PodMode.byOrdinal(tag.getInt("PodMode")));
        setCargo(tag.getBoolean("IsCargo"));
        setLooted(tag.getBoolean("Looted"));
        setTargetY(tag.getFloat("TargetY"));
        setWinchY(tag.contains("WinchY") ? tag.getFloat("WinchY") : (float) getY() + 3.0F);
        setBreachIdx(tag.getInt("BreachIdx"));
        this.breachYs = tag.contains("BreachYs") ? tag.getIntArray("BreachYs") : new int[0];
        this.dragTicks = tag.getInt("DragTicks");
        this.virtProg = tag.getFloat("VirtProg");
        this.startY = tag.contains("StartY") ? tag.getFloat("StartY") : (float) getY();
        this.descentDurationTicks = Math.max(20, tag.getInt("DescentDuration"));
        this.elapsedFallTicks = tag.getInt("ElapsedFallTicks");
        this.impactTimer = tag.getInt("ImpactTimer");
        this.openedTimer = tag.getInt("OpenedTimer");
        this.supplyRole = tag.getInt("SupplyRole");
        this.squadSpawned = tag.getBoolean("SquadSpawned");
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        tag.putString("Variant", getVariant());
        tag.putInt("PodState", getPodState().ordinal());
        tag.putInt("PodMode", getPodMode().ordinal());
        tag.putBoolean("IsCargo", isCargo());
        tag.putBoolean("Looted", isLooted());
        tag.putFloat("TargetY", getTargetY());
        tag.putFloat("WinchY", getWinchY());
        tag.putInt("BreachIdx", getBreachIdx());
        if (breachYs.length > 0) tag.putIntArray("BreachYs", breachYs);
        tag.putInt("DragTicks", dragTicks);
        tag.putFloat("VirtProg", virtProg);
        tag.putFloat("StartY", startY);
        tag.putInt("DescentDuration", descentDurationTicks);
        tag.putInt("ElapsedFallTicks", elapsedFallTicks);
        tag.putInt("ImpactTimer", impactTimer);
        tag.putInt("OpenedTimer", openedTimer);
        tag.putInt("SupplyRole", supplyRole);
        tag.putBoolean("SquadSpawned", squadSpawned);
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "pod_controller", 2, state -> switch (getPodState()) {
            case FALLING -> state.setAndContinue(DESCENT_ANIM);
            case IMPACT -> state.setAndContinue(IMPACT_ANIM);
            case OPENED -> state.setAndContinue(OPEN_HOLD_ANIM);
        }));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }
}
