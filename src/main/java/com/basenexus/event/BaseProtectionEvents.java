package com.basenexus.event;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.BaseCoreBlockEntity;
import com.basenexus.block.BaseCoreRegistry;
import com.basenexus.block.NexusDummyBlockEntity;
import com.basenexus.block.ShieldGateBlockEntity;
import com.basenexus.block.ShieldShapeHelper;
import com.basenexus.compat.ColdSweatCompat;
import com.basenexus.compat.ModIntegrations;
import com.basenexus.entity.NexusDroneEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.TraceableEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.ICancellableEvent;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.EntityMobGriefingEvent;
import net.neoforged.neoforge.event.entity.EntityMountEvent;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.living.FinalizeSpawnEvent;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDestroyBlockEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.living.MobSpawnEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

import javax.annotation.Nullable;
import java.lang.reflect.Method;
import java.util.Iterator;
import java.util.List;
import java.util.function.Consumer;

public class BaseProtectionEvents {

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onEntityTickPre(EntityTickEvent.Pre event) {
        Entity entity = event.getEntity();
        if (entity.isRemoved()) return;

        List<BaseCoreBlockEntity> cores = BaseCoreRegistry.getCores(entity.level());
        if (cores.isEmpty()) return;

        // 1. One-way polarization for projectiles & modded ammo
        if (entity instanceof Projectile || isModdedProjectile(entity)) {
            Entity owner = resolveOwner(entity);
            Vec3 prev = new Vec3(entity.xo, entity.yo, entity.zo);
            Vec3 curr = entity.position();
            Vec3 vel = entity.getDeltaMovement();
            Vec3 lookAhead = curr.add(vel.scale(1.5D));

            for (BaseCoreBlockEntity core : cores) {
                if (!core.isShieldActive()) continue;

                boolean fromOutside = !ShieldShapeHelper.isInside(core, prev, -0.5D)
                        || !ShieldShapeHelper.isInside(core, curr, -0.5D);
                // #1 One-Way Polarized Dome: Allies, tacz_turrets, and Create Big Cannons / Create Defensive
                // launched from INSIDE the dome pass freely OUTWARD!
                boolean launchedInside = ShieldShapeHelper.isInside(core, prev, -0.25D);
                if (launchedInside && (owner == null || core.isEntityAlly(owner) || com.basenexus.compat.TaczTurretsCompat.isTurret(owner))) {
                    continue;
                }
                if (!fromOutside && owner != null && core.isEntityAlly(owner)) {
                    continue;
                }

                boolean crossed = (fromOutside && (ShieldShapeHelper.isInside(core, curr, 0.75D)
                        || ShieldShapeHelper.isInside(core, lookAhead, 0.75D)))
                        || ShieldShapeHelper.segmentIntersects(core, prev, lookAhead);
                if (crossed && fromOutside) {
                    if (entity.level() instanceof ServerLevel sl) {
                        float dmg = estimateEntityDamage(entity);
                        core.damageCoreOrShield(dmg, owner, false);
                        sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, curr.x, curr.y, curr.z, 10, 0.25, 0.25, 0.25, 0.05);
                    }
                    entity.discard();
                    return;
                }
            }
            return;
        }

        // 2. Hostile mob AI & navigation barrier
        if (!entity.level().isClientSide && entity instanceof Mob mob
                && (mob instanceof Enemy || ModIntegrations.isSporeEntity(mob) || ModIntegrations.isHordeEntity(mob))) {
            enforceMobNavigationBarrier(mob, cores);
        }

