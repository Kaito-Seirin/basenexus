package com.basenexus.event;

import com.basenexus.BaseNexusMod;
import com.basenexus.compat.ModIntegrations;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.*;

/**
 * Handles:
 * 1. Pocket Aegis Generator temporary R=5 protective mini-domes (20s).
 * 2. Protocol Phoenix 128-block radius mycelium/biomass scorch batched at 256 blocks/tick.
 * 3. Bio-Filter Mask 3-minute freeze of spore/hordes infection progression.
 */
public class TacticalArtifactsAndPhoenixHandler {
    private static final double AEGIS_RADIUS = 5.0D;
    private static final int PHOENIX_RADIUS = 128;
    private static final int PHOENIX_BLOCKS_PER_TICK = 256;

    private static final Set<String> FROZEN_INFECTION_IDS = Set.of(
            "spore:mycelium_ef",
            "spore:madness",
            "sporewithin:player_infection",
            "hordes:infected"
    );

    private static final class ActiveAegisDome {
        final ServerLevel level;
        final Vec3 center;
        int ticksRemaining;

        ActiveAegisDome(ServerLevel level, Vec3 center, int ticksRemaining) {
            this.level = level;
            this.center = center;
            this.ticksRemaining = ticksRemaining;
        }
    }

    private static final class PhoenixScorchTask {
        final ServerLevel level;
        final BlockPos center;
        int dx = -PHOENIX_RADIUS;
        int dz = -PHOENIX_RADIUS;
        int dy = -16;

        PhoenixScorchTask(ServerLevel level, BlockPos center) {
            this.level = level;
            this.center = center;
        }

        boolean stepBatch() {
            int processed = 0;
            BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
            int rSq = PHOENIX_RADIUS * PHOENIX_RADIUS;
            int minY = Math.max(level.getMinBuildHeight(), center.getY() - 24);
            int maxY = Math.min(level.getMaxBuildHeight() - 1, center.getY() + 32);
            if (dy < minY - center.getY()) dy = minY - center.getY();

            while (dx <= PHOENIX_RADIUS) {
                while (dz <= PHOENIX_RADIUS) {
                    if (dx * dx + dz * dz <= rSq) {
                        while (center.getY() + dy <= maxY) {
                            mp.set(center.getX() + dx, center.getY() + dy, center.getZ() + dz);
                            dy++;
                            if (level.isLoaded(mp)) {
                                BlockState bs = level.getBlockState(mp);
                                if (bs.is(Blocks.MYCELIUM)) {
                                    level.setBlock(mp, Blocks.DIRT.defaultBlockState(), Block.UPDATE_ALL);
                                } else if (!bs.isAir()) {
                                    ResourceLocation id = BuiltInRegistries.BLOCK.getKey(bs.getBlock());
                                    if (id != null) {
                                        String ns = id.getNamespace();
                                        String path = id.getPath();
                                        if (("spore".equals(ns) || "sporewithin".equals(ns))
                                                && (path.contains("mycelium") || path.contains("biomass") || path.contains("fung") || path.contains("spore") || path.contains("growth") || path.contains("vein"))) {
                                            level.removeBlock(mp, false);
                                        } else if ("spore".equals(ns) || "sporewithin".equals(ns)) {
                                            level.removeBlock(mp, false);
                                        }
                                    }
                                }
                            }
                            processed++;
                            if (processed >= PHOENIX_BLOCKS_PER_TICK) {
                                return false;
                            }
                        }
                        dy = minY - center.getY();
                    }
                    dz++;
                }
                dz = -PHOENIX_RADIUS;
                dx++;
            }
            return true;
        }
    }

    private static final List<ActiveAegisDome> ACTIVE_DOMES = new ArrayList<>();
    private static final List<PhoenixScorchTask> PHOENIX_TASKS = new ArrayList<>();

    public static void spawnAegisDome(ServerLevel level, Vec3 center, int durationTicks) {
        ACTIVE_DOMES.add(new ActiveAegisDome(level, center, durationTicks));
    }

    public static void startPhoenixScorch(ServerLevel level, BlockPos center) {
        PHOENIX_TASKS.add(new PhoenixScorchTask(level, center));
    }

