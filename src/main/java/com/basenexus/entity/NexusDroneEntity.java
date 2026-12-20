package com.basenexus.entity;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.BaseCoreBlockEntity;
import com.basenexus.block.DroneBlackBoxBlockEntity;
import com.basenexus.block.DroneBuildQueue;
import com.basenexus.block.SupplyDepotBlockEntity;
import com.basenexus.compat.ModIntegrations;
import com.basenexus.compat.TaczTurretsCompat;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.neoforged.neoforge.items.IItemHandler;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import software.bernie.geckolib.animatable.GeoEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Летающий дрон Нексуса (GeckoLib 4).
 * 3 роли:
 * - BUILDER: летит над задачей строительства, направляет плазменный луч сборки и ускоряет возведение.
 * - EVACUATOR: отслеживает раненых союзников, подлетает с мед-лучом и эвакуирует в безопасную зону Ядра.
 * - SCOUT: патрулирует периметр щита и подсвечивает врагов/Spore/орды сонарным импульсом.
 */
public class NexusDroneEntity extends PathfinderMob implements GeoEntity {
    public enum Role {
        BUILDER, LOGISTICS, EVACUATOR, SCOUT
    }

    public enum EvacPhase {
        NONE, APPROACHING_BEACON, DESCENDING_CABLE, CARRYING_PLAYER, LANDING_AT_CORE
    }

    private static final EntityDataAccessor<Integer> DATA_ROLE =
            SynchedEntityData.defineId(NexusDroneEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> DATA_WORKING =
            SynchedEntityData.defineId(NexusDroneEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<BlockPos> DATA_BEAM_TARGET =
            SynchedEntityData.defineId(NexusDroneEntity.class, EntityDataSerializers.BLOCK_POS);
    private static final EntityDataAccessor<Integer> DATA_BEAM_COLOR =
            SynchedEntityData.defineId(NexusDroneEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> DATA_EVAC_PHASE =
            SynchedEntityData.defineId(NexusDroneEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Float> DATA_CABLE_LENGTH =
            SynchedEntityData.defineId(NexusDroneEntity.class, EntityDataSerializers.FLOAT);

    private static final RawAnimation IDLE_ANIM = RawAnimation.begin().thenLoop("animation.nexus_drone.idle");
    private static final RawAnimation FLY_ANIM = RawAnimation.begin().thenLoop("animation.nexus_drone.fly");
    private static final RawAnimation WORK_ANIM = RawAnimation.begin().thenLoop("animation.nexus_drone.work");
    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    private BlockPos homeCorePos = BlockPos.ZERO;
    private BlockPos hangarPos = BlockPos.ZERO;
    private int aiCooldown = 0;
    private int evacCooldown = 0;
    private int logisticsCooldown = 0;

    // Ark Physical Evacuation state
    private UUID evacTargetPlayer = null;
    private BlockPos evacBeaconPos = BlockPos.ZERO;
    private int evacCableTicks = 0;
    private int evacStateTicks = 0;
    private int evacWaitRelogTicks = 0;
    private boolean arkTempSpawned = false;
    private long lastShiftAttemptTick = -100L;
    private final Set<ChunkPos> forcedEvacChunks = new HashSet<>();

    // Overwatch Drone Operator state
    @Nullable
    private UUID overwatchOperator = null;
    private BlockPos overwatchTablePos = BlockPos.ZERO;
    private int overwatchTimeoutTicks = 0;
    private float overwatchFwd = 0.0F;
    private float overwatchStrafe = 0.0F;
    private float overwatchVert = 0.0F;
    private float overwatchYaw = 0.0F;
    private float overwatchPitch = 0.0F;
    private int spotlightTicks = 0;
    private BlockPos spotlightTarget = BlockPos.ZERO;
    private int spotlightCooldown = 0;
    private int dropCooldown = 0;
    private int pulseCooldown = 0;
    private final List<UUID> activeParachuteDrops = new ArrayList<>();

    public NexusDroneEntity(EntityType<? extends PathfinderMob> type, Level level) {
        super(type, level);
        this.setNoGravity(true);
        this.setPersistenceRequired();
        this.noPhysics = true; // Hover smoothly over core spires, pylons, and walls without suffocating
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_ROLE, Role.SCOUT.ordinal());
        builder.define(DATA_WORKING, false);
        builder.define(DATA_BEAM_TARGET, BlockPos.ZERO);
        builder.define(DATA_BEAM_COLOR, 0x00E5FF);
        builder.define(DATA_EVAC_PHASE, EvacPhase.NONE.ordinal());
        builder.define(DATA_CABLE_LENGTH, 0.0F);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 30.0D)
                .add(Attributes.MOVEMENT_SPEED, 0.40D)
                .add(Attributes.FLYING_SPEED, 0.55D)
                .add(Attributes.ARMOR, 6.0D);
    }

    @Override
    public boolean isInvulnerableTo(DamageSource source) {
        // Never die from clipping into core pylons, blocks, fire, or fall damage
        if (source.is(DamageTypes.IN_WALL)
                || source.is(DamageTypes.FALL)
                || source.is(DamageTypes.CRAMMING)
                || source.is(DamageTypes.IN_FIRE)
                || source.is(DamageTypes.ON_FIRE)
                || source.is(DamageTypes.LAVA)
                || source.is(DamageTypes.HOT_FLOOR)) {
            return true;
        }
        return super.isInvulnerableTo(source);
    }

    @Override
    public boolean causeFallDamage(float fallDistance, float multiplier, DamageSource source) {
        return false;
    }

    public Role getRole() {
        int ord = this.entityData.get(DATA_ROLE);
        Role[] vals = Role.values();
        return (ord >= 0 && ord < vals.length) ? vals[ord] : Role.SCOUT;
    }

    public void setRole(Role role) {
        this.entityData.set(DATA_ROLE, role.ordinal());
    }

    public boolean isWorking() {
        return this.entityData.get(DATA_WORKING);
    }

    public void setWorking(boolean working) {
        this.entityData.set(DATA_WORKING, working);
    }

    public void setHomeCorePos(BlockPos pos) {
        this.homeCorePos = pos.immutable();
    }

    public BlockPos getHomeCorePos() {
        return homeCorePos;
    }

    public void setHangarPos(BlockPos pos) {
        this.hangarPos = pos.immutable();
    }

    public BlockPos getHangarPos() {
        return hangarPos;
    }

    public BlockPos getBeamTarget() {
        return this.entityData.get(DATA_BEAM_TARGET);
    }

    public int getBeamColor() {
        return this.entityData.get(DATA_BEAM_COLOR);
    }

    public EvacPhase getEvacPhase() {
        int ord = this.entityData.get(DATA_EVAC_PHASE);
        EvacPhase[] vals = EvacPhase.values();
        return (ord >= 0 && ord < vals.length) ? vals[ord] : EvacPhase.NONE;
    }

    public void setEvacPhase(EvacPhase phase) {
        this.entityData.set(DATA_EVAC_PHASE, phase.ordinal());
    }

    public float getEvacCableLength() {
        return this.entityData.get(DATA_CABLE_LENGTH);
    }

    public void setEvacCableLength(float len) {
        this.entityData.set(DATA_CABLE_LENGTH, Mth.clamp(len, 0.0F, 3.0F));
    }

    public boolean isArkEvacActive() {
        return getEvacPhase() != EvacPhase.NONE;
    }

    public boolean isAirborneEvacLocked() {
        return getEvacPhase() == EvacPhase.CARRYING_PLAYER;
    }

    public void setArkTempSpawned(boolean temp) {
        this.arkTempSpawned = temp;
    }

    public void startArkEvacuation(UUID playerUuid, BlockPos beaconPos, BlockPos corePos) {
        setRole(Role.EVACUATOR);
        this.homeCorePos = corePos.immutable();
        this.evacTargetPlayer = playerUuid;
        this.evacBeaconPos = beaconPos.immutable();
        this.evacCableTicks = 0;
        this.evacStateTicks = 0;
        this.evacWaitRelogTicks = 0;
        setEvacCableLength(0.0F);
        setEvacPhase(EvacPhase.APPROACHING_BEACON);
        setWorking(true);
    }

    /**
     * Anti-accidental-Shift protection while airborne:
     * requires an explicit double-crouch within 25 ticks to abort mid-air.
     */
    public boolean allowExplicitDismount(Entity passenger) {
        if (!isAirborneEvacLocked()) {
            return true;
        }
        long now = level().getGameTime();
        long dt = now - lastShiftAttemptTick;
        if (dt >= 3L && dt <= 25L) {
            lastShiftAttemptTick = -100L;
            if (passenger instanceof net.minecraft.world.entity.LivingEntity le) {
                le.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 120, 0, false, true));
            }
            if (passenger instanceof Player p) {
                p.displayClientMessage(Component.literal("§c[Дрон «Ковчег»]: §eЭкстренный сброс! Эвакуация прервана."), true);
            }
            abortArkEvac();
            return true;
        }
        lastShiftAttemptTick = now;
        if (passenger instanceof Player p) {
            p.displayClientMessage(Component.literal("§e[Дрон «Ковчег»]: Нажмите Shift ещё раз в течение 1 сек для экстренного сброса!"), true);
        }
        return false;
    }

