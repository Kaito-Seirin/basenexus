package com.basenexus.event;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.InfectedCoreBlockEntity;
import com.basenexus.block.InfectedCoreRegistry;
import com.basenexus.compat.ModIntegrations;
import com.basenexus.config.BaseNexusConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityTeleportEvent;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

import javax.annotation.Nullable;
import java.util.List;
import java.util.function.BiConsumer;

/**
 * Enforces the Proto-Hivemind Infected Core's crimson organic shield on BOTH client and server:
 * - Solid full-sphere barrier (cannot pearl, fall from above, lag, dash, or ride mounts inside).
 * - Blocks vanilla & modded projectiles (TaCZ, CBC, CreateDefensive, RitchiesProjectileLib).
 * - Blocks non-Spore mobs/entities and protects blocks inside the unbreached dome.
 * - Optional Creative testing toggle via BaseNexusConfig.INFECTED_SHIELD_BLOCKS_CREATIVE.
 */
@EventBusSubscriber(modid = BaseNexusMod.MOD_ID, bus = EventBusSubscriber.Bus.GAME)
public final class InfectedCoreEvents {
    private static BiConsumer<BlockPos, Vec3> clientRippleHook = null;

    private InfectedCoreEvents() {}

    public static void setClientRippleHook(@Nullable BiConsumer<BlockPos, Vec3> hook) {
        clientRippleHook = hook;
    }