    @SubscribeEvent
    public void onServerTick(ServerTickEvent.Post event) {
        // 1. Tick temporary Aegis Domes
        Iterator<ActiveAegisDome> domeIt = ACTIVE_DOMES.iterator();
        while (domeIt.hasNext()) {
            ActiveAegisDome dome = domeIt.next();
            dome.ticksRemaining--;
            if (dome.ticksRemaining <= 0) {
                domeIt.remove();
                continue;
            }
            ServerLevel sl = dome.level;
            AABB box = new AABB(
                    dome.center.x - AEGIS_RADIUS, dome.center.y - AEGIS_RADIUS, dome.center.z - AEGIS_RADIUS,
                    dome.center.x + AEGIS_RADIUS, dome.center.y + AEGIS_RADIUS, dome.center.z + AEGIS_RADIUS
            );
            for (Mob mob : sl.getEntitiesOfClass(Mob.class, box)) {
                if (!ModIntegrations.isHostileThreat(mob)) continue;
                Vec3 delta = mob.position().subtract(dome.center);
                double dist = delta.length();
                if (dist < AEGIS_RADIUS) {
                    Vec3 dir = dist > 0.01D ? delta.scale(1.0D / dist) : new Vec3(1, 0, 0);
                    Vec3 push = dome.center.add(dir.scale(AEGIS_RADIUS + 0.6D));
                    mob.setPos(push.x, Math.max(mob.getY(), push.y), push.z);
                    mob.setDeltaMovement(dir.scale(0.45D));
                    mob.getNavigation().stop();
                }
            }
            for (Projectile proj : sl.getEntitiesOfClass(Projectile.class, box)) {
                if (proj.getOwner() instanceof Player) continue;
                if (proj.position().distanceToSqr(dome.center) <= AEGIS_RADIUS * AEGIS_RADIUS) {
                    sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, proj.getX(), proj.getY(), proj.getZ(), 4, 0.1, 0.1, 0.1, 0.02);
                    proj.discard();
                }
            }
            if (dome.ticksRemaining == 60) {
                sl.playSound(null, dome.center.x, dome.center.y, dome.center.z,
                        SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.BLOCKS, 1.0F, 1.6F);
            }
            if (dome.ticksRemaining % 5 == 0) {
                renderAegisShell(sl, dome.center);
            }
        }

        // 2. Tick batched Phoenix Scorch tasks (256 blocks/tick)
        Iterator<PhoenixScorchTask> taskIt = PHOENIX_TASKS.iterator();
        while (taskIt.hasNext()) {
            PhoenixScorchTask task = taskIt.next();
            if (task.stepBatch()) {
                taskIt.remove();
            }
        }
    }

    private static void renderAegisShell(ServerLevel sl, Vec3 center) {
        double[] latAngles = {-0.40D, 0.0D, 0.58D, 1.10D};
        int[] pointCounts = {8, 16, 12, 6};
        for (int rIdx = 0; rIdx < latAngles.length; rIdx++) {
            double lat = latAngles[rIdx];
            double ringR = Math.cos(lat) * AEGIS_RADIUS;
            double py = center.y + Math.sin(lat) * AEGIS_RADIUS;
            int count = pointCounts[rIdx];
            for (int i = 0; i < count; i++) {
                double angle = (i / (double) count) * Math.PI * 2.0D;
                double px = center.x + Math.cos(angle) * ringR;
                double pz = center.z + Math.sin(angle) * ringR;
                sl.sendParticles(ParticleTypes.END_ROD, px, py, pz, 1, 0.0, 0.0, 0.0, 0.0);
            }
        }
        sl.sendParticles(ParticleTypes.END_ROD, center.x, center.y + AEGIS_RADIUS, center.z, 1, 0.0, 0.0, 0.0, 0.0);
    }

    @SubscribeEvent
    public void onPlayerTick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer sp)) return;
        if (sp.tickCount % 10 != 0) return;
        if (!sp.hasEffect(BaseNexusMod.BIO_FILTER_EFFECT)) return;

        // Freeze progression of spore:mycelium_ef, spore:madness, sporewithin:player_infection, hordes:infected
        List<MobEffectInstance> toFreeze = new ArrayList<>();
        for (MobEffectInstance eff : sp.getActiveEffects()) {
            ResourceLocation id = BuiltInRegistries.MOB_EFFECT.getKey(eff.getEffect().value());
            if (id != null && FROZEN_INFECTION_IDS.contains(id.toString())) {
                toFreeze.add(eff);
            }
        }
        for (MobEffectInstance eff : toFreeze) {
            // Keep duration paused (+10 ticks to offset 10 ticks elapsed) and clamp amplifier to 0 so infection cannot escalate
            int frozenDuration = Math.max(20, eff.getDuration() + 10);
            sp.forceAddEffect(new MobEffectInstance(
                    eff.getEffect(),
                    frozenDuration,
                    0,
                    eff.isAmbient(),
                    eff.isVisible(),
                    eff.showIcon()
            ), null);
        }
    }
}