    public void abortArkEvac() {
        setEvacPhase(EvacPhase.NONE);
        setEvacCableLength(0.0F);
        setWorking(false);
        this.evacTargetPlayer = null;
        this.evacBeaconPos = BlockPos.ZERO;
        this.evacCableTicks = 0;
        this.evacStateTicks = 0;
        this.evacWaitRelogTicks = 0;
        if (level() instanceof ServerLevel sl) {
            clearEvacChunkLoading(sl);
        }
    }

    @Override
    protected Vec3 getPassengerAttachmentPoint(Entity passenger, EntityDimensions dimensions, float partialTick) {
        if (isArkEvacActive()) {
            return new Vec3(0.0D, -1.8D, 0.0D);
        }
        return super.getPassengerAttachmentPoint(passenger, dimensions, partialTick);
    }

    public static void onPlayerLoggedIn(ServerPlayer player) {
        if (!(player.level() instanceof ServerLevel sl)) return;
        List<NexusDroneEntity> drones = sl.getEntitiesOfClass(
                NexusDroneEntity.class,
                player.getBoundingBox().inflate(64.0D),
                d -> d.isAlive() && d.isArkEvacActive()
                        && player.getUUID().equals(d.evacTargetPlayer)
                        && (d.getEvacPhase() == EvacPhase.CARRYING_PLAYER || d.getEvacPhase() == EvacPhase.LANDING_AT_CORE)
        );
        if (!drones.isEmpty() && !player.isPassenger()) {
            NexusDroneEntity drone = drones.get(0);
            player.startRiding(drone, true);
            player.displayClientMessage(Component.literal("§b[Дрон «Ковчег»]: §aСоединение восстановлено — продолжаем эвакуацию!"), true);
        }
    }