    private static void emitClientRipple(BlockPos corePos, Vec3 hitWorldPos) {
        BiConsumer<BlockPos, Vec3> hook = clientRippleHook;
        if (hook != null) {
            hook.accept(corePos, hitWorldPos);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onEntityTickPre(EntityTickEvent.Pre event) {
        Entity entity = event.getEntity();
        if (entity.isRemoved()) return;
        Level level = entity.level();
        List<InfectedCoreBlockEntity> cores = InfectedCoreRegistry.getInfectedCores(level);
        if (cores.isEmpty()) return;

        if (entity instanceof Projectile || BaseProtectionEvents.isModdedProjectile(entity)) {
            handleProjectileTick(entity, cores);
            return;
        }
        enforceSphereBarrier(entity, cores, true);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onEntityTickPost(EntityTickEvent.Post event) {
        Entity entity = event.getEntity();
        if (entity.isRemoved()) return;
        if (entity instanceof Projectile || BaseProtectionEvents.isModdedProjectile(entity)) return;
        List<InfectedCoreBlockEntity> cores = InfectedCoreRegistry.getInfectedCores(entity.level());
        if (cores.isEmpty()) return;
        enforceSphereBarrier(entity, cores, false);
    }

    private static void handleProjectileTick(Entity proj, List<InfectedCoreBlockEntity> cores) {
        Entity owner = BaseProtectionEvents.resolveOwner(proj);
        if (owner != null && ModIntegrations.isSporeEntity(owner)) return;

        Vec3 prev = new Vec3(proj.xo, proj.yo, proj.zo);
        Vec3 curr = proj.position();
        Vec3 lookAhead = curr.add(proj.getDeltaMovement().scale(1.5D));

        for (InfectedCoreBlockEntity core : cores) {
            if (!core.isShieldActive()) continue;
            Vec3 cPos = core.getBlockPos().getCenter();
            double r = core.getShieldRadius();
            boolean insideNow = curr.distanceTo(cPos) <= r + 0.35D;
            boolean crossed = BaseProtectionEvents.segmentIntersectsSphere(prev, lookAhead, cPos, r);
            if ((insideNow || crossed) && !core.isInsideBreachSector(curr) && !core.isInsideBreachSector(prev)) {
                if (proj.level() instanceof ServerLevel sl) {
                    sl.sendParticles(ParticleTypes.CRIMSON_SPORE, curr.x, curr.y, curr.z, 8, 0.2D, 0.2D, 0.2D, 0.04D);
                    sl.playSound(null, proj.blockPosition(), SoundEvents.SHIELD_BLOCK, SoundSource.HOSTILE, 0.55F, 0.72F);
                } else {
                    emitClientRipple(core.getBlockPos(), curr);
                }
                proj.discard();
                return;
            }
        }
    }

    private static void enforceSphereBarrier(Entity entity, List<InfectedCoreBlockEntity> cores, boolean allowEffects) {
        if (entity instanceof ItemEntity || entity instanceof ExperienceOrb) return;
        if (ModIntegrations.isSporeEntity(entity)) return;
        if (entity instanceof Player p && p.isSpectator()) return;

        Entity controller = entity.getControllingPassenger();
        boolean isCreativeBypass = false;
        if (entity instanceof Player p && p.isCreative()) {
            isCreativeBypass = !BaseNexusConfig.INFECTED_SHIELD_BLOCKS_CREATIVE.get();
        } else if (controller instanceof Player cp && cp.isCreative()) {
            isCreativeBypass = !BaseNexusConfig.INFECTED_SHIELD_BLOCKS_CREATIVE.get();
        }

        double halfW = Math.max(0.32D, entity.getBbWidth() * 0.5D);
        double halfH = Math.max(0.45D, entity.getBbHeight() * 0.5D);
        Vec3 currFeet = entity.position();
        Vec3 currCenter = currFeet.add(0.0D, halfH, 0.0D);
        Vec3 prevFeet = new Vec3(entity.xo, entity.yo, entity.zo);

        for (InfectedCoreBlockEntity core : cores) {
            if (!core.isShieldActive()) continue;
            Vec3 cPos = core.getBlockPos().getCenter();
            double r = core.getShieldRadius();
            double dist = currCenter.distanceTo(cPos);
            if (dist >= r + halfW) continue;

            // Allow passage strictly through an active breach sector
            if (core.isInsideBreachSector(currFeet) || core.isInsideBreachSector(currCenter) || core.isInsideBreachSector(prevFeet)) {
                continue;
            }

            if (isCreativeBypass) {
                if (allowEffects && entity instanceof ServerPlayer sp && sp.tickCount % 100 == 0) {
                    sp.displayClientMessage(Component.translatable("message.basenexus.infected_shield.creative_bypass"), true);
                }
                continue;
            }

            // True 3D spherical normal pushback (works from sides AND directly above the dome)
            Vec3 delta = currCenter.subtract(cPos);
            double len = delta.length();
            Vec3 normal = len > 0.001D ? delta.scale(1.0D / len) : new Vec3(0.0D, 1.0D, 0.0D);

            double targetDist = r + halfW + 0.16D;
            Vec3 outCenter = cPos.add(normal.scale(targetDist));
            Vec3 outFeet = outCenter.subtract(0.0D, halfH, 0.0D);
            entity.setPos(outFeet.x, outFeet.y, outFeet.z);

            Vec3 vel = entity.getDeltaMovement();
            double inward = vel.dot(normal);
            if (inward < 0.0D) {
                vel = vel.subtract(normal.scale(inward));
            }
            if (allowEffects) {
                double pushStrength = normal.y > 0.65D ? 0.36D : 0.48D;
                entity.setDeltaMovement(
                        vel.x * 0.4D + normal.x * pushStrength,
                        Math.max(vel.y, normal.y * pushStrength * 0.85D + 0.08D),
                        vel.z * 0.4D + normal.z * pushStrength
                );
            } else {
                entity.setDeltaMovement(vel);
            }
            entity.hurtMarked = true;

            if (entity.level().isClientSide) {
                emitClientRipple(core.getBlockPos(), cPos.add(normal.scale(r)));
            } else if (entity.level() instanceof ServerLevel sl) {
                if (entity instanceof ServerPlayer sp && currFeet.distanceToSqr(outFeet) > 0.0025D) {
                    sp.connection.teleport(outFeet.x, outFeet.y, outFeet.z, sp.getYRot(), sp.getXRot());
                }
                if (allowEffects && entity.tickCount % 20 == 0) {
                    sl.sendParticles(ParticleTypes.CRIMSON_SPORE, outFeet.x, outFeet.y + 1.0D, outFeet.z, 14, 0.4D, 0.5D, 0.4D, 0.05D);
                    sl.playSound(null, entity.blockPosition(), SoundEvents.BEACON_DEACTIVATE, SoundSource.HOSTILE, 0.85F, 0.62F);
                    if (entity instanceof ServerPlayer sp) {
                        float dmg = BaseNexusConfig.INFECTED_SHIELD_DAMAGE_ON_BOUNCE.get().floatValue();
                        if (dmg > 0.0F) {
                            sp.hurt(sl.damageSources().magic(), dmg);
                            sp.addEffect(new MobEffectInstance(MobEffects.POISON, 60, 0));
                        }
                        sp.displayClientMessage(Component.translatable("message.basenexus.infected_shield.blocked"), true);
                    }
                }
            }
            return;
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onProjectileImpact(ProjectileImpactEvent event) {
        Projectile proj = event.getProjectile();
        if (!(proj.level() instanceof ServerLevel sl)) return;
        Entity owner = proj.getOwner();
        if (owner != null && ModIntegrations.isSporeEntity(owner)) return;
        Vec3 hitPos = event.getRayTraceResult().getLocation();
        for (InfectedCoreBlockEntity core : InfectedCoreRegistry.getInfectedCores(sl)) {
            if (!core.isShieldActive()) continue;
            double r = core.getShieldRadius();
            double dist = hitPos.distanceTo(core.getBlockPos().getCenter());
            if (dist <= r + 0.75D && !core.isInsideBreachSector(hitPos)) {
                sl.sendParticles(ParticleTypes.CRIMSON_SPORE, hitPos.x, hitPos.y, hitPos.z, 8, 0.18D, 0.18D, 0.18D, 0.04D);
                sl.playSound(null, BlockPos.containing(hitPos), SoundEvents.SHIELD_BLOCK, SoundSource.HOSTILE, 0.6F, 0.7F);
                event.setCanceled(true);
                proj.discard();
                return;
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onEnderPearlTeleport(EntityTeleportEvent.EnderPearl event) {
        if (!(event.getEntity().level() instanceof ServerLevel sl)) return;
        Vec3 target = new Vec3(event.getTargetX(), event.getTargetY(), event.getTargetZ());
        if (isBlockedTeleport(sl, event.getPlayer(), target)) {
            event.setCanceled(true);
            event.getPlayer().displayClientMessage(Component.translatable("message.basenexus.infected_shield.teleport_blocked"), true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onChorusFruitTeleport(EntityTeleportEvent.ChorusFruit event) {
        if (!(event.getEntity().level() instanceof ServerLevel sl)) return;
        Vec3 target = new Vec3(event.getTargetX(), event.getTargetY(), event.getTargetZ());
        if (isBlockedTeleport(sl, event.getEntityLiving(), target)) {
            event.setCanceled(true);
        }
    }

    private static boolean isBlockedTeleport(ServerLevel sl, Entity entity, Vec3 target) {
        if (ModIntegrations.isSporeEntity(entity)) return false;
        if (entity instanceof Player p && (p.isSpectator() || (p.isCreative() && !BaseNexusConfig.INFECTED_SHIELD_BLOCKS_CREATIVE.get()))) {
            return false;
        }
        for (InfectedCoreBlockEntity core : InfectedCoreRegistry.getInfectedCores(sl)) {
            if (!core.isShieldActive()) continue;
            if (target.distanceTo(core.getBlockPos().getCenter()) <= core.getShieldRadius() + 0.5D
                    && !core.isInsideBreachSector(target)) {
                sl.sendParticles(ParticleTypes.CRIMSON_SPORE, target.x, target.y + 0.5D, target.z, 12, 0.3D, 0.4D, 0.3D, 0.04D);
                sl.playSound(null, BlockPos.containing(target), SoundEvents.BEACON_DEACTIVATE, SoundSource.HOSTILE, 0.8F, 0.6F);
                return true;
            }
        }
        return false;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLivingIncomingDamage(LivingIncomingDamageEvent event) {
        LivingEntity target = event.getEntity();
        if (!(target.level() instanceof ServerLevel sl)) return;
        boolean ranged = event.getSource().is(DamageTypeTags.IS_PROJECTILE)
                || event.getSource().is(DamageTypeTags.IS_EXPLOSION)
                || event.getSource().getMsgId().toLowerCase().contains("bullet")
                || event.getSource().getMsgId().toLowerCase().contains("tacz");
        if (!ranged) return;
        Entity attacker = event.getSource().getEntity();
        if (shouldBlockGunDamage(sl, target.position(), attacker)) {
            event.setCanceled(true);
        }
    }

    public static boolean shouldBlockGunDamage(ServerLevel sl, Vec3 targetPos, @Nullable Entity attacker) {
        if (attacker != null && ModIntegrations.isSporeEntity(attacker)) return false;
        for (InfectedCoreBlockEntity core : InfectedCoreRegistry.getInfectedCores(sl)) {
            if (!core.isShieldActive()) continue;
            Vec3 cPos = core.getBlockPos().getCenter();
            double r = core.getShieldRadius();
            if (targetPos.distanceTo(cPos) <= r) {
                boolean attackerInside = attacker != null && attacker.position().distanceTo(cPos) <= r - 0.3D;
                if (!attackerInside && !core.isInsideBreachSector(targetPos)) {
                    sl.sendParticles(ParticleTypes.CRIMSON_SPORE, targetPos.x, targetPos.y + 1.0D, targetPos.z, 8, 0.2D, 0.2D, 0.2D, 0.04D);
                    return true;
                }
            }
        }
        return false;
    }

    public static boolean shouldBlockAmmoHit(ServerLevel sl, BlockPos hitBlock, Vec3 hitPos, @Nullable Entity owner) {
        if (owner != null && ModIntegrations.isSporeEntity(owner)) return false;
        for (InfectedCoreBlockEntity core : InfectedCoreRegistry.getInfectedCores(sl)) {
            if (!core.isShieldActive()) continue;
            Vec3 cPos = core.getBlockPos().getCenter();
            double r = core.getShieldRadius();
            if (hitBlock.equals(core.getBlockPos()) || (hitPos.distanceTo(cPos) <= r + 0.5D && !core.isInsideBreachSector(hitPos))) {
                sl.sendParticles(ParticleTypes.CRIMSON_SPORE, hitPos.x, hitPos.y, hitPos.z, 8, 0.2D, 0.2D, 0.2D, 0.04D);
                return true;
            }
        }
        return false;
    }

    @SubscribeEvent
    public static void onLivingChangeTarget(LivingChangeTargetEvent event) {
        if (!(event.getEntity() instanceof Mob mob) || mob.level().isClientSide) return;
        if (!ModIntegrations.isSporeEntity(mob)) return;
        LivingEntity next = event.getNewAboutToBeSetTarget();
        if (next != null && ModIntegrations.isSporeEntity(next)) {
            InfectedCoreBlockEntity nearest = InfectedCoreRegistry.findNearestInfectedCore(mob.level(), mob.blockPosition(), 64.0D);
            if (nearest != null) {
                event.setCanceled(true);
            }
        }
    }

    @SubscribeEvent
    public static void onExplosionDetonate(ExplosionEvent.Detonate event) {
        if (!(event.getLevel() instanceof ServerLevel sl)) return;
        List<InfectedCoreBlockEntity> cores = InfectedCoreRegistry.getInfectedCores(sl);
        if (cores.isEmpty()) return;

        Vec3 expPos = event.getExplosion().center();
        for (InfectedCoreBlockEntity core : cores) {
            if (!core.isShieldActive()) continue;
            double r = core.getShieldRadius();
            Vec3 cPos = core.getBlockPos().getCenter();
            double dist = expPos.distanceTo(cPos);
            if (dist > r - 1.5D && !core.isInsideBreachSector(expPos)) {
                event.getAffectedBlocks().removeIf(bp -> bp.distToCenterSqr(cPos) <= (r + 0.5D) * (r + 0.5D));
                event.getAffectedEntities().removeIf(e -> e.position().distanceTo(cPos) <= r);
            } else {
                event.getAffectedBlocks().remove(core.getBlockPos());
            }
        }
    }

    @SubscribeEvent
    public static void onBlockBreak(BlockEvent.BreakEvent event) {
        if (!(event.getLevel() instanceof ServerLevel sl)) return;
        Player player = event.getPlayer();
        if (event.getState().is(BaseNexusMod.INFECTED_CORE_BLOCK.get())) {
            if (!player.isCreative()) {
                event.setCanceled(true);
                player.displayClientMessage(Component.translatable("message.basenexus.infected_core.unbreakable"), true);
            }
            return;
        }
        if (player.isCreative() && !BaseNexusConfig.INFECTED_SHIELD_BLOCKS_CREATIVE.get()) return;
        Vec3 bp = Vec3.atCenterOf(event.getPos());
        for (InfectedCoreBlockEntity core : InfectedCoreRegistry.getInfectedCores(sl)) {
            if (!core.isShieldActive()) continue;
            if (bp.distanceTo(core.getBlockPos().getCenter()) <= core.getShieldRadius() + 0.5D
                    && !core.isInsideBreachSector(bp)) {
                event.setCanceled(true);
                player.displayClientMessage(Component.translatable("message.basenexus.infected_shield.blocks_protected"), true);
                return;
            }
        }
    }

    @SubscribeEvent
    public static void onBlockPlace(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getLevel() instanceof ServerLevel sl)) return;
        Entity placer = event.getEntity();
        if (placer instanceof Player p && p.isCreative() && !BaseNexusConfig.INFECTED_SHIELD_BLOCKS_CREATIVE.get()) return;
        if (placer != null && ModIntegrations.isSporeEntity(placer)) return;
        Vec3 bp = Vec3.atCenterOf(event.getPos());
        for (InfectedCoreBlockEntity core : InfectedCoreRegistry.getInfectedCores(sl)) {
            if (!core.isShieldActive()) continue;
            if (bp.distanceTo(core.getBlockPos().getCenter()) <= core.getShieldRadius() + 0.5D
                    && !core.isInsideBreachSector(bp)) {
                event.setCanceled(true);
                if (placer instanceof ServerPlayer sp) {
                    sp.displayClientMessage(Component.translatable("message.basenexus.infected_shield.blocks_protected"), true);
                }
                return;
            }
        }
    }
}
