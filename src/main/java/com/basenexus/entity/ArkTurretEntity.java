package com.basenexus.entity;

import com.basenexus.compat.ModIntegrations;
import com.basenexus.compat.TaczTurretsCompat;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import org.joml.Vector3f;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * Native BaseNexus LZ defense sentry deployed by the Ark Evacuation Beacon.
 * Fires high-velocity plasma/energy bolts at nearby hostiles (vanilla, Spore, Hordes).
 */
public class ArkTurretEntity extends Mob {
    private static final EntityDataAccessor<Integer> DATA_MUZZLE_FLASH =
            SynchedEntityData.defineId(ArkTurretEntity.class, EntityDataSerializers.INT);

    private static final double RANGE = 20.0D;
    private static final float BOLT_DAMAGE = 6.5F;
    private static final int FIRE_INTERVAL = 14;

    @Nullable
    private UUID ownerUuid;
    private BlockPos beaconPos = BlockPos.ZERO;
    private int lifeTicks = 2400; // 120 seconds default LZ defense
    private int maxLifeTicks = 2400;
    private int fireCooldown = 10;
    private int lastDisplayedPct = -1;

    public ArkTurretEntity(EntityType<? extends Mob> type, Level level) {
        super(type, level);
        this.setPersistenceRequired();
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_MUZZLE_FLASH, 0);
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Mob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 40.0D)
                .add(Attributes.ARMOR, 8.0D)
                .add(Attributes.KNOCKBACK_RESISTANCE, 1.0D)
                .add(Attributes.MOVEMENT_SPEED, 0.0D)
                .add(Attributes.FOLLOW_RANGE, RANGE);
    }

    public void configure(@Nullable UUID ownerUuid, BlockPos beaconPos, int durationTicks) {
        this.ownerUuid = ownerUuid;
        this.beaconPos = beaconPos != null ? beaconPos.immutable() : BlockPos.ZERO;
        this.maxLifeTicks = Math.max(200, durationTicks);
        this.lifeTicks = this.maxLifeTicks;
        this.lastDisplayedPct = -1;
    }

    @Nullable
    public UUID getOwnerUuid() {
        return ownerUuid;
    }

    public BlockPos getBeaconPos() {
        return beaconPos;
    }

    public int getMuzzleFlashTicks() {
        return this.entityData.get(DATA_MUZZLE_FLASH);
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    protected void doPush(Entity entity) {
        // Stationary tripod sentry
    }

    @Override
    public boolean isInvulnerableTo(DamageSource source) {
        if (source.is(DamageTypes.IN_WALL) || source.is(DamageTypes.CRAMMING) || source.is(DamageTypes.FALL)) {
            return true;
        }
        if (source.getEntity() instanceof Player p && ownerUuid != null && ownerUuid.equals(p.getUUID())
                && !p.isShiftKeyDown() && p.getMainHandItem().isEmpty()) {
            return true;
        }
        return super.isInvulnerableTo(source);
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        if (!level().isClientSide && level() instanceof ServerLevel sl
                && source.getEntity() instanceof Player p
                && (ownerUuid == null || ownerUuid.equals(p.getUUID()) || p.isCreative())
                && p.isShiftKeyDown()) {
            sl.playSound(null, blockPosition(), SoundEvents.IRON_GOLEM_HURT, SoundSource.NEUTRAL, 0.8F, 1.2F);
            sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, getX(), getY() + 0.5D, getZ(), 12, 0.25, 0.25, 0.25, 0.04);
            discard();
            return true;
        }
        return super.hurt(source, amount);
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide || !(level() instanceof ServerLevel sl)) {
            return;
        }

        // Keep stationary horizontally
        Vec3 vel = getDeltaMovement();
        setDeltaMovement(0.0D, Math.min(0.0D, vel.y), 0.0D);

        int flash = getMuzzleFlashTicks();
        if (flash > 0) {
            this.entityData.set(DATA_MUZZLE_FLASH, flash - 1);
        }

        lifeTicks--;
        if (lifeTicks <= 0) {
            sl.sendParticles(ParticleTypes.SMOKE, getX(), getY() + 0.6D, getZ(), 10, 0.25, 0.25, 0.25, 0.02);
            discard();
            return;
        }

        int pct = Mth.clamp(Math.round((lifeTicks * 100.0F) / Math.max(1, maxLifeTicks)), 0, 100);
        if (pct != lastDisplayedPct) {
            lastDisplayedPct = pct;
            setCustomName(Component.translatable("entity.basenexus.ark_turret.hp", pct));
            setCustomNameVisible(false);
        }

        if (fireCooldown > 0) {
            fireCooldown--;
        }

        double boostedRange = RANGE * 1.25D;
        double baseRangeSq = RANGE * RANGE;
        double boostedRangeSq = boostedRange * boostedRange;
        AABB scan = getBoundingBox().inflate(boostedRange);
        List<Mob> hostiles = sl.getEntitiesOfClass(Mob.class, scan, m -> {
            if (!m.isAlive() || m == this || !ModIntegrations.isHostileThreat(m) || !this.hasLineOfSight(m)) {
                return false;
            }
            boolean aaOrDesignated = TaczTurretsCompat.isLaserDesignated(m) || TaczTurretsCompat.isAerialThreat(m);
            return this.distanceToSqr(m) <= (aaOrDesignated ? boostedRangeSq : baseRangeSq);
        });
        if (hostiles.isEmpty()) {
            return;
        }

        Mob target = TaczTurretsCompat.selectPriorityThreat(hostiles, blockPosition());
        if (target == null) {
            return;
        }

        double dx = target.getX() - getX();
        double dy = (target.getY() + target.getBbHeight() * 0.5D) - (getY() + 0.85D);
        double dz = target.getZ() - getZ();
        double horiz = Math.sqrt(dx * dx + dz * dz);
        float targetYaw = (float) (Mth.atan2(dz, dx) * (180.0D / Math.PI)) - 90.0F;
        float targetPitch = (float) -(Mth.atan2(dy, horiz) * (180.0D / Math.PI));

        float newYaw = Mth.rotLerp(0.4F, getYHeadRot(), targetYaw);
        setYRot(newYaw);
        setYBodyRot(newYaw);
        setYHeadRot(newYaw);
        setXRot(Mth.clamp(targetPitch, -60.0F, 60.0F));

        if (fireCooldown <= 0) {
            fireEnergyBolt(sl, target);
            fireCooldown = FIRE_INTERVAL;
        }
    }

    private static final DustParticleOptions PLASMA_CYAN = new DustParticleOptions(new Vector3f(0.10F, 0.92F, 1.0F), 1.15F);
    private static final DustParticleOptions PLASMA_CORE = new DustParticleOptions(new Vector3f(0.65F, 1.0F, 1.0F), 1.4F);

    private void fireEnergyBolt(ServerLevel sl, Mob target) {
        this.entityData.set(DATA_MUZZLE_FLASH, 5);
        float yawRad = (getYHeadRot() + 90.0F) * Mth.DEG_TO_RAD;
        float pitchRad = -getXRot() * Mth.DEG_TO_RAD;
        double cosP = Math.cos(pitchRad);
        double fx = Math.cos(yawRad) * cosP;
        double fy = Math.sin(pitchRad);
        double fz = Math.sin(yawRad) * cosP;

        double sx = getX() + fx * 0.58D;
        double sy = getY() + 0.74D + fy * 0.58D;
        double sz = getZ() + fz * 0.58D;
        double tx = target.getX();
        double ty = target.getY() + target.getBbHeight() * 0.5D;
        double tz = target.getZ();

        // Muzzle flash
        sl.sendParticles(PLASMA_CORE, sx, sy, sz, 4, 0.06, 0.06, 0.06, 0.02);
        sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, sx, sy, sz, 5, 0.08, 0.08, 0.08, 0.03);

        // Glowing colored plasma tracer
        double dist = Math.sqrt((tx - sx) * (tx - sx) + (ty - sy) * (ty - sy) + (tz - sz) * (tz - sz));
        int steps = Math.max(12, Math.min(36, (int) (dist * 2.5D)));
        for (int i = 1; i <= steps; i++) {
            double f = i / (double) steps;
            double px = Mth.lerp(f, sx, tx);
            double py = Mth.lerp(f, sy, ty);
            double pz = Mth.lerp(f, sz, tz);
            sl.sendParticles(PLASMA_CYAN, px, py, pz, 1, 0.01, 0.01, 0.01, 0.0);
            if (i % 3 == 0) {
                sl.sendParticles(ParticleTypes.END_ROD, px, py, pz, 1, 0.0, 0.0, 0.0, 0.0);
            }
        }

        // Impact sparks
        sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, tx, ty, tz, 12, 0.22, 0.22, 0.22, 0.06);
        sl.sendParticles(PLASMA_CORE, tx, ty, tz, 6, 0.18, 0.18, 0.18, 0.03);
        sl.sendParticles(ParticleTypes.CRIT, tx, ty, tz, 4, 0.15, 0.15, 0.15, 0.05);
        sl.playSound(null, blockPosition(), SoundEvents.BLAZE_SHOOT, SoundSource.NEUTRAL, 0.65F, 1.85F);

        boolean aaOrDesignated = TaczTurretsCompat.isLaserDesignated(target) || TaczTurretsCompat.isAerialThreat(target);
        float dmg = aaOrDesignated ? BOLT_DAMAGE * 1.25F : BOLT_DAMAGE;
        target.hurt(sl.damageSources().mobAttack(this), dmg);
    }

    @Override
    public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (ownerUuid != null) {
            tag.putUUID("OwnerUuid", ownerUuid);
        }
        tag.putLong("BeaconPos", beaconPos.asLong());
        tag.putInt("LifeTicks", lifeTicks);
        tag.putInt("MaxLifeTicks", maxLifeTicks);
        tag.putInt("FireCooldown", fireCooldown);
    }

    @Override
    public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        ownerUuid = tag.hasUUID("OwnerUuid") ? tag.getUUID("OwnerUuid") : null;
        beaconPos = tag.contains("BeaconPos") ? BlockPos.of(tag.getLong("BeaconPos")) : BlockPos.ZERO;
        lifeTicks = tag.contains("LifeTicks") ? tag.getInt("LifeTicks") : 2400;
        maxLifeTicks = tag.contains("MaxLifeTicks") ? Math.max(200, tag.getInt("MaxLifeTicks")) : Math.max(2400, lifeTicks);
        fireCooldown = tag.getInt("FireCooldown");
        lastDisplayedPct = -1;
    }
}
