package com.basenexus.event;

import com.basenexus.block.BaseCoreBlockEntity;
import com.basenexus.block.BaseCoreRegistry;
import com.basenexus.compat.ModIntegrations;
import com.basenexus.network.NexusPackets;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.neoforged.neoforge.network.PacketDistributor;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * Server-side Tactical FTB Teams Ping store & ally broadcaster.
 * - Supports DANGER, RESOURCES, DEFENSE, and RALLY ping types.
 * - Uses safe ModIntegrations.areTeammates(...) reflection hook (works seamlessly with or without FTB Teams).
 * - Also delivers to Base Core owner/allies when within or linked to a core.
 * - Auto-expires pings cleanly without heavy per-tick scanning.
 */
public final class TacticalPingHandler {
    public static final int DEFAULT_DURATION_TICKS = 240; // 12 seconds
    public static final int MIN_DURATION_TICKS = 40;
    public static final int MAX_DURATION_TICKS = 1200;
    private static final int MAX_ACTIVE_PINGS_PER_LEVEL = 64;
    private static final long PLAYER_RATE_LIMIT_TICKS = 10L;

    public enum PingType {
        DANGER(0, 0xFF3B4E, "basenexus.ping.danger"),
        RESOURCES(1, 0x45E67A, "basenexus.ping.resources"),
        DEFENSE(2, 0x2EE6FF, "basenexus.ping.defense"),
        RALLY(3, 0xFFB020, "basenexus.ping.rally");

        public final int id;
        public final int colorRgb;
        public final String langKey;

        PingType(int id, int colorRgb, String langKey) {
            this.id = id;
            this.colorRgb = colorRgb;
            this.langKey = langKey;
        }

        public static PingType byId(int id) {
            for (PingType t : values()) {
                if (t.id == id) return t;
            }
            return RALLY;
        }

        public static PingType byName(String name) {
            if (name == null) return RALLY;
            return switch (name.trim().toLowerCase()) {
                case "danger", "alert", "threat", "enemy" -> DANGER;
                case "resources", "resource", "loot", "ore" -> RESOURCES;
                case "defense", "defend", "shield", "guard" -> DEFENSE;
                default -> RALLY;
            };
        }
    }

    public record TacticalPing(
            UUID id,
            PingType type,
            BlockPos pos,
            UUID authorId,
            String authorName,
            long createdGameTime,
            int durationTicks,
            @Nullable BlockPos corePos
    ) {
        public boolean isExpired(long nowGameTime) {
            return nowGameTime >= createdGameTime + durationTicks;
        }

        public int remainingTicks(long nowGameTime) {
            return (int) Math.max(0L, (createdGameTime + durationTicks) - nowGameTime);
        }
    }

    private static final Map<ServerLevel, List<TacticalPing>> ACTIVE_PINGS =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<UUID, Long> LAST_PING_TICK =
            Collections.synchronizedMap(new java.util.HashMap<>());

    private TacticalPingHandler() {}

    /**
     * Creates, stores, and broadcasts a tactical ping to teammates/allies.
     * Returns null if rate-limited.
     */
    @Nullable
    public static TacticalPing createPing(ServerLevel level, ServerPlayer author, PingType type,
                                          BlockPos pos, int durationTicks, @Nullable BlockPos corePos) {
        long now = level.getGameTime();
        Long last = LAST_PING_TICK.get(author.getUUID());
        if (last != null && now - last < PLAYER_RATE_LIMIT_TICKS && !author.hasPermissions(2)) {
            return null;
        }
        LAST_PING_TICK.put(author.getUUID(), now);

        int clampedDuration = Math.max(MIN_DURATION_TICKS, Math.min(MAX_DURATION_TICKS,
                durationTicks <= 0 ? DEFAULT_DURATION_TICKS : durationTicks));

        BlockPos resolvedCore = corePos;
        if (resolvedCore == null) {
            BaseCoreBlockEntity nearest = BaseCoreRegistry.findNearestCore(level, pos, 128.0D);
            if (nearest != null) {
                resolvedCore = nearest.getBlockPos();
            }
        }

        TacticalPing ping = new TacticalPing(
                UUID.randomUUID(),
                type != null ? type : PingType.RALLY,
                pos.immutable(),
                author.getUUID(),
                author.getGameProfile().getName(),
                now,
                clampedDuration,
                resolvedCore != null ? resolvedCore.immutable() : null
        );

        List<TacticalPing> list = ACTIVE_PINGS.computeIfAbsent(level, k -> Collections.synchronizedList(new ArrayList<>()));
        synchronized (list) {
            pruneList(list, now);
            while (list.size() >= MAX_ACTIVE_PINGS_PER_LEVEL) {
                list.remove(0);
            }
            list.add(ping);
        }

        broadcastPing(level, ping);
        return ping;
    }