        // 3. Physical impassable barrier wall
        enforcePhysicalWall(entity, cores);
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onEntityTickPost(EntityTickEvent.Post event) {
        Entity entity = event.getEntity();
        if (entity.isRemoved()) return;
        if (entity instanceof Projectile || isModdedProjectile(entity)) return;
        List<BaseCoreBlockEntity> cores = BaseCoreRegistry.getCores(entity.level());
        if (!cores.isEmpty()) {
            enforcePhysicalWall(entity, cores);
            if (entity instanceof ServerPlayer sp && sp.tickCount % 5 == 0) {
                boolean insideDome = false;
                Vec3 pos = sp.position();
                for (BaseCoreBlockEntity core : cores) {
                    if (core.isShieldActive()
                            && core.isCircuitEnabled(com.basenexus.block.PowerCircuit.CLIMATE)
                            && ShieldShapeHelper.isInside(core, pos)) {
                        insideDome = true;
                        break;
                    }
                }
                ColdSweatCompat.trackDomeAirlock(sp, insideDome);
            }
        } else if (entity instanceof ServerPlayer sp && sp.tickCount % 5 == 0 && ColdSweatCompat.hasAirlockStates()) {
            ColdSweatCompat.trackDomeAirlock(sp, false);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onMobSpawnPositionCheck(MobSpawnEvent.PositionCheck event) {
        if (!(event.getEntity() instanceof Enemy)
                && !ModIntegrations.isSporeEntity(event.getEntity())
                && !ModIntegrations.isHordeEntity(event.getEntity())) return;
        ServerLevel sl = event.getLevel().getLevel();
        if (isInsideProtectedSpawnZone(sl, new Vec3(event.getX(), event.getY(), event.getZ()))) {
            event.setResult(MobSpawnEvent.PositionCheck.Result.FAIL);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onMobFinalizeSpawn(FinalizeSpawnEvent event) {
        if (!(event.getEntity() instanceof Enemy)
                && !ModIntegrations.isSporeEntity(event.getEntity())
                && !ModIntegrations.isHordeEntity(event.getEntity())) return;
        ServerLevel sl = event.getLevel().getLevel();
        if (isInsideProtectedSpawnZone(sl, new Vec3(event.getX(), event.getY(), event.getZ()))) {
            event.setSpawnCancelled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onLivingDestroyBlock(LivingDestroyBlockEvent event) {
        if (!(event.getEntity().level() instanceof ServerLevel sl)) return;
        Vec3 blockPos = Vec3.atCenterOf(event.getPos());
        for (BaseCoreBlockEntity core : BaseCoreRegistry.getCores(sl)) {
            if (!core.isShieldActive()) continue;
            if (ShieldShapeHelper.isInside(core, blockPos, 1.0D)) {
                core.damageCoreOrShield(4.0F, event.getEntity(), false);
                event.setCanceled(true);
                return;
            }
        }
        // RTS ConstructedStructure real HP & destructibility!
        if (com.basenexus.block.BaseStructureManager.get(sl).damageStructureAt(sl, event.getPos(), 18.0F)) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onMobGriefing(EntityMobGriefingEvent event) {
        Entity e = event.getEntity();
        if (e == null || !(e.level() instanceof ServerLevel sl)) return;
        Vec3 pos = e.position();
        for (BaseCoreBlockEntity core : BaseCoreRegistry.getCores(sl)) {
            if (!core.isShieldActive()) continue;
            if (ShieldShapeHelper.isInside(core, pos, 5.0D)) {
                event.setCanGrief(false);
                return;
            }
        }
    }

    @Nullable
    private static BaseCoreBlockEntity findProtectingCoreForPos(ServerLevel sl, Vec3 pos) {
        for (BaseCoreBlockEntity core : BaseCoreRegistry.getCores(sl)) {
            if (!core.isShieldActive()) continue;
            if (ShieldShapeHelper.isInside(core, pos, 1.0D)) {
                return core;
            }
        }
        return null;
    }

    private static boolean isInsideProtectedSpawnZone(ServerLevel sl, Vec3 spawnPos) {
        return findProtectingCoreForPos(sl, spawnPos) != null;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onLivingChangeTarget(LivingChangeTargetEvent event) {
        if (!(event.getEntity() instanceof Mob mob)
                || (!(mob instanceof Enemy) && !ModIntegrations.isSporeEntity(mob) && !ModIntegrations.isHordeEntity(mob))) return;
        LivingEntity newTarget = event.getNewAboutToBeSetTarget();
        if (newTarget == null || !(mob.level() instanceof ServerLevel sl)) return;

        Vec3 mobPos = mob.position();
        Vec3 targetPos = newTarget.position();
        for (BaseCoreBlockEntity core : BaseCoreRegistry.getCores(sl)) {
            if (!core.isShieldActive()) continue;

            if (!ShieldShapeHelper.isInside(core, mobPos, -0.5D) && ShieldShapeHelper.isInside(core, targetPos)) {
                if (core.isPrologueDomeBreachedAt(mobPos.x, mobPos.y, mobPos.z)) {
                    continue;
                }
                if (com.basenexus.config.BaseNexusConfig.ENABLE_STEALTH_SIGNATURE.get() && core.isStealthActive()) {
                    double maxDetect = core.getShieldRadius() + 8.0D;
                    if (mobPos.distanceToSqr(Vec3.atCenterOf(core.getBlockPos())) > maxDetect * maxDetect) {
                        event.setCanceled(true);
                        return;
                    }
                }
                if (BaseCoreRegistry.findOpenGateAt(sl, mobPos, core) == null) {
                    event.setCanceled(true);
                    return;
                }
            }
        }
    }

    private static void enforceMobNavigationBarrier(Mob mob, List<BaseCoreBlockEntity> cores) {
        Vec3 mobPos = mob.position();
        for (BaseCoreBlockEntity core : cores) {
            if (!core.isShieldActive()) continue;
            if (ShieldShapeHelper.isInside(core, mobPos, -0.5D)) continue;
            if (core.isPrologueDomeBreachedAt(mobPos.x, mobPos.y, mobPos.z)) continue;
            if (BaseCoreRegistry.findOpenGateAt(mob.level(), mobPos, core) != null) continue;

            LivingEntity target = mob.getTarget();
            if (target != null && ShieldShapeHelper.isInside(core, target.position())) {
                mob.setTarget(null);
            }

            Path path = mob.getNavigation().getPath();
            if (path != null && !path.isDone()) {
                boolean crossesBarrier = ShieldShapeHelper.isInside(core, Vec3.atCenterOf(path.getTarget()), 1.2D);
                if (!crossesBarrier) {
                    for (int i = Math.max(0, path.getNextNodeIndex()); i < path.getNodeCount(); i++) {
                        Node node = path.getNode(i);
                        if (ShieldShapeHelper.isInside(core, node.asVec3(), 1.1D)) {
                            crossesBarrier = true;
                            break;
                        }
                    }
                }
                if (crossesBarrier) {
                    mob.getNavigation().stop();
                }
            }
        }
    }

    private static void enforcePhysicalWall(Entity entity, List<BaseCoreBlockEntity> cores) {
        if (entity instanceof ItemEntity || entity instanceof ExperienceOrb) return;
        if (entity instanceof Player p && p.isSpectator()) return;
        if (entity instanceof NexusDroneEntity drone && drone.isArkEvacActive()) return;
        if (entity.getVehicle() instanceof NexusDroneEntity drone && drone.isArkEvacActive()) return;

        Entity controller = entity.getControllingPassenger();
        Vec3 curr = entity.position();
        Vec3 prev = new Vec3(entity.xo, entity.yo, entity.zo);
        boolean bioInfected = entity instanceof Player p && ShieldGateBlockEntity.hasBioInfection(p);

        for (BaseCoreBlockEntity core : cores) {
            if (!core.isShieldActive()) continue;
            double activeR = core.getShieldRadius();

            boolean isAlly = !bioInfected && (core.isEntityAlly(entity) || (controller != null && core.isEntityAlly(controller)));
            if (isAlly && !core.isStrictWall()) {
                continue;
            }
            if (!bioInfected && (BaseCoreRegistry.findOpenGateAt(entity.level(), curr, core) != null
                    || BaseCoreRegistry.findOpenGateAt(entity.level(), prev, core) != null
                    || core.isPointInSkyGateOpening(curr.x, curr.y, curr.z)
                    || core.isPointInSkyGateOpening(prev.x, prev.y, prev.z)
                    || core.isPrologueDomeBreachedAt(curr.x, curr.y, curr.z)
                    || core.isPrologueDomeBreachedAt(prev.x, prev.y, prev.z)
                    || (entity instanceof Player && (core.isPrologueEastExitAt(curr.x, curr.y, curr.z)
                        || core.isPrologueEastExitAt(prev.x, prev.y, prev.z))))) {
                continue;
            }

            double halfW = Math.max(0.30D, entity.getBbWidth() * 0.5D);
            boolean prevInside = ShieldShapeHelper.isInside(core, prev);
            boolean currInsideOuter = ShieldShapeHelper.isInside(core, curr, halfW + 0.08D);
            boolean currOutsideInner = !ShieldShapeHelper.isInside(core, curr, -(halfW + 0.08D));
            Vec3 dir = ShieldShapeHelper.boundaryNormal(core, curr);

            if (!prevInside && currInsideOuter) {
                Vec3 clamped = ShieldShapeHelper.clampOutside(core, curr, halfW);
                entity.setPos(clamped.x, clamped.y, clamped.z);

                Vec3 vel = entity.getDeltaMovement();
                double radial = vel.dot(dir);
                if (radial < 0.0D) {
                    entity.setDeltaMovement(vel.subtract(dir.scale(radial)));
                }
                if (entity instanceof ServerPlayer sp && curr.distanceToSqr(clamped) > 0.0009D) {
                    sp.connection.teleport(clamped.x, clamped.y, clamped.z, sp.getYRot(), sp.getXRot());
                }
                if (entity.level() instanceof ServerLevel sl && (entity.tickCount % 10 == 0)) {
                    sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, clamped.x, clamped.y + 0.8D, clamped.z, 4, 0.15, 0.25, 0.15, 0.02);
                    if (entity.tickCount % 30 == 0) {
                        sl.playSound(null, BlockPos.containing(clamped), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 0.22F, 1.8F);
                    }
                }
                return;
            }

            if (prevInside && currOutsideInner) {
                Vec3 clamped = ShieldShapeHelper.clampInside(core, curr, halfW);
                entity.setPos(clamped.x, clamped.y, clamped.z);

                Vec3 vel = entity.getDeltaMovement();
                double radial = vel.dot(dir);
                if (radial > 0.0D) {
                    entity.setDeltaMovement(vel.subtract(dir.scale(radial)));
                }
                if (entity instanceof ServerPlayer sp && curr.distanceToSqr(clamped) > 0.0009D) {
                    sp.connection.teleport(clamped.x, clamped.y, clamped.z, sp.getYRot(), sp.getXRot());
                }
                if (entity.level() instanceof ServerLevel sl && (entity.tickCount % 10 == 0)) {
                    sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, clamped.x, clamped.y + 0.8D, clamped.z, 4, 0.15, 0.25, 0.15, 0.02);
                    if (entity.tickCount % 30 == 0) {
                        sl.playSound(null, BlockPos.containing(clamped), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 0.22F, 1.8F);
                    }
                }
                return;
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onProjectileImpact(ProjectileImpactEvent event) {
        Projectile proj = event.getProjectile();
        if (!(proj.level() instanceof ServerLevel sl)) return;
        HitResult hit = event.getRayTraceResult();
        Vec3 impact = hit.getLocation();

        if (hit instanceof BlockHitResult bhr) {
            BaseCoreBlockEntity directCore = resolveCoreAt(sl, bhr.getBlockPos());
            if (directCore != null) {
                float dmg = estimateEntityDamage(proj);
                directCore.damageCoreOrShield(dmg, proj.getOwner(), false);
                event.setCanceled(true);
                proj.discard();
                return;
            }
        }

        Entity owner = proj.getOwner();
        for (BaseCoreBlockEntity core : BaseCoreRegistry.getCores(sl)) {
            if (!core.isShieldActive()) continue;

            boolean explosiveOrHeavy = isHeavyOrExplosiveProjectile(proj);
            boolean ownerInside = owner != null && core.isEntityAlly(owner) && ShieldShapeHelper.isInside(core, owner.position());

            // Friendly non-explosive shots pass out; explosive/rocket shots hitting inside dome protect blocks & hit shield
            if (ownerInside && (!explosiveOrHeavy || !ShieldShapeHelper.isInside(core, impact))) {
                continue;
            }

            if (ShieldShapeHelper.isInside(core, impact, 0.75D)) {
                float dmg = estimateEntityDamage(proj);
                core.damageCoreOrShield(dmg, owner, explosiveOrHeavy);
                sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, impact.x, impact.y, impact.z, 8, 0.2, 0.2, 0.2, 0.04);
                event.setCanceled(true);
                proj.discard();
                return;
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onLivingIncomingDamage(LivingIncomingDamageEvent event) {
        LivingEntity target = event.getEntity();
        if (!(target.level() instanceof ServerLevel sl)) return;

        boolean isRangedOrExplosive = event.getSource().is(DamageTypeTags.IS_PROJECTILE)
                || event.getSource().is(DamageTypeTags.IS_EXPLOSION)
                || event.getSource().getMsgId().toLowerCase().contains("bullet")
                || event.getSource().getMsgId().toLowerCase().contains("tacz");
        if (!isRangedOrExplosive) return;

        Entity attacker = event.getSource().getEntity();
        Vec3 targetPos = target.position();

        for (BaseCoreBlockEntity core : BaseCoreRegistry.getCores(sl)) {
            if (!core.isShieldActive()) continue;

            if (ShieldShapeHelper.isInside(core, targetPos)) {
                boolean attackerInside = attacker != null && ShieldShapeHelper.isInside(core, attacker.position(), -0.5D);
                if (!attackerInside) {
                    core.damageCoreOrShield(Math.max(12.0F, event.getAmount()), attacker, event.getSource().is(DamageTypeTags.IS_EXPLOSION));
                    event.setCanceled(true);
                    return;
                }
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onExplosionDetonate(ExplosionEvent.Detonate event) {
        if (!(event.getLevel() instanceof ServerLevel sl)) return;
        Vec3 expPos = event.getExplosion().center();
        List<BaseCoreBlockEntity> cores = BaseCoreRegistry.getCores(sl);
        if (cores.isEmpty()) return;

        for (BaseCoreBlockEntity core : cores) {
            if (core.getSelfDestruct().isActive()) {
                event.getAffectedBlocks().remove(core.getBlockPos());
                event.getAffectedBlocks().removeAll(core.getDummyPositions());
            }
            if (!core.isShieldActive()) continue;

            boolean hitAnyProtectedBlock = false;
            Iterator<BlockPos> it = event.getAffectedBlocks().iterator();
            while (it.hasNext()) {
                BlockPos bp = it.next();
                if (ShieldShapeHelper.isInside(core, Vec3.atCenterOf(bp), 0.5D)) {
                    it.remove();
                    hitAnyProtectedBlock = true;
                }
            }

            if (hitAnyProtectedBlock || ShieldShapeHelper.isInside(core, expPos, 4.0D)) {
                core.damageCoreOrShield(35.0F, event.getExplosion().getIndirectSourceEntity(), true);
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onBlockBreak(BlockEvent.BreakEvent event) {
        if (!(event.getLevel() instanceof ServerLevel sl)) return;
        if (event.getPlayer() != null && event.getPlayer().isCreative()) return;
        BaseCoreBlockEntity core = resolveCoreAt(sl, event.getPos());
        if (core != null && core.getSelfDestruct().isActive()) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onLivingDamagePre(LivingDamageEvent.Pre event) {
        if (!(event.getEntity().level() instanceof ServerLevel sl)) return;
        if (!event.getSource().is(DamageTypeTags.IS_EXPLOSION)) return;
        Vec3 pos = event.getEntity().position();
        for (BaseCoreBlockEntity core : BaseCoreRegistry.getCores(sl)) {
            if (!core.isShieldActive() || !core.isEntityAlly(event.getEntity())) continue;
            if (ShieldShapeHelper.isInside(core, pos)) {
                event.setNewDamage(0.0F);
                return;
            }
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public static void registerModCompat() {
        // 1. TaCZ soft-hooks
        if (ModIntegrations.hasTaCZ()) {
            try {
                Class<? extends Event> hurtPreCls = (Class<? extends Event>) Class.forName("com.tacz.guns.api.event.common.EntityHurtByGunEvent$Pre");
                Method getHurtEntity = hurtPreCls.getMethod("getHurtEntity");
                Method getAttacker = hurtPreCls.getMethod("getAttacker");
                Method getBaseAmount = hurtPreCls.getMethod("getBaseAmount");

                NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, false, (Class) hurtPreCls, (Consumer<Event>) ev -> {
                    try {
                        Object hurtObj = getHurtEntity.invoke(ev);
                        if (!(hurtObj instanceof LivingEntity hurt) || !(hurt.level() instanceof ServerLevel sl)) return;
                        Entity attacker = getAttacker.invoke(ev) instanceof Entity a ? a : null;
                        float dmg = getBaseAmount.invoke(ev) instanceof Number n ? n.floatValue() : 20.0F;
                        Vec3 hurtPos = hurt.position();
                        for (BaseCoreBlockEntity core : BaseCoreRegistry.getCores(sl)) {
                            if (!core.isShieldActive()) continue;
                            if (ShieldShapeHelper.isInside(core, hurtPos)) {
                                boolean attackerInside = attacker != null && ShieldShapeHelper.isInside(core, attacker.position(), -0.5D);
                                if (!attackerInside) {
                                    core.damageCoreOrShield(Math.max(25.0F, dmg * 2.0F), attacker, false);
                                    if (ev instanceof ICancellableEvent ce) ce.setCanceled(true);
                                    return;
                                }
                            }
                        }
                        if (InfectedCoreEvents.shouldBlockGunDamage(sl, hurtPos, attacker)) {
                            if (ev instanceof ICancellableEvent ce) ce.setCanceled(true);
                            return;
                        }
                    } catch (Throwable ignored) {}
                });
                BaseNexusMod.LOGGER.info("BaseNexus: TaCZ EntityHurtByGunEvent.Pre hook registered.");
            } catch (Throwable ignored) {}

            for (String clsName : new String[]{
                    "com.tacz.guns.api.event.server.AmmoHitBlockEvent",
                    "com.tacz.guns.api.event.common.AmmoHitBlockEvent"
            }) {
                try {
                    Class<? extends Event> hitBlkCls = (Class<? extends Event>) Class.forName(clsName);
                    Method getLevel = hitBlkCls.getMethod("getLevel");
                    Method getHitResult = hitBlkCls.getMethod("getHitResult");
                    Method getAmmo = hitBlkCls.getMethod("getAmmo");

                    NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, false, (Class) hitBlkCls, (Consumer<Event>) ev -> {
                        try {
                            if (!(getLevel.invoke(ev) instanceof ServerLevel sl)) return;
                            if (!(getHitResult.invoke(ev) instanceof BlockHitResult bhr)) return;
                            Entity ammo = getAmmo.invoke(ev) instanceof Entity e ? e : null;
                            Entity owner = resolveOwner(ammo);
                            BaseCoreBlockEntity directCore = resolveCoreAt(sl, bhr.getBlockPos());
                            if (directCore != null) {
                                directCore.damageCoreOrShield(28.0F, owner, false);
                                if (ev instanceof ICancellableEvent ce) ce.setCanceled(true);
                                return;
                            }
                            Vec3 hitPos = bhr.getLocation();
                            for (BaseCoreBlockEntity core : BaseCoreRegistry.getCores(sl)) {
                                if (!core.isShieldActive()) continue;
                                if (ShieldShapeHelper.isInside(core, hitPos)) {
                                    // Protect blocks inside dome even from friendly rockets/ammo
                                    core.damageCoreOrShield(28.0F, owner, isHeavyOrExplosiveProjectile(ammo));
                                    if (ev instanceof ICancellableEvent ce) ce.setCanceled(true);
                                    return;
                                }
                            }
                            if (InfectedCoreEvents.shouldBlockAmmoHit(sl, bhr.getBlockPos(), hitPos, owner)) {
                                if (ev instanceof ICancellableEvent ce) ce.setCanceled(true);
                                return;
                            }
                        } catch (Throwable ignored) {}
                    });
                    BaseNexusMod.LOGGER.info("BaseNexus: TaCZ {} hook registered.", clsName);
                } catch (Throwable ignored) {}
            }
        }

        // 2. The Hordes HordeFindSpawnPosEvent soft-hook
        if (ModIntegrations.hasHordes()) {
            for (String clsName : new String[]{
                    "net.smileycorp.hordes.hordeevent.events.HordeFindSpawnPosEvent",
                    "net.smileycorp.hordes.common.event.HordeFindSpawnPosEvent"
            }) {
                try {
                    Class<? extends Event> hordeCls = (Class<? extends Event>) Class.forName(clsName);
                    Method getPos = hordeCls.getMethod("getPos");
                    Method getLevel = null;
                    try { getLevel = hordeCls.getMethod("getLevel"); } catch (Throwable ignored) {}
                    final Method fGetLevel = getLevel;

                    Method setPos = null;
                    try { setPos = hordeCls.getMethod("setPos", BlockPos.class); } catch (Throwable ignored) {}
                    final Method fSetPos = setPos;

                    NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, false, (Class) hordeCls, (Consumer<Event>) ev -> {
                        try {
                            Object posObj = getPos.invoke(ev);
                            if (!(posObj instanceof BlockPos bp)) return;
                            ServerLevel sl = (fGetLevel != null && fGetLevel.invoke(ev) instanceof ServerLevel s) ? s : null;
                            if (sl == null) return;
                            if (com.basenexus.config.BaseNexusConfig.ENABLE_STEALTH_SIGNATURE.get() && fSetPos != null) {
                                BlockPos decoy = com.basenexus.block.DecoyBeaconBlockEntity.findNearestActiveDecoy(sl, bp, 96.0D);
                                if (decoy != null) {
                                    fSetPos.invoke(ev, decoy.offset(2, 0, 2));
                                    return;
                                }
                            }
                            BaseCoreBlockEntity core = findProtectingCoreForPos(sl, Vec3.atCenterOf(bp));
                            if (core != null) {
                                if (fSetPos != null) {
                                    Vec3 center = Vec3.atCenterOf(core.getBlockPos());
                                    Vec3 delta = Vec3.atCenterOf(bp).subtract(center);
                                    Vec3 dir = delta.lengthSqr() > 1e-4 ? delta.normalize() : new Vec3(1, 0, 0);
                                    double outR = core.getShieldRadius() + 5.0D;
                                    BlockPos pushed = BlockPos.containing(center.x + dir.x * outR, bp.getY(), center.z + dir.z * outR);
                                    fSetPos.invoke(ev, pushed);
                                } else if (ev instanceof ICancellableEvent ce) {
                                    ce.setCanceled(true);
                                }
                            }
                        } catch (Throwable ignored) {}
                    });
                    BaseNexusMod.LOGGER.info("BaseNexus: The Hordes {} hook registered.", clsName);
                    break;
                } catch (Throwable ignored) {}
            }
        }
    }

    @Nullable
    private static BaseCoreBlockEntity resolveCoreAt(ServerLevel sl, BlockPos pos) {
        BlockEntity be = sl.getBlockEntity(pos);
        if (be instanceof BaseCoreBlockEntity c) return c;
        if (be instanceof ShieldGateBlockEntity gate) return gate.getLinkedCore();
        if (be instanceof NexusDummyBlockEntity d && d.getMasterPos() != null) {
            if (sl.getBlockEntity(d.getMasterPos()) instanceof BaseCoreBlockEntity c) return c;
        }
        return null;
    }

    @Nullable
    public static Entity resolveOwner(@Nullable Entity e) {
        if (e instanceof Projectile p) return p.getOwner();
        if (e instanceof TraceableEntity te) return te.getOwner();
        return null;
    }

    public static boolean isModdedProjectile(Entity e) {
        ResourceLocation key = BuiltInRegistries.ENTITY_TYPE.getKey(e.getType());
        if (key == null) return false;
        String ns = key.getNamespace();
        return "tacz".equals(ns) || "createbigcannons".equals(ns)
                || "createdefensive".equals(ns) || "ritchiesprojectilelib".equals(ns);
    }

    private static boolean isHeavyOrExplosiveProjectile(@Nullable Entity e) {
        if (e == null) return false;
        String id = e.getType().toString().toLowerCase();
        return id.contains("rocket") || id.contains("missile") || id.contains("rpg")
                || id.contains("grenade") || id.contains("cannon") || id.contains("shell")
                || id.contains("artillery") || id.contains("mortar");
    }

    private static float estimateEntityDamage(Entity e) {
        String id = e.getType().toString().toLowerCase();
        double speed = e.getDeltaMovement().length();
        if (id.contains("cannon") || id.contains("shell") || id.contains("artillery") || id.contains("rocket") || id.contains("rpg")) {
            return (float) Math.max(55.0, speed * 45.0);
        }
        if (id.contains("tacz") || id.contains("bullet") || id.contains("ammo")) {
            return (float) Math.max(28.0, speed * 12.0);
        }
        return (float) Math.max(8.0, speed * 6.0);
    }

    public static boolean segmentIntersectsSphere(Vec3 p1, Vec3 p2, Vec3 center, double r) {
        Vec3 d = p2.subtract(p1);
        double lenSq = d.lengthSqr();
        if (lenSq < 1e-6) return p1.distanceToSqr(center) <= r * r;
        double t = Math.max(0.0, Math.min(1.0, center.subtract(p1).dot(d) / lenSq));
        Vec3 closest = p1.add(d.scale(t));
        return closest.distanceToSqr(center) <= (r + 0.6) * (r + 0.6);
    }

    @SubscribeEvent
    public void onEntityMount(EntityMountEvent event) {
        if (event.isDismounting()
                && !event.getLevel().isClientSide()
                && event.getEntityBeingMounted() instanceof NexusDroneEntity drone
                && drone.isAirborneEvacLocked()) {
            if (!drone.allowExplicitDismount(event.getEntityMounting())) {
                event.setCanceled(true);
            }
        }
    }

    @SubscribeEvent
    public void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer sp) {
            NexusDroneEntity.onPlayerLoggedIn(sp);
            ColdSweatCompat.clearPlayerState(sp.getUUID());
        }
    }

    @SubscribeEvent
    public void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer sp) {
            ColdSweatCompat.clearPlayerState(sp.getUUID());
        }
    }
}
