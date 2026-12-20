package com.basenexus.event;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.BaseCoreBlockEntity;
import com.basenexus.block.BaseCoreRegistry;
import com.basenexus.block.NexusDummyBlockEntity;
import com.basenexus.block.ShieldGateBlockEntity;
import com.basenexus.compat.ModIntegrations;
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
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import net.neoforged.neoforge.event.entity.living.FinalizeSpawnEvent;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDestroyBlockEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.living.MobSpawnEvent;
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
                double activeR = core.getShieldRadius();

                Vec3 center = Vec3.atCenterOf(core.getBlockPos());
                double prevDist = prev.distanceTo(center);
                double currDist = curr.distanceTo(center);
                double nextDist = lookAhead.distanceTo(center);

                boolean fromOutside = prevDist > activeR - 0.5D || currDist > activeR - 0.5D;
                // Allies & friendly Defense Turrets fire freely from inside outward
                if (!fromOutside && owner != null && core.isEntityAlly(owner)) {
                    continue;
                }

                boolean crossed = (fromOutside && (currDist <= activeR + 0.75D || nextDist <= activeR + 0.75D))
                        || segmentIntersectsSphere(prev, lookAhead, center, activeR);
                if (crossed && fromOutside) {
                    if (entity.level() instanceof ServerLevel sl) {
                        float dmg = estimateEntityDamage(entity);
                        core.damageCoreOrShield(dmg, owner, false);
                        Vec3 dir = curr.subtract(center);
                        Vec3 fx = dir.lengthSqr() > 1e-4 ? center.add(dir.normalize().scale(activeR)) : curr;
                        sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, fx.x, fx.y, fx.z, 10, 0.25, 0.25, 0.25, 0.05);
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
            if (blockPos.distanceTo(Vec3.atCenterOf(core.getBlockPos())) <= core.getShieldRadius() + 1.0D) {
                core.damageCoreOrShield(4.0F, event.getEntity(), false);
                event.setCanceled(true);
                return;
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onMobGriefing(EntityMobGriefingEvent event) {
        Entity e = event.getEntity();
        if (e == null || !(e.level() instanceof ServerLevel sl)) return;
        Vec3 pos = e.position();
        for (BaseCoreBlockEntity core : BaseCoreRegistry.getCores(sl)) {
            if (!core.isShieldActive()) continue;
            if (pos.distanceTo(Vec3.atCenterOf(core.getBlockPos())) <= core.getShieldRadius() + 5.0D) {
                event.setCanGrief(false);
                return;
            }
        }
    }

    @Nullable
    private static BaseCoreBlockEntity findProtectingCoreForPos(ServerLevel sl, Vec3 pos) {
        for (BaseCoreBlockEntity core : BaseCoreRegistry.getCores(sl)) {
            if (!core.isShieldActive()) continue;
            if (Vec3.atCenterOf(core.getBlockPos()).distanceTo(pos) <= core.getShieldRadius() + 1.0D) {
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
            double activeR = core.getShieldRadius();
            Vec3 center = Vec3.atCenterOf(core.getBlockPos());

            if (mobPos.distanceTo(center) >= activeR - 0.5D && targetPos.distanceTo(center) <= activeR) {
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
            double activeR = core.getShieldRadius();
            Vec3 center = Vec3.atCenterOf(core.getBlockPos());
            double mobDist = mobPos.distanceTo(center);
            if (mobDist < activeR - 0.5D) continue;
            if (BaseCoreRegistry.findOpenGateAt(mob.level(), mobPos, core) != null) continue;

            LivingEntity target = mob.getTarget();
            if (target != null && target.position().distanceTo(center) <= activeR) {
                mob.setTarget(null);
            }

            Path path = mob.getNavigation().getPath();
            if (path != null && !path.isDone()) {
                boolean crossesBarrier = Vec3.atCenterOf(path.getTarget()).distanceTo(center) <= activeR + 1.2D;
                if (!crossesBarrier) {
                    for (int i = Math.max(0, path.getNextNodeIndex()); i < path.getNodeCount(); i++) {
                        Node node = path.getNode(i);
                        if (node.asVec3().distanceTo(center) <= activeR + 1.1D) {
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
                    || BaseCoreRegistry.findOpenGateAt(entity.level(), prev, core) != null)) {
                continue;
            }

            Vec3 center = Vec3.atCenterOf(core.getBlockPos());
            Vec3 delta = curr.subtract(center);
            double dist = delta.length();
            if (dist < 1e-4) continue;
            Vec3 dir = delta.scale(1.0D / dist);
            double prevDist = prev.distanceTo(center);

            double halfW = Math.max(0.30D, entity.getBbWidth() * 0.5D);
            double outerR = activeR + halfW + 0.08D;
            double innerR = Math.max(0.5D, activeR - halfW - 0.08D);

            if (prevDist > activeR && dist < outerR) {
                Vec3 clamped = center.add(dir.scale(outerR));
                entity.setPos(clamped.x, clamped.y, clamped.z);

                Vec3 vel = entity.getDeltaMovement();
                double radial = vel.dot(dir);
                if (radial < 0.0D) {
                    entity.setDeltaMovement(vel.subtract(dir.scale(radial)));
                }
                if (entity instanceof ServerPlayer sp && dist < outerR - 0.03D) {
                    sp.connection.teleport(clamped.x, clamped.y, clamped.z, sp.getYRot(), sp.getXRot());
                }
                if (entity.level() instanceof ServerLevel sl && (entity.tickCount % 10 == 0)) {
                    Vec3 fx = center.add(dir.scale(activeR));
                    sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, fx.x, fx.y + 0.8D, fx.z, 4, 0.15, 0.25, 0.15, 0.02);
                    if (entity.tickCount % 30 == 0) {
                        sl.playSound(null, BlockPos.containing(fx), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 0.22F, 1.8F);
                    }
                }
                return;
            }

            if (prevDist <= activeR && dist > innerR) {
                Vec3 clamped = center.add(dir.scale(innerR));
                entity.setPos(clamped.x, clamped.y, clamped.z);

                Vec3 vel = entity.getDeltaMovement();
                double radial = vel.dot(dir);
                if (radial > 0.0D) {
                    entity.setDeltaMovement(vel.subtract(dir.scale(radial)));
                }
                if (entity instanceof ServerPlayer sp && dist > innerR + 0.03D) {
                    sp.connection.teleport(clamped.x, clamped.y, clamped.z, sp.getYRot(), sp.getXRot());
                }
                if (entity.level() instanceof ServerLevel sl && (entity.tickCount % 10 == 0)) {
                    Vec3 fx = center.add(dir.scale(activeR));
                    sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, fx.x, fx.y + 0.8D, fx.z, 4, 0.15, 0.25, 0.15, 0.02);
                    if (entity.tickCount % 30 == 0) {
                        sl.playSound(null, BlockPos.containing(fx), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 0.22F, 1.8F);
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
            Vec3 center = Vec3.atCenterOf(core.getBlockPos());
            double activeR = core.getShieldRadius();

            boolean explosiveOrHeavy = isHeavyOrExplosiveProjectile(proj);
            boolean ownerInside = owner != null && core.isEntityAlly(owner) && owner.position().distanceTo(center) <= activeR;

            // Friendly non-explosive shots pass out; explosive/rocket shots hitting inside dome protect blocks & hit shield
            if (ownerInside && (!explosiveOrHeavy || impact.distanceTo(center) > activeR)) {
                continue;
            }

            if (impact.distanceTo(center) <= activeR + 0.75D) {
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
            Vec3 center = Vec3.atCenterOf(core.getBlockPos());
            double activeR = core.getShieldRadius();

            if (targetPos.distanceTo(center) <= activeR) {
                boolean attackerInside = attacker != null && attacker.position().distanceTo(center) <= activeR - 0.5D;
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
            if (!core.isShieldActive()) continue;
            Vec3 center = Vec3.atCenterOf(core.getBlockPos());
            double protectedR = core.getShieldRadius();

            boolean hitAnyProtectedBlock = false;
            Iterator<BlockPos> it = event.getAffectedBlocks().iterator();
            while (it.hasNext()) {
                BlockPos bp = it.next();
                if (Vec3.atCenterOf(bp).distanceTo(center) <= protectedR + 0.5D) {
                    it.remove();
                    hitAnyProtectedBlock = true;
                }
            }

            if (hitAnyProtectedBlock || expPos.distanceTo(center) <= protectedR + 4.0D) {
                core.damageCoreOrShield(35.0F, event.getExplosion().getIndirectSourceEntity(), true);
            }
        }
    }

    @SubscribeEvent
    public void onLivingDamagePre(LivingDamageEvent.Pre event) {
        if (!(event.getEntity().level() instanceof ServerLevel sl)) return;
        if (!event.getSource().is(DamageTypeTags.IS_EXPLOSION)) return;
        Vec3 pos = event.getEntity().position();
        for (BaseCoreBlockEntity core : BaseCoreRegistry.getCores(sl)) {
            if (!core.isShieldActive() || !core.isEntityAlly(event.getEntity())) continue;
            if (pos.distanceTo(Vec3.atCenterOf(core.getBlockPos())) <= core.getShieldRadius()) {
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
                            Vec3 center = Vec3.atCenterOf(core.getBlockPos());
                            double r = core.getShieldRadius();
                            if (hurtPos.distanceTo(center) <= r) {
                                boolean attackerInside = attacker != null && attacker.position().distanceTo(center) <= r - 0.5;
                                if (!attackerInside) {
                                    core.damageCoreOrShield(Math.max(25.0F, dmg * 2.0F), attacker, false);
                                    if (ev instanceof ICancellableEvent ce) ce.setCanceled(true);
                                    return;
                                }
                            }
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
                                Vec3 center = Vec3.atCenterOf(core.getBlockPos());
                                double r = core.getShieldRadius();
                                if (hitPos.distanceTo(center) <= r) {
                                    // Protect blocks inside dome even from friendly rockets/ammo
                                    core.damageCoreOrShield(28.0F, owner, isHeavyOrExplosiveProjectile(ammo));
                                    if (ev instanceof ICancellableEvent ce) ce.setCanceled(true);
                                    return;
                                }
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
    private static Entity resolveOwner(@Nullable Entity e) {
        if (e instanceof Projectile p) return p.getOwner();
        if (e instanceof TraceableEntity te) return te.getOwner();
        return null;
    }

    private static boolean isModdedProjectile(Entity e) {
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

    private static boolean segmentIntersectsSphere(Vec3 p1, Vec3 p2, Vec3 center, double r) {
        Vec3 d = p2.subtract(p1);
        double lenSq = d.lengthSqr();
        if (lenSq < 1e-6) return p1.distanceToSqr(center) <= r * r;
        double t = Math.max(0.0, Math.min(1.0, center.subtract(p1).dot(d) / lenSq));
        Vec3 closest = p1.add(d.scale(t));
        return closest.distanceToSqr(center) <= (r + 0.6) * (r + 0.6);
    }
}
