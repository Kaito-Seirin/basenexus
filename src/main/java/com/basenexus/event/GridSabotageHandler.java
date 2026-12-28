package com.basenexus.event;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.BaseCoreBlockEntity;
import com.basenexus.block.BaseCoreRegistry;
import com.basenexus.block.EnergyCableBlockEntity;
import com.basenexus.block.PowerRelayPoleBlockEntity;
import com.basenexus.block.SelfDestructSequence;
import com.basenexus.compat.ModIntegrations;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Stage 4 — Spore &amp; The Hordes Energy Grid Sabotage.
 * Periodically checks active {@link PowerRelayPoleBlockEntity} nodes for nearby hostile mobs
 * without using any area block scans ({@code BlockPos.betweenClosed}).
 */
@EventBusSubscriber(modid = BaseNexusMod.MOD_ID, bus = EventBusSubscriber.Bus.GAME)
public final class GridSabotageHandler {
    private static final int CHECK_INTERVAL_TICKS = 100; // 5s
    private static final long POLE_SABOTAGE_COOLDOWN_TICKS = 600L; // 30s
    private static final int MAX_POLE_SABOTAGES_PER_CYCLE = 2;
    private static final double THREAT_SCAN_RADIUS = 3.5D;
    private static final double FOOTPRINT_SPORE_RADIUS_SQR = 1.5D * 1.5D;
    private static final float MYCELIUM_INFECT_CHANCE = 0.35F;
    private static final double ALERT_RADIUS = 64.0D;

    private static final Map<ServerLevel, Map<BlockPos, Long>> POLE_COOLDOWNS = new WeakHashMap<>();

    private GridSabotageHandler() {}

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (server == null || server.getTickCount() % CHECK_INTERVAL_TICKS != 0) {
            return;
        }