    private void updateEvacChunkLoading(ServerLevel sl, Vec3 vel) {
        ChunkPos curr = new ChunkPos(blockPosition());
        double hLen = Math.hypot(vel.x, vel.z);
        int fwdX = hLen > 0.05D ? (int) Math.round((vel.x / hLen) * 2.0D) : 0;
        int fwdZ = hLen > 0.05D ? (int) Math.round((vel.z / hLen) * 2.0D) : 0;
        ChunkPos fwd = new ChunkPos(curr.x + fwdX, curr.z + fwdZ);

        Set<ChunkPos> desired = new HashSet<>();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                desired.add(new ChunkPos(curr.x + dx, curr.z + dz));
                desired.add(new ChunkPos(fwd.x + dx, fwd.z + dz));
            }
        }
        for (ChunkPos old : forcedEvacChunks) {
            if (!desired.contains(old)) {
                sl.setChunkForced(old.x, old.z, false);
            }
        }
        for (ChunkPos cp : desired) {
            if (!forcedEvacChunks.contains(cp)) {
                sl.setChunkForced(cp.x, cp.z, true);
            }
        }
        forcedEvacChunks.clear();
        forcedEvacChunks.addAll(desired);
    }

    private void clearEvacChunkLoading(ServerLevel sl) {
        if (forcedEvacChunks.isEmpty()) return;
        for (ChunkPos cp : forcedEvacChunks) {
            sl.setChunkForced(cp.x, cp.z, false);
        }
        forcedEvacChunks.clear();
    }

    private void setBeam(BlockPos target, int colorRgb) {
        this.entityData.set(DATA_BEAM_TARGET, target != null ? target : BlockPos.ZERO);
        this.entityData.set(DATA_BEAM_COLOR, colorRgb);
    }

    private void steerSmoothly(double tx, double ty, double tz, double maxSpeed) {
        double dx = tx - getX();
        double dy = ty - getY();
        double dz = tz - getZ();
        double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
        Vec3 cur = getDeltaMovement();
        if (dist < 0.08D) {
            setDeltaMovement(cur.scale(0.65D));
            return;
        }
        double speed = Math.min(maxSpeed, dist * 0.22D);
        double vx = Mth.lerp(0.28D, cur.x, (dx / dist) * speed);
        double vy = Mth.lerp(0.28D, cur.y, (dy / dist) * speed);
        double vz = Mth.lerp(0.28D, cur.z, (dz / dist) * speed);
        setDeltaMovement(vx, vy, vz);

        if (dx * dx + dz * dz > 0.01D) {
            float targetYaw = (float) (Mth.atan2(dz, dx) * (180.0D / Math.PI)) - 90.0F;
            float newYaw = Mth.rotLerp(0.25F, getYRot(), targetYaw);
            setYRot(newYaw);
            yBodyRot = newYaw;
            yHeadRot = newYaw;
        }
    }

    private void emitBeamParticles(ServerLevel sl, double tx, double ty, double tz, boolean medBeam) {
        double sx = getX();
        double sy = getY() + 0.2D;
        double sz = getZ();
        int steps = 5;
        for (int i = 1; i <= steps; i++) {
            double f = i / (double) steps;
            double px = Mth.lerp(f, sx, tx);
            double py = Mth.lerp(f, sy, ty);
            double pz = Mth.lerp(f, sz, tz);
            sl.sendParticles(medBeam ? ParticleTypes.HAPPY_VILLAGER : ParticleTypes.END_ROD, px, py, pz, 1, 0.02, 0.02, 0.02, 0.0);
        }
        sl.sendParticles(medBeam ? ParticleTypes.HEART : ParticleTypes.ELECTRIC_SPARK, tx, ty, tz, 2, 0.15, 0.15, 0.15, 0.02);
    }

    @Override
    public void tick() {
        this.noPhysics = true;
        super.tick();
        if (level().isClientSide || !(level() instanceof ServerLevel sl)) {
            return;
        }
        if (evacCooldown > 0) evacCooldown--;
        if (logisticsCooldown > 0) logisticsCooldown--;
        if (spotlightCooldown > 0) spotlightCooldown--;
        if (dropCooldown > 0) dropCooldown--;
        if (pulseCooldown > 0) pulseCooldown--;

        tickParachuteDrops(sl);
        tickSpotlight(sl);

        if (overwatchOperator != null) {
            tickOverwatchControl(sl);
            return;
        }

        // Passive self-repair slowly when idle
        if (tickCount % 60 == 0 && getHealth() < getMaxHealth()) {
            heal(1.0F);
        }

        Role role = getRole();
        BaseCoreBlockEntity homeCore = (homeCorePos != BlockPos.ZERO && sl.isLoaded(homeCorePos)
                && sl.getBlockEntity(homeCorePos) instanceof BaseCoreBlockEntity c) ? c : null;
        int coreTier = homeCore != null ? homeCore.getTier() : 1;
        double safeOrbitRadius = 5.5D + coreTier * 0.75D;
        double safeOrbitHeight = 6.5D + (coreTier >= 4 ? 2.5D : 0.0D);

        if (role == Role.BUILDER) {
            boolean buildingNow = false;
            if (homeCore != null && !homeCore.getDroneBuildQueue().isEmpty()) {
                DroneBuildQueue.BuildTask task = homeCore.getDroneBuildQueue().peek();
                if (task != null) {
                    buildingNow = true;
                    double tx = task.pos.getX() + 0.5D;
                    double ty = task.pos.getY() + 2.35D;
                    double tz = task.pos.getZ() + 0.5D;
                    steerSmoothly(tx, ty, tz, 0.62D);

                    double distSq = distanceToSqr(tx, ty, tz);
                    if (distSq <= 25.0D) {
                        setBeam(task.pos, 0x00E5FF); // Real 3D cyan volumetric construction laser beam!
                        if (tickCount % 4 == 0) {
                            sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, task.pos.getX() + 0.5, task.pos.getY() + 0.5, task.pos.getZ() + 0.5, 2, 0.2, 0.2, 0.2, 0.03);
                        }
                        if (homeCore.getEnergyStored() >= 8) {
                            homeCore.drawEnergy(8);
                        }
                    } else {
                        setBeam(BlockPos.ZERO, 0x00E5FF);
                    }
                }
            }
            if (!buildingNow && homeCorePos != BlockPos.ZERO) {
                setBeam(BlockPos.ZERO, 0x00E5FF);
                // Auto-repair damaged RTS ConstructedStructures around the Core!
                if (tickCount % 40 == 0 && homeCore != null) {
                    com.basenexus.block.BaseStructureManager.get(sl).repairDamagedNear(sl, homeCorePos, homeCore.getShieldRadius() + 12.0D, 15.0F);
                }
                double angle = (tickCount * 0.035D) + (getId() * 1.7D);
                double tx = homeCorePos.getX() + 0.5D + Math.cos(angle) * safeOrbitRadius;
                double ty = homeCorePos.getY() + safeOrbitHeight + Math.sin(tickCount * 0.07D + getId()) * 0.6D;
                double tz = homeCorePos.getZ() + 0.5D + Math.sin(angle) * safeOrbitRadius;
                steerSmoothly(tx, ty, tz, 0.35D);
            }
            setWorking(buildingNow);
            return;
        }

        if (role == Role.LOGISTICS && homeCorePos != BlockPos.ZERO) {
            double scanR = homeCore != null ? Math.max(24.0D, homeCore.getShieldRadius() + 12.0D) : 32.0D;
            Entity lowTurret = TaczTurretsCompat.findLowAmmoTurret(sl, homeCorePos, scanR, homeCore);
            if (lowTurret != null) {
                setWorking(true);
                steerSmoothly(lowTurret.getX(), lowTurret.getY() + 2.0D, lowTurret.getZ(), 0.60D);
                if (distanceToSqr(lowTurret) <= 36.0D) {
                    setBeam(lowTurret.blockPosition(), 0xFFBB22); // Real 3D amber logistics transfer beam!
                } else {
                    setBeam(BlockPos.ZERO, 0xFFBB22);
                }
                if (logisticsCooldown <= 0 && distanceToSqr(lowTurret) <= 25.0D) {
                    List<IItemHandler> handlers = SupplyDepotBlockEntity.collectAllHandlersNear(sl, homeCorePos, scanR);
                    int loaded = TaczTurretsCompat.refillTurretFromHandlers(lowTurret, handlers, 32);
                    if (loaded > 0) {
                        sl.playSound(null, lowTurret.blockPosition(), SoundEvents.ARMOR_EQUIP_IRON.value(), SoundSource.BLOCKS, 0.7F, 1.35F);
                        sl.sendParticles(ParticleTypes.HAPPY_VILLAGER, lowTurret.getX(), lowTurret.getY() + 1.0D, lowTurret.getZ(), 8, 0.35, 0.35, 0.35, 0.05);
                    }
                    logisticsCooldown = 40;
                }
                return;
            }
            setBeam(BlockPos.ZERO, 0xFFBB22);
            setWorking(false);
            double angle = (tickCount * 0.032D) + (getId() * 1.4D);
            BlockPos anchor = hangarPos != BlockPos.ZERO ? hangarPos : homeCorePos;
            double tx = anchor.getX() + 0.5D + Math.cos(angle) * 4.5D;
            double ty = anchor.getY() + 4.8D + Math.sin(tickCount * 0.07D) * 0.4D;
            double tz = anchor.getZ() + 0.5D + Math.sin(angle) * 4.5D;
            steerSmoothly(tx, ty, tz, 0.35D);
            return;
        }

        if (role == Role.EVACUATOR && homeCorePos != BlockPos.ZERO) {
            if (isArkEvacActive()) {
                tickArkEvacuation(sl, homeCore);
                return;
            }
            double scanR = homeCore != null ? Math.max(24.0D, homeCore.getShieldRadius() + 12.0D) : 28.0D;
            List<Player> injured = sl.getEntitiesOfClass(Player.class, new AABB(homeCorePos).inflate(scanR), p ->
                    p.isAlive()
                            && !p.isSpectator()
                            && p.getHealth() <= p.getMaxHealth() * 0.45F
                            && (homeCore == null || homeCore.isOwnerOrAlly(p.getUUID()))
            );
            if (!injured.isEmpty()) {
                Player target = injured.get(0);
                setWorking(true);
                steerSmoothly(target.getX(), target.getY() + 2.4D, target.getZ(), 0.70D);
                if (tickCount % 3 == 0 && distanceToSqr(target) <= 36.0D) {
                    emitBeamParticles(sl, target.getX(), target.getY() + 1.0D, target.getZ(), true);
                }
                if (evacCooldown <= 0 && (distanceToSqr(target) <= 25.0D || target.getHealth() <= target.getMaxHealth() * 0.25F)) {
                    double safeX = homeCorePos.getX() + 0.5D + 3.2D;
                    double safeY = homeCorePos.getY() + 1.0D;
                    double safeZ = homeCorePos.getZ() + 0.5D + 3.2D;
                    target.teleportTo(safeX, safeY, safeZ);
                    target.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 120, 1, false, true));
                    target.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 80, 1, false, true));
                    sl.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, safeX, safeY + 1.0D, safeZ, 18, 0.5, 0.8, 0.5, 0.15);
                    target.displayClientMessage(Component.literal("§b[Дрон-Эвакуатор]: §aВы доставлены в безопасную зону Ядра!"), true);
                    evacCooldown = 200;
                }
                return;
            }
            setWorking(false);
            double angle = (tickCount * 0.032D) + (getId() * 2.1D);
            double tx = homeCorePos.getX() + 0.5D + Math.cos(angle) * (safeOrbitRadius + 1.5D);
            double ty = homeCorePos.getY() + safeOrbitHeight + 0.8D + Math.sin(tickCount * 0.06D) * 0.5D;
            double tz = homeCorePos.getZ() + 0.5D + Math.sin(angle) * (safeOrbitRadius + 1.5D);
            steerSmoothly(tx, ty, tz, 0.35D);
            return;
        }

        // SCOUT: patrol outer perimeter of the shield (or nearest active Outpost Node) & highlight/survey Spore/Hordes/POIs
        if (homeCorePos != BlockPos.ZERO) {
            double patrolR = homeCore != null ? Math.max(safeOrbitRadius + 2.0D, homeCore.getShieldRadius() * 0.82D) : 12.0D;
            double angle = (tickCount * 0.025D) + (getId() * 1.9D);
            double tx = homeCorePos.getX() + 0.5D + Math.cos(angle) * patrolR;
            double ty = homeCorePos.getY() + safeOrbitHeight + 2.0D + Math.sin(tickCount * 0.05D + getId()) * 1.0D;
            double tz = homeCorePos.getZ() + 0.5D + Math.sin(angle) * patrolR;
            steerSmoothly(tx, ty, tz, 0.48D);
        } else {
            com.basenexus.block.OutpostNodeBlockEntity nearestOutpost =
                    com.basenexus.block.InfectedCoreRegistry.findNearestActiveOutpost(sl, blockPosition(), 96.0D);
            if (nearestOutpost != null) {
                BlockPos op = nearestOutpost.getBlockPos();
                double angle = (tickCount * 0.025D) + (getId() * 1.9D);
                steerSmoothly(op.getX() + 0.5D + Math.cos(angle) * 9.0D,
                        op.getY() + 6.5D + Math.sin(tickCount * 0.05D) * 0.8D,
                        op.getZ() + 0.5D + Math.sin(angle) * 9.0D, 0.45D);
            }
        }

        if (aiCooldown > 0) {
            aiCooldown--;
            return;
        }
        aiCooldown = 30;

        AABB scan = getBoundingBox().inflate(48.0D);
        List<Mob> threats = sl.getEntitiesOfClass(Mob.class, scan, ModIntegrations::isHostileThreat);
        setWorking(!threats.isEmpty());
        int sporeCount = 0;
        int hordeCount = 0;
        for (Mob m : threats) {
            m.addEffect(new MobEffectInstance(MobEffects.GLOWING, 100, 0, false, false));
            if (ModIntegrations.isSporeEntity(m)) sporeCount++;
            if (ModIntegrations.isHordeEntity(m)) hordeCount++;
        }
        Mob designated = TaczTurretsCompat.selectPriorityThreat(threats, blockPosition());
        if (designated != null) {
            TaczTurretsCompat.markLaserDesignated(designated, sl, 100);
            designated.addEffect(new MobEffectInstance(MobEffects.GLOWING, 100, 0, false, false));
            setBeam(designated.blockPosition(), 0xFF3344);
            emitBeamParticles(sl, designated.getX(), designated.getY() + designated.getBbHeight() * 0.5D, designated.getZ(), false);
            TaczTurretsCompat.alertFriendlyTurrets(sl, blockPosition(), 48.0D, homeCore, designated);
        } else {
            setBeam(BlockPos.ZERO, 0x00E5FF);
        }
        int hiveminds = com.basenexus.block.InfectedCoreBlockEntity.querySporeHiveminds(sl);
        int biomass = sporeCount + hiveminds * 5;
        com.basenexus.block.InfectedCoreBlockEntity nearestPoi =
                com.basenexus.block.InfectedCoreRegistry.findNearestInfectedCore(sl, blockPosition(), 384.0D);
        BlockPos poiPos = nearestPoi != null ? nearestPoi.getBlockPos() : BlockPos.ZERO;
        int poiTier = nearestPoi != null ? nearestPoi.getTier() : 0;
        for (com.basenexus.block.OutpostNodeBlockEntity node : com.basenexus.block.InfectedCoreRegistry.getOutpostNodes(sl)) {
            if (node.isActive() && node.getBlockPos().distSqr(blockPosition()) <= 128.0D * 128.0D) {
                node.receiveScoutRecon(sl, biomass, hordeCount, poiPos, poiTier);
            }
        }
        if (!threats.isEmpty()) {
            sl.sendParticles(ParticleTypes.END_ROD, getX(), getY(), getZ(), 6, 0.8, 0.2, 0.8, 0.05);
        }
    }

    private void tickArkEvacuation(ServerLevel sl, BaseCoreBlockEntity homeCore) {
        evacStateTicks++;
        updateEvacChunkLoading(sl, getDeltaMovement());
        EvacPhase phase = getEvacPhase();
        ServerPlayer target = evacTargetPlayer != null ? sl.getServer().getPlayerList().getPlayer(evacTargetPlayer) : null;

        if (phase == EvacPhase.APPROACHING_BEACON) {
            if (evacBeaconPos == BlockPos.ZERO || evacStateTicks > 2400) {
                abortArkEvac();
                return;
            }
            double tx = evacBeaconPos.getX() + 0.5D;
            double tz = evacBeaconPos.getZ() + 0.5D;
            double horizDist = Math.hypot(tx - getX(), tz - getZ());
            int surfaceY = sl.getHeight(Heightmap.Types.MOTION_BLOCKING, blockPosition().getX(), blockPosition().getZ());
            double cruiseY = Math.max(evacBeaconPos.getY() + 18.0D, surfaceY + 14.0D);
            double ty = horizDist > 14.0D ? cruiseY : (evacBeaconPos.getY() + 3.4D);

            steerSmoothly(tx, ty, tz, 0.90D);
            if (target != null && tickCount % 20 == 0) {
                double dist3d = Math.sqrt(distanceToSqr(tx, evacBeaconPos.getY() + 3.4D, tz));
                int etaSec = Math.max(1, (int) Math.ceil(dist3d / 18.0D) + 1);
                target.displayClientMessage(Component.literal(
                        "§b[Ковчег] §fПодлёт дрона: §eETA " + etaSec + "с §7| §fДистанция: §b" + Math.round(dist3d) + "м"), true);
            }
            if (tickCount % 5 == 0) {
                sl.sendParticles(ParticleTypes.END_ROD, getX(), getY() - 0.2D, getZ(), 2, 0.1, 0.1, 0.1, 0.01);
            }
            if (horizDist <= 3.5D && Math.abs(getY() - (evacBeaconPos.getY() + 3.4D)) <= 2.2D) {
                setEvacPhase(EvacPhase.DESCENDING_CABLE);
                evacCableTicks = 0;
                sl.playSound(null, blockPosition(), SoundEvents.BEACON_AMBIENT, SoundSource.NEUTRAL, 0.9F, 1.3F);
            }
            return;
        }

        if (phase == EvacPhase.DESCENDING_CABLE) {
            double tx = evacBeaconPos.getX() + 0.5D;
            double ty = evacBeaconPos.getY() + 3.4D;
            double tz = evacBeaconPos.getZ() + 0.5D;
            steerSmoothly(tx, ty, tz, 0.25D);
            evacCableTicks++;
            float cable = Math.min(1.8F, (evacCableTicks / 24.0F) * 1.8F);
            setEvacCableLength(cable);
            if (target != null && evacCableTicks % 20 == 1) {
                int etaSec = Math.max(1, (24 - evacCableTicks + 19) / 20);
                int dist = (int) Math.round(Math.sqrt(distanceToSqr(tx, evacBeaconPos.getY() + 0.5D, tz)));
                target.displayClientMessage(Component.literal(
                        "§b[Ковчег] §fПодлёт дрона: §eETA " + etaSec + "с §7| §fДистанция: §b" + dist + "м"), true);
            }
            if (tickCount % 3 == 0) {
                sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, getX(), getY() - cable, getZ(), 3, 0.12, 0.15, 0.12, 0.01);
            }
            if (evacCableTicks >= 24) {
                if (target != null && target.isAlive() && !target.isSpectator()
                        && target.distanceToSqr(tx, evacBeaconPos.getY() + 0.5D, tz) <= 256.0D) {
                    target.stopRiding();
                    target.setPos(getX(), getY() - 1.8D, getZ());
                    target.startRiding(this, true);
                    target.displayClientMessage(Component.literal("§b[Дрон «Ковчег»]: §aЗахват выполнен! Полёт к Ядру Базы..."), true);
                    sl.playSound(null, blockPosition(), SoundEvents.CHAIN_PLACE, SoundSource.NEUTRAL, 1.0F, 1.2F);
                    setEvacPhase(EvacPhase.CARRYING_PLAYER);
                    evacStateTicks = 0;
                } else if (evacCableTicks > 200) {
                    if (target != null) {
                        target.displayClientMessage(Component.literal("§e[Дрон «Ковчег»]: Пилот не найден у маяка. Отмена эвакуации."), true);
                    }
                    abortArkEvac();
                }
            }
            return;
        }

        if (phase == EvacPhase.CARRYING_PLAYER) {
            if (target == null || !target.isAlive() || target.isSpectator()) {
                // Relog safety: hover in place and wait up to 60s for player reconnect
                setDeltaMovement(getDeltaMovement().scale(0.6D));
                evacWaitRelogTicks++;
                if (evacWaitRelogTicks > 1200) {
                    abortArkEvac();
                }
                return;
            }
            evacWaitRelogTicks = 0;
            if (target.getVehicle() != this) {
                // Re-attach if dismounted unexpectedly without explicit abort
                target.startRiding(this, true);
            }
            double tx = homeCorePos.getX() + 0.5D + 2.5D;
            double tz = homeCorePos.getZ() + 0.5D + 2.5D;
            double horizDist = Math.hypot(tx - getX(), tz - getZ());
            int surfaceY = sl.getHeight(Heightmap.Types.MOTION_BLOCKING, blockPosition().getX(), blockPosition().getZ());
            double cruiseY = Math.max(Math.max(homeCorePos.getY() + 26.0D, evacBeaconPos.getY() + 24.0D), surfaceY + 20.0D);
            double ty = horizDist > 12.0D ? cruiseY : (homeCorePos.getY() + 5.0D);

            steerSmoothly(tx, ty, tz, 0.92D);
            if (tickCount % 4 == 0) {
                sl.sendParticles(ParticleTypes.END_ROD, getX(), getY() + 0.1D, getZ(), 2, 0.15, 0.05, 0.15, 0.01);
            }
            if (horizDist <= 6.0D) {
                setEvacPhase(EvacPhase.LANDING_AT_CORE);
                evacStateTicks = 0;
            }
            return;
        }

        if (phase == EvacPhase.LANDING_AT_CORE) {
            double tx = homeCorePos.getX() + 0.5D + 2.5D;
            double ty = homeCorePos.getY() + 2.8D;
            double tz = homeCorePos.getZ() + 0.5D + 2.5D;
            steerSmoothly(tx, ty, tz, 0.35D);
            if (distanceToSqr(tx, ty, tz) <= 4.5D || evacStateTicks > 200) {
                ejectPassengers();
                if (target != null && target.isAlive()) {
                    target.teleportTo(tx, homeCorePos.getY() + 1.0D, tz);
                    target.setDeltaMovement(Vec3.ZERO);
                    target.fallDistance = 0.0F;
                    target.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 140, 1, false, true));
                    target.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 100, 1, false, true));
                    target.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, 40, 0, false, false));
                    sl.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, tx, homeCorePos.getY() + 1.8D, tz, 24, 0.5, 0.8, 0.5, 0.15);
                    sl.playSound(null, homeCorePos, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 1.0F, 1.3F);
                    target.displayClientMessage(Component.literal("§b[Дрон «Ковчег»]: §aВы успешно доставлены на базу!"), true);
                }
                abortArkEvac();
                if (arkTempSpawned) {
                    discard();
                }
            }
        }
    }

    @Override
    public void die(DamageSource cause) {
        if (level() instanceof ServerLevel sl) {
            clearEvacChunkLoading(sl);
        }
        super.die(cause);
        if (level() instanceof ServerLevel sl) {
            BlockPos dropPos = blockPosition();
            for (int dy = 0; dy < 16; dy++) {
                BlockPos below = dropPos.below();
                if (!sl.isLoaded(below)) break;
                if (!sl.getBlockState(below).isAir() && sl.getBlockState(below).isSolidRender(sl, below)) {
                    break;
                }
                dropPos = below;
            }
            if (sl.isLoaded(dropPos) && sl.getBlockState(dropPos).canBeReplaced()) {
                sl.setBlock(dropPos, BaseNexusMod.DRONE_BLACK_BOX_BLOCK.get().defaultBlockState(), 3);
                if (sl.getBlockEntity(dropPos) instanceof DroneBlackBoxBlockEntity box) {
                    box.populateDefaultLoot(getRole(), sl.random);
                }
                sl.sendParticles(ParticleTypes.EXPLOSION, dropPos.getX() + 0.5, dropPos.getY() + 0.5, dropPos.getZ() + 0.5, 2, 0.2, 0.2, 0.2, 0.02);
            }
        }
    }

    @Override
    public void remove(RemovalReason reason) {
        if (level() instanceof ServerLevel sl) {
            clearEvacChunkLoading(sl);
        }
        super.remove(reason);
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putString("DroneRole", getRole().name());
        tag.putLong("HomeCore", homeCorePos.asLong());
        tag.putLong("HangarPos", hangarPos.asLong());
        tag.putString("EvacPhase", getEvacPhase().name());
        tag.putFloat("EvacCableLength", getEvacCableLength());
        if (evacTargetPlayer != null) {
            tag.putUUID("EvacTargetPlayer", evacTargetPlayer);
        }
        tag.putLong("EvacBeaconPos", evacBeaconPos.asLong());
        tag.putInt("EvacCableTicks", evacCableTicks);
        tag.putInt("EvacStateTicks", evacStateTicks);
        tag.putInt("EvacWaitRelogTicks", evacWaitRelogTicks);
        tag.putBoolean("ArkTempSpawned", arkTempSpawned);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        try {
            setRole(Role.valueOf(tag.getString("DroneRole")));
        } catch (IllegalArgumentException ignored) {
            setRole(Role.SCOUT);
        }
        homeCorePos = BlockPos.of(tag.getLong("HomeCore"));
        hangarPos = tag.contains("HangarPos") ? BlockPos.of(tag.getLong("HangarPos")) : BlockPos.ZERO;
        try {
            setEvacPhase(tag.contains("EvacPhase") ? EvacPhase.valueOf(tag.getString("EvacPhase")) : EvacPhase.NONE);
        } catch (IllegalArgumentException ignored) {
            setEvacPhase(EvacPhase.NONE);
        }
        setEvacCableLength(tag.getFloat("EvacCableLength"));
        evacTargetPlayer = tag.hasUUID("EvacTargetPlayer") ? tag.getUUID("EvacTargetPlayer") : null;
        evacBeaconPos = tag.contains("EvacBeaconPos") ? BlockPos.of(tag.getLong("EvacBeaconPos")) : BlockPos.ZERO;
        evacCableTicks = tag.getInt("EvacCableTicks");
        evacStateTicks = tag.getInt("EvacStateTicks");
        evacWaitRelogTicks = tag.getInt("EvacWaitRelogTicks");
        arkTempSpawned = tag.getBoolean("ArkTempSpawned");
    }

    public void setOverwatchOperator(@Nullable UUID operatorUuid, BlockPos tablePos) {
        this.overwatchOperator = operatorUuid;
        this.overwatchTablePos = tablePos != null ? tablePos.immutable() : BlockPos.ZERO;
        this.overwatchTimeoutTicks = 0;
        this.overwatchFwd = 0.0F;
        this.overwatchStrafe = 0.0F;
        this.overwatchVert = 0.0F;
        if (operatorUuid != null) {
            this.overwatchYaw = getYRot();
            this.overwatchPitch = getXRot();
            setWorking(true);
        } else {
            setWorking(false);
        }
    }

    public boolean isOverwatchControlled() {
        return overwatchOperator != null;
    }

    @Nullable
    public UUID getOverwatchOperator() {
        return overwatchOperator;
    }

    public int getSpotlightCooldown() { return spotlightCooldown; }
    public int getDropCooldown() { return dropCooldown; }
    public int getPulseCooldown() { return pulseCooldown; }

    public void applyOverwatchInput(UUID playerUuid, float fwd, float strafe, float vert, float yaw, float pitch) {
        if (overwatchOperator == null || !overwatchOperator.equals(playerUuid)) return;
        this.overwatchFwd = Mth.clamp(fwd, -1.0F, 1.0F);
        this.overwatchStrafe = Mth.clamp(strafe, -1.0F, 1.0F);
        this.overwatchVert = Mth.clamp(vert, -1.0F, 1.0F);
        this.overwatchYaw = yaw;
        this.overwatchPitch = Mth.clamp(pitch, -89.0F, 89.0F);
        this.overwatchTimeoutTicks = 0;
    }

    private void tickOverwatchControl(ServerLevel sl) {
        overwatchTimeoutTicks++;
        ServerPlayer op = sl.getServer().getPlayerList().getPlayer(overwatchOperator);
        if (op == null || !op.isAlive() || op.level() != sl || overwatchTimeoutTicks > 100
                || (overwatchTablePos != BlockPos.ZERO && op.blockPosition().distSqr(overwatchTablePos) > 16.0D * 16.0D)) {
            setOverwatchOperator(null, BlockPos.ZERO);
            return;
        }

        double speed = 0.65D;
        double yawRad = Math.toRadians(overwatchYaw);
        double fx = -Math.sin(yawRad);
        double fz = Math.cos(yawRad);
        double rx = Math.cos(yawRad);
        double rz = Math.sin(yawRad);

        double vx = (fx * overwatchFwd - rx * overwatchStrafe) * speed;
        double vz = (fz * overwatchFwd - rz * overwatchStrafe) * speed;
        double vy = overwatchVert * 0.45D;

        // Clamp within safe operational radius of homeCorePos
        if (homeCorePos != BlockPos.ZERO) {
            double maxR = 160.0D;
            double nx = getX() + vx - (homeCorePos.getX() + 0.5D);
            double nz = getZ() + vz - (homeCorePos.getZ() + 0.5D);
            if (nx * nx + nz * nz > maxR * maxR) {
                vx = 0.0D;
                vz = 0.0D;
            }
        }

        Vec3 cur = getDeltaMovement();
        setDeltaMovement(Mth.lerp(0.35D, cur.x, vx), Mth.lerp(0.35D, cur.y, vy), Mth.lerp(0.35D, cur.z, vz));
        setYRot(overwatchYaw);
        setXRot(overwatchPitch);
        yBodyRot = overwatchYaw;
        yHeadRot = overwatchYaw;
    }

    public boolean triggerSpotlight(ServerPlayer sp, BaseCoreBlockEntity core, BlockPos targetPos) {
        if (spotlightCooldown > 0) {
            sp.displayClientMessage(Component.translatable("message.basenexus.overwatch.cooldown", (spotlightCooldown + 19) / 20), true);
            return false;
        }
        if (!sp.isCreative() && core.getEnergyStored() < 250) {
            sp.displayClientMessage(Component.translatable("message.basenexus.overwatch.no_fe", 250), true);
            return false;
        }
        if (!sp.isCreative()) core.drawEnergy(250);
        this.spotlightCooldown = 60;
        this.spotlightTicks = 100;
        this.spotlightTarget = targetPos.immutable();
        setBeam(this.spotlightTarget, 0xFFF280);
        if (level() instanceof ServerLevel sl) {
            applySpotlightEffect(sl, this.spotlightTarget);
            sl.playSound(null, blockPosition(), SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 0.7F, 1.5F);
        }
        return true;
    }

    private void tickSpotlight(ServerLevel sl) {
        if (spotlightTicks <= 0) return;
        spotlightTicks--;
        if (spotlightTicks % 10 == 0 && spotlightTarget != BlockPos.ZERO) {
            applySpotlightEffect(sl, spotlightTarget);
        }
        if (spotlightTicks == 0) {
            setBeam(BlockPos.ZERO, 0x00E5FF);
        }
    }

    private void applySpotlightEffect(ServerLevel sl, BlockPos target) {
        double tx = target.getX() + 0.5D;
        double ty = target.getY() + 0.5D;
        double tz = target.getZ() + 0.5D;
        sl.sendParticles(ParticleTypes.END_ROD, tx, ty + 1.0D, tz, 12, 2.5D, 1.5D, 2.5D, 0.02D);
        AABB box = new AABB(target).inflate(10.0D, 6.0D, 10.0D);
        for (LivingEntity e : sl.getEntitiesOfClass(LivingEntity.class, box, ModIntegrations::isHostileThreat)) {
            e.addEffect(new MobEffectInstance(MobEffects.GLOWING, 120, 0, false, true));
        }
    }

    public boolean triggerSupplyDrop(ServerPlayer sp, BaseCoreBlockEntity core, BlockPos targetPos) {
        if (!(level() instanceof ServerLevel sl)) return false;
        if (dropCooldown > 0) {
            sp.displayClientMessage(Component.translatable("message.basenexus.overwatch.cooldown", (dropCooldown + 19) / 20), true);
            return false;
        }
        if (!sp.isCreative() && core.getEnergyStored() < 500) {
            sp.displayClientMessage(Component.translatable("message.basenexus.overwatch.no_fe", 500), true);
            return false;
        }

        ItemStack dropStack = pullOneSupplyItem(sl, sp, core);
        if (dropStack.isEmpty()) {
            sp.displayClientMessage(Component.translatable("message.basenexus.overwatch.no_supply"), true);
            return false;
        }

        if (!sp.isCreative()) core.drawEnergy(500);
        this.dropCooldown = 200;

        double spawnX = targetPos.getX() + 0.5D;
        double spawnY = Math.max(targetPos.getY() + 14.0D, getY() - 0.4D);
        double spawnZ = targetPos.getZ() + 0.5D;

        ItemEntity crate = new ItemEntity(sl, spawnX, spawnY, spawnZ, dropStack);
        crate.setDeltaMovement(0.0D, -0.08D, 0.0D);
        crate.setPickUpDelay(30);
        crate.setGlowingTag(true);
        sl.addFreshEntity(crate);
        activeParachuteDrops.add(crate.getUUID());

        sl.playSound(null, blockPosition(), SoundEvents.PISTON_EXTEND, SoundSource.PLAYERS, 0.8F, 1.3F);
        sp.displayClientMessage(Component.translatable("message.basenexus.overwatch.drop_sent", dropStack.getHoverName()), true);
        return true;
    }

    private ItemStack pullOneSupplyItem(ServerLevel sl, ServerPlayer sp, BaseCoreBlockEntity core) {
        // 1. Try SupplyDepots near Core
        double scanR = Math.max(32.0D, core.getShieldRadius() + 24.0D);
        for (IItemHandler handler : SupplyDepotBlockEntity.collectAllHandlersNear(sl, core.getBlockPos(), scanR)) {
            for (int i = 0; i < handler.getSlots(); i++) {
                ItemStack inSlot = handler.getStackInSlot(i);
                if (!inSlot.isEmpty()) {
                    ItemStack extracted = handler.extractItem(i, 1, false);
                    if (!extracted.isEmpty()) return extracted;
                }
            }
        }
        // 2. Fallback: operator offhand or inventory
        ItemStack offhand = sp.getOffhandItem();
        if (!offhand.isEmpty()) {
            return sp.isCreative() ? offhand.copyWithCount(1) : offhand.split(1);
        }
        for (int i = 9; i < sp.getInventory().items.size(); i++) {
            ItemStack invStack = sp.getInventory().items.get(i);
            if (!invStack.isEmpty()) {
                return sp.isCreative() ? invStack.copyWithCount(1) : invStack.split(1);
            }
        }
        return ItemStack.EMPTY;
    }

    private void tickParachuteDrops(ServerLevel sl) {
        if (activeParachuteDrops.isEmpty()) return;
        Iterator<UUID> it = activeParachuteDrops.iterator();
        while (it.hasNext()) {
            UUID id = it.next();
            Entity ent = sl.getEntity(id);
            if (!(ent instanceof ItemEntity item) || !item.isAlive()) {
                it.remove();
                continue;
            }
            if (item.onGround()) {
                sl.sendParticles(ParticleTypes.HAPPY_VILLAGER, item.getX(), item.getY() + 0.3D, item.getZ(), 10, 0.3, 0.2, 0.3, 0.05);
                sl.playSound(null, item.blockPosition(), SoundEvents.WOOD_PLACE, SoundSource.BLOCKS, 0.9F, 1.1F);
                it.remove();
            } else {
                Vec3 v = item.getDeltaMovement();
                if (v.y < -0.10D) {
                    item.setDeltaMovement(v.x * 0.9, -0.10D, v.z * 0.9);
                }
                if (tickCount % 2 == 0) {
                    sl.sendParticles(ParticleTypes.CLOUD, item.getX(), item.getY() + 0.75D, item.getZ(), 2, 0.18, 0.08, 0.18, 0.01);
                    sl.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, item.getX(), item.getY() + 0.95D, item.getZ(), 1, 0.08, 0.05, 0.08, 0.005);
                }
            }
        }
    }

    public boolean triggerUltrasonicPulse(ServerPlayer sp, BaseCoreBlockEntity core) {
        if (!(level() instanceof ServerLevel sl)) return false;
        if (pulseCooldown > 0) {
            sp.displayClientMessage(Component.translatable("message.basenexus.overwatch.cooldown", (pulseCooldown + 19) / 20), true);
            return false;
        }
        if (!sp.isCreative() && core.getEnergyStored() < 800) {
            sp.displayClientMessage(Component.translatable("message.basenexus.overwatch.no_fe", 800), true);
            return false;
        }
        if (!sp.isCreative()) core.drawEnergy(800);
        this.pulseCooldown = 160;

        AABB box = getBoundingBox().inflate(14.0D);
        int affected = 0;
        for (LivingEntity e : sl.getEntitiesOfClass(LivingEntity.class, box, ModIntegrations::isHostileThreat)) {
            e.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 120, 2, false, true));
            e.addEffect(new MobEffectInstance(MobEffects.CONFUSION, 120, 1, false, true));
            e.addEffect(new MobEffectInstance(MobEffects.WEAKNESS, 100, 1, false, true));
            if (e instanceof Mob mob) {
                mob.setTarget(null);
            }
            Vec3 push = e.position().subtract(position()).normalize().scale(0.65D);
            e.push(push.x, 0.25D, push.z);
            affected++;
        }

        sl.sendParticles(ParticleTypes.SONIC_BOOM, getX(), getY(), getZ(), 2, 0.3, 0.3, 0.3, 0.0);
        sl.sendParticles(ParticleTypes.CLOUD, getX(), getY(), getZ(), 28, 3.5, 1.0, 3.5, 0.08);
        sl.playSound(null, blockPosition(), SoundEvents.WARDEN_SONIC_BOOM, SoundSource.PLAYERS, 0.85F, 1.45F);
        sp.displayClientMessage(Component.translatable("message.basenexus.overwatch.pulse_hit", affected), true);
        return true;
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "drone_controller", 2, state -> {
            if (isWorking()) return state.setAndContinue(WORK_ANIM);
            if (getDeltaMovement().horizontalDistanceSqr() > 0.002D) return state.setAndContinue(FLY_ANIM);
            return state.setAndContinue(IDLE_ANIM);
        }));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }
}
