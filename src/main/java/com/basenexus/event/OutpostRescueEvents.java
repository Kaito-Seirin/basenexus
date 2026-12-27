package com.basenexus.event;

import com.basenexus.block.OutpostNodeBlockEntity;
import com.basenexus.compat.EasyNpcCompat;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

import javax.annotation.Nullable;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Outpost Node rescue micro-events: when a corrupted {@link OutpostNodeBlockEntity} is purified,
 * spawns grateful local survivor NPCs (an Outpost Trader offering FE/salvage trades + a Site
 * Security Guard anchored to the outpost with zero cross-chunk escort AI).
 *
 * <p>Works both via explicit {@link #onOutpostPurified(ServerLevel, BlockPos, Player)} calls and
 * automatically via {@link PlayerInteractEvent.RightClickBlock} + bounded {@link LevelTickEvent.Post}
 * observation without needing edits to {@code OutpostNodeBlockEntity.java}.</p>
 *
 * <p>Registered explicitly via {@code NeoForge.EVENT_BUS.register(OutpostRescueEvents.class)}.</p>
 * <p>Server-side only. Zero client imports.</p>
 */
public final class OutpostRescueEvents {
    private static final String SURVIVOR_TAG_PREFIX = "basenexus_outpost_survivor_";
    private static final double DEDUPE_RADIUS = 16.0D;

    private record PendingCheck(ResourceLocation dim, BlockPos pos, @Nullable UUID playerUuid, long expireGameTime) {}

    private static final Map<String, PendingCheck> PENDING_PURIFICATIONS = new ConcurrentHashMap<>();
    private static final Set<String> RESCUED_KEYS = ConcurrentHashMap.newKeySet();

    private OutpostRescueEvents() {}

    /**
     * Explicit hook for callers purifying a corrupted Outpost Node. Idempotent per outpost position.
     *
     * @return number of survivor NPCs spawned (0 if already rescued or spawn failed)
     */
    public static int onOutpostPurified(ServerLevel level, BlockPos outpostPos, @Nullable Player purifier) {
        if (level == null || outpostPos == null) return 0;
        String key = makeKey(level.dimension().location(), outpostPos);
        String anchorTag = SURVIVOR_TAG_PREFIX + outpostPos.asLong();

        if (hasNearbyAnchoredSurvivor(level, outpostPos, anchorTag)) {
            RESCUED_KEYS.add(key);
            return 0;
        }
        if (!RESCUED_KEYS.add(key)) {
            return 0;
        }

        BlockPos traderPos = findSafeSpawnSpot(level, outpostPos, 2, 0);
        BlockPos guardPos = findSafeSpawnSpot(level, outpostPos, -2, 1);

        int spawned = 0;
        Mob trader = EasyNpcCompat.spawnOutpostTrader(level, traderPos, null);
        if (trader != null) {
            trader.addTag(anchorTag);
            spawned++;
        }
        Mob guard = EasyNpcCompat.spawnSecurityGuard(level, guardPos, null);
        if (guard != null) {
            guard.addTag(anchorTag);
            spawned++;
        }

        if (spawned == 0) {
            RESCUED_KEYS.remove(key);
            return 0;
        }

        level.sendParticles(ParticleTypes.HAPPY_VILLAGER,
                outpostPos.getX() + 0.5D, outpostPos.getY() + 1.4D, outpostPos.getZ() + 0.5D,
                16, 1.8D, 0.7D, 1.8D, 0.04D);
        level.playSound(null, outpostPos, SoundEvents.VILLAGER_CELEBRATE, SoundSource.NEUTRAL, 0.9F, 1.05F);

        if (purifier instanceof ServerPlayer sp) {
            sp.displayClientMessage(Component.translatable("message.basenexus.outpost.rescue_spawned"), false);
        }
        return spawned;
    }

    /**
     * Snapshots corrupted Outpost Nodes immediately before {@code Block.useWithoutItem} runs.
     */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getLevel() instanceof ServerLevel sl)) return;
        BlockPos pos = event.getPos();
        BlockEntity be = sl.getBlockEntity(pos);
        if (be instanceof OutpostNodeBlockEntity node && node.isCorrupted()) {
            String key = makeKey(sl.dimension().location(), pos);
            PENDING_PURIFICATIONS.put(key, new PendingCheck(
                    sl.dimension().location(),
                    pos.immutable(),
                    event.getEntity() != null ? event.getEntity().getUUID() : null,
                    sl.getGameTime() + 40L));
        }
    }

    /**
     * Zero-overhead check (exits immediately when {@link #PENDING_PURIFICATIONS} is empty).
     * Triggers survivor spawn on the tick right after a corrupted Outpost Node becomes purified.
     */
    @SubscribeEvent
    public static void onLevelTickPost(LevelTickEvent.Post event) {
        if (PENDING_PURIFICATIONS.isEmpty()) return;
        if (!(event.getLevel() instanceof ServerLevel sl)) return;

        ResourceLocation dim = sl.dimension().location();
        long now = sl.getGameTime();
        Iterator<Map.Entry<String, PendingCheck>> it = PENDING_PURIFICATIONS.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, PendingCheck> entry = it.next();
            PendingCheck check = entry.getValue();
            if (!check.dim().equals(dim)) continue;
            if (now > check.expireGameTime()) {
                it.remove();
                continue;
            }
            if (!sl.isLoaded(check.pos())) continue;
            BlockEntity be = sl.getBlockEntity(check.pos());
            if (!(be instanceof OutpostNodeBlockEntity node)) {
                it.remove();
                continue;
            }
            if (!node.isCorrupted() && node.isActive()) {
                Player purifier = check.playerUuid() != null ? sl.getPlayerByUUID(check.playerUuid()) : null;
                onOutpostPurified(sl, check.pos(), purifier);
                it.remove();
            }
        }
    }

    private static boolean hasNearbyAnchoredSurvivor(ServerLevel level, BlockPos outpostPos, String anchorTag) {
        AABB box = new AABB(outpostPos).inflate(DEDUPE_RADIUS);
        for (Entity e : level.getEntities(null, box)) {
            if (e.isAlive() && e.getTags().contains(anchorTag)) {
                return true;
            }
        }
        return false;
    }

    private static BlockPos findSafeSpawnSpot(ServerLevel level, BlockPos origin, int dx, int dz) {
        int[][] offsets = {
                {dx, dz}, {dx + 1, dz}, {dx, dz + 1}, {dx - 1, dz}, {dx, dz - 1},
                {2, 2}, {-2, -2}, {2, -2}, {-2, 2}, {3, 0}, {-3, 0}, {0, 3}, {0, -3}
        };
        for (int[] off : offsets) {
            BlockPos base = origin.offset(off[0], 0, off[1]);
            for (int dy = 2; dy >= -2; dy--) {
                BlockPos candidate = base.offset(0, dy, 0);
                if (isStandable(level, candidate)) {
                    return candidate;
                }
            }
        }
        return origin.offset(dx, 1, dz);
    }

    private static boolean isStandable(ServerLevel level, BlockPos feet) {
        if (!level.isLoaded(feet)) return false;
        BlockPos below = feet.below();
        BlockPos head = feet.above();
        return level.getBlockState(below).isSolidRender(level, below)
                && level.getBlockState(feet).getCollisionShape(level, feet).isEmpty()
                && level.getBlockState(head).getCollisionShape(level, head).isEmpty()
                && level.getFluidState(feet).isEmpty();
    }

    private static String makeKey(ResourceLocation dim, BlockPos pos) {
        return dim + "@" + pos.asLong();
    }
}