        for (ServerLevel sl : server.getAllLevels()) {
            if (sl == null) continue;
            processLevel(sl);
        }
    }

    private static void processLevel(ServerLevel sl) {
        List<BlockPos> poles = PowerRelayPoleBlockEntity.getAllPoles(sl);
        if (poles.isEmpty()) return;

        long now = sl.getGameTime();
        Map<BlockPos, Long> cooldowns = POLE_COOLDOWNS.computeIfAbsent(sl, k -> new HashMap<>());
        pruneExpiredCooldowns(cooldowns, now);

        int sabotagesThisCycle = 0;
        for (BlockPos pos : poles) {
            if (pos == null || !sl.isLoaded(pos)) continue;

            BlockEntity be = sl.getBlockEntity(pos);
            if (!(be instanceof PowerRelayPoleBlockEntity pole) || pole.isRemoved()) continue;
            if (pole.getTrippedCooldownTicks() > 0) continue;

            Long lastSabotage = cooldowns.get(pos);
            if (lastSabotage != null && now >= lastSabotage && (now - lastSabotage) < POLE_SABOTAGE_COOLDOWN_TICKS) {
                continue;
            }

            AABB threatBox = new AABB(pos).inflate(THREAT_SCAN_RADIUS);
            List<LivingEntity> threats = sl.getEntitiesOfClass(
                    LivingEntity.class,
                    threatBox,
                    e -> e.isAlive() && !(e instanceof Player) && ModIntegrations.isHostileThreat(e)
            );
            if (threats.isEmpty()) continue;

            // 1. Cable mycelium sabotage on the 4 direct horizontal neighbors if a Spore mob hugs the pole footprint
            if (hasSporeNearFootprint(pos, threats)) {
                infectAdjacentCables(sl, pos);
            }

            // 2. Pole overload trip sabotage (capped per cycle per level)
            pole.forceOverloadTrip(sl);
            sl.sendParticles(
                    ParticleTypes.ELECTRIC_SPARK,
                    pos.getX() + 0.5D, pos.getY() + 0.9D, pos.getZ() + 0.5D,
                    14, 0.35D, 0.45D, 0.35D, 0.08D
            );
            sl.sendParticles(
                    ParticleTypes.SMOKE,
                    pos.getX() + 0.5D, pos.getY() + 0.9D, pos.getZ() + 0.5D,
                    10, 0.3D, 0.35D, 0.3D, 0.03D
            );
            warnNearbyAllies(sl, pos);

            cooldowns.put(pos.immutable(), now);
            sabotagesThisCycle++;
            if (sabotagesThisCycle >= MAX_POLE_SABOTAGES_PER_CYCLE) {
                break;
            }
        }
    }

    private static boolean hasSporeNearFootprint(BlockPos polePos, List<LivingEntity> threats) {
        Vec3 belowCenter = polePos.below().getCenter();
        for (LivingEntity entity : threats) {
            if (!ModIntegrations.isSporeEntity(entity)) continue;
            Vec3 ePos = entity.position();
            if (ePos.distanceToSqr(belowCenter) <= FOOTPRINT_SPORE_RADIUS_SQR) {
                return true;
            }
            for (Direction dir : Direction.Plane.HORIZONTAL) {
                if (ePos.distanceToSqr(polePos.relative(dir).getCenter()) <= FOOTPRINT_SPORE_RADIUS_SQR) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void infectAdjacentCables(ServerLevel sl, BlockPos polePos) {
        for (Direction dir : Direction.Plane.HORIZONTAL) {
            BlockPos cp = polePos.relative(dir);
            if (!sl.isLoaded(cp)) continue;
            BlockEntity neighbor = sl.getBlockEntity(cp);
            if (neighbor instanceof EnergyCableBlockEntity cable
                    && !cable.isRemoved()
                    && !cable.isMyceliumInfected()
                    && sl.random.nextFloat() < MYCELIUM_INFECT_CHANCE) {
                cable.setMyceliumInfected(true);
                sl.sendParticles(
                        ParticleTypes.CRIMSON_SPORE,
                        cp.getX() + 0.5D, cp.getY() + 0.6D, cp.getZ() + 0.5D,
                        12, 0.3D, 0.25D, 0.3D, 0.04D
                );
                BaseCoreBlockEntity nearestCore = BaseCoreRegistry.findNearestCore(sl, cp, 96.0D);
                if (!com.basenexus.prologue.PrologueSavedData.isPrologueActive(sl)
                        && (nearestCore == null || !nearestCore.isPrologueSiteCore(sl))) {
                    SelfDestructSequence.broadcastVoice(sl, cp, 48.0D, "basenexus.sd.voice.err_mycelium_cable");
                }
            }
        }
    }

    private static void warnNearbyAllies(ServerLevel sl, BlockPos polePos) {
        if (com.basenexus.prologue.PrologueSavedData.isPrologueActive(sl)) return;
        BaseCoreBlockEntity nearestCore = BaseCoreRegistry.findNearestCore(sl, polePos, 96.0D);
        if (nearestCore != null && nearestCore.isPrologueSiteCore(sl)) return;
        Component msg = Component.translatable("message.basenexus.sabotage.pole_damaged");
        AABB alertBox = new AABB(polePos).inflate(ALERT_RADIUS);
        for (ServerPlayer player : sl.getEntitiesOfClass(ServerPlayer.class, alertBox)) {
            if (nearestCore == null || nearestCore.isOwnerOrAlly(player.getUUID())) {
                player.sendSystemMessage(msg);
            }
        }
    }

    private static void pruneExpiredCooldowns(Map<BlockPos, Long> cooldowns, long now) {
        if (cooldowns.isEmpty()) return;
        Iterator<Map.Entry<BlockPos, Long>> it = cooldowns.entrySet().iterator();
        while (it.hasNext()) {
            long last = it.next().getValue();
            if (now < last || (now - last) >= POLE_SABOTAGE_COOLDOWN_TICKS) {
                it.remove();
            }
        }
    }
}