    public static void broadcastPing(ServerLevel level, TacticalPing ping) {
        BaseCoreBlockEntity core = (ping.corePos() != null && level.isLoaded(ping.corePos())
                && level.getBlockEntity(ping.corePos()) instanceof BaseCoreBlockEntity c) ? c : null;

        // Backwards-compatible payload using existing WorldPingSyncPayload (0..2 clamped) until coordinator merges v2 ping packet
        NexusPackets.WorldPingSyncPayload legacyPkt = new NexusPackets.WorldPingSyncPayload(
                ping.pos(),
                Math.min(2, ping.type().id),
                ping.authorName(),
                ping.durationTicks()
        );
        Component notice = Component.translatable(
                "basenexus.ping.broadcast",
                Component.translatable(ping.type().langKey),
                ping.authorName(),
                ping.pos().getX(),
                ping.pos().getY(),
                ping.pos().getZ()
        );

        for (ServerPlayer viewer : level.players()) {
            if (!canViewPing(level, viewer.getUUID(), ping, core)) continue;
            PacketDistributor.sendToPlayer(viewer, legacyPkt);
            viewer.displayClientMessage(notice, true);
            viewer.playNotifySound(
                    ping.type() == PingType.DANGER ? SoundEvents.NOTE_BLOCK_PLING.value() : SoundEvents.NOTE_BLOCK_CHIME.value(),
                    SoundSource.PLAYERS,
                    0.55F,
                    ping.type() == PingType.DANGER ? 1.5F : 1.15F
            );
        }
    }

    public static boolean canViewPing(ServerLevel level, UUID viewerId, TacticalPing ping,
                                      @Nullable BaseCoreBlockEntity core) {
        if (viewerId.equals(ping.authorId())) return true;
        if (ModIntegrations.areTeammates(level, ping.authorId(), viewerId)) return true;
        if (core != null && core.isOwnerOrAlly(viewerId)) return true;
        return false;
    }

    public static List<TacticalPing> getActivePingsForPlayer(ServerLevel level, ServerPlayer player) {
        List<TacticalPing> list = ACTIVE_PINGS.get(level);
        if (list == null || list.isEmpty()) return List.of();
        long now = level.getGameTime();
        List<TacticalPing> result = new ArrayList<>();
        synchronized (list) {
            pruneList(list, now);
            for (TacticalPing ping : list) {
                BaseCoreBlockEntity core = (ping.corePos() != null && level.isLoaded(ping.corePos())
                        && level.getBlockEntity(ping.corePos()) instanceof BaseCoreBlockEntity c) ? c : null;
                if (canViewPing(level, player.getUUID(), ping, core)) {
                    result.add(ping);
                }
            }
        }
        return result;
    }

    public static boolean removePing(ServerLevel level, UUID pingId, ServerPlayer requester) {
        List<TacticalPing> list = ACTIVE_PINGS.get(level);
        if (list == null) return false;
        synchronized (list) {
            Iterator<TacticalPing> it = list.iterator();
            while (it.hasNext()) {
                TacticalPing ping = it.next();
                if (ping.id().equals(pingId)
                        && (ping.authorId().equals(requester.getUUID()) || requester.hasPermissions(2))) {
                    it.remove();
                    return true;
                }
            }
        }
        return false;
    }

    public static void pruneExpired(ServerLevel level) {
        List<TacticalPing> list = ACTIVE_PINGS.get(level);
        if (list == null || list.isEmpty()) return;
        long now = level.getGameTime();
        synchronized (list) {
            pruneList(list, now);
        }
    }

    public static void clearLevel(ServerLevel level) {
        ACTIVE_PINGS.remove(level);
    }

    private static void pruneList(List<TacticalPing> list, long now) {
        list.removeIf(p -> p.isExpired(now));
    }
}
