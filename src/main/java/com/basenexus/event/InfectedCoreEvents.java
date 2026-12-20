package com.basenexus.event;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.InfectedCoreBlockEntity;
import com.basenexus.block.InfectedCoreRegistry;
import com.basenexus.compat.ModIntegrations;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

import java.util.List;

/**
 * Enforces the Proto-Hivemind Infected Core's crimson organic shield:
 * blocks all players and projectiles except through an active sector breach.
 */
@EventBusSubscriber(modid = BaseNexusMod.MOD_ID, bus = EventBusSubscriber.Bus.GAME)
public final class InfectedCoreEvents {
    private InfectedCoreEvents() {}

    @SubscribeEvent
    public static void onEntityTick(EntityTickEvent.Pre event) {
        Entity entity = event.getEntity();
        if (entity.level().isClientSide || !(entity.level() instanceof ServerLevel sl)) return;

        List<InfectedCoreBlockEntity> cores = InfectedCoreRegistry.getInfectedCores(sl);
        if (cores.isEmpty()) return;

        if (entity instanceof Player player) {
            if (player.isSpectator() || player.isCreative()) return;
            Vec3 pPos = player.position();
            for (InfectedCoreBlockEntity core : cores) {
                if (!core.isShieldActive()) continue;
                Vec3 cPos = core.getBlockPos().getCenter();
                double r = core.getShieldRadius();
                double dist = pPos.distanceTo(cPos);
                // Repel if crossing the shield wall outside an active breach sector
                if (dist <= r + 0.6D && dist >= r - 2.2D && !core.isInsideBreachSector(pPos)) {
                    Vec3 out = pPos.subtract(cPos);
                    double hLen = Math.hypot(out.x, out.z);
                    Vec3 pushDir = hLen > 0.01D
                            ? new Vec3(out.x / hLen, 0.15D, out.z / hLen)
                            : new Vec3(1.0D, 0.15D, 0.0D);
                    double targetDist = r + 1.4D;
                    player.setDeltaMovement(pushDir.x * 0.85D, 0.28D, pushDir.z * 0.85D);
                    player.hurtMarked = true;
                    player.teleportTo(cPos.x + pushDir.x * targetDist, pPos.y + 0.1D, cPos.z + pushDir.z * targetDist);
                    if (player.tickCount % 20 == 0) {
                        sl.sendParticles(ParticleTypes.CRIMSON_SPORE, pPos.x, pPos.y + 1.0D, pPos.z, 12, 0.4D, 0.6D, 0.4D, 0.04D);
                        sl.playSound(null, player.blockPosition(), SoundEvents.BEACON_DEACTIVATE, SoundSource.HOSTILE, 0.8F, 0.6F);
                        if (player instanceof ServerPlayer sp) {
                            sp.displayClientMessage(Component.literal("§4[Багровый щит]: §cПроход заблокирован! Используйте Устройство взлома для прорыва сектора."), true);
                        }
                    }
                    break;
                }
            }
        } else if (entity instanceof Projectile proj) {
            Entity owner = proj.getOwner();
            if (owner != null && ModIntegrations.isSporeEntity(owner)) {
                return; // Spore faction projectiles pass freely through Infected Core shield
            }
            Vec3 pPos = proj.position();
            for (InfectedCoreBlockEntity core : cores) {
                if (!core.isShieldActive()) continue;
                Vec3 cPos = core.getBlockPos().getCenter();
                double r = core.getShieldRadius();
                double dist = pPos.distanceTo(cPos);
                if (dist <= r + 0.9D && dist >= r - 2.0D && !core.isInsideBreachSector(pPos)) {
                    sl.sendParticles(ParticleTypes.CRIMSON_SPORE, pPos.x, pPos.y, pPos.z, 8, 0.2D, 0.2D, 0.2D, 0.04D);
                    sl.playSound(null, proj.blockPosition(), SoundEvents.SHIELD_BLOCK, SoundSource.HOSTILE, 0.6F, 0.7F);
                    proj.discard();
                    break;
                }
            }
        }
    }

    @SubscribeEvent
    public static void onProjectileImpact(ProjectileImpactEvent event) {
        Projectile proj = event.getProjectile();
        if (proj.level().isClientSide || !(proj.level() instanceof ServerLevel sl)) return;
        Entity owner = proj.getOwner();
        if (owner != null && ModIntegrations.isSporeEntity(owner)) return;
        Vec3 hitPos = event.getRayTraceResult().getLocation();
        for (InfectedCoreBlockEntity core : InfectedCoreRegistry.getInfectedCores(sl)) {
            if (!core.isShieldActive()) continue;
            double r = core.getShieldRadius();
            double dist = hitPos.distanceTo(core.getBlockPos().getCenter());
            if (dist <= r + 1.0D && !core.isInsideBreachSector(hitPos)) {
                sl.sendParticles(ParticleTypes.CRIMSON_SPORE, hitPos.x, hitPos.y, hitPos.z, 6, 0.15D, 0.15D, 0.15D, 0.03D);
                event.setCanceled(true);
                proj.discard();
                return;
            }
        }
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
                // Never destroy the infected_core block itself via generic explosions
                event.getAffectedBlocks().remove(core.getBlockPos());
            }
        }
    }

    @SubscribeEvent
    public static void onBlockBreak(BlockEvent.BreakEvent event) {
        if (!(event.getLevel() instanceof ServerLevel sl)) return;
        if (event.getState().is(BaseNexusMod.INFECTED_CORE_BLOCK.get())) {
            if (!event.getPlayer().isCreative()) {
                event.setCanceled(true);
                event.getPlayer().displayClientMessage(
                        Component.literal("§4[Прото-Рой]: §cЗаражённое Ядро нельзя разрушить вручную — примените Код ликвидации!"),
                        true
                );
            }
        }
    }
}
