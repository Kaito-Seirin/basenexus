package com.basenexus.world;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.BaseCoreBlockEntity;
import com.basenexus.block.BaseCoreRegistry;
import com.basenexus.entity.DropPodEntity;
import com.basenexus.entity.DropPodEntity.PodMode;
import com.basenexus.network.NexusPackets;
import com.basenexus.prologue.PrologueSavedData;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.network.PacketDistributor;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Reusable V26 Drop-Pod Director powering all 3 operational modes:
 * <ul>
 *   <li>Mode #1 {@link #triggerSite02Drop}: 4-pod shaft descent into subterranean vault/Site-02</li>
 *   <li>Mode #3 {@link #triggerSupportSquadDrop}: 2 Aegis guard pods (4 guards) + 2 supply pods (2m cooldown)</li>
 *   <li>Mode #4 {@link #triggerLootPodDrop}: weathered salvage drop pod w/ beacon plume</li>
 * </ul>
 * ZERO client imports and ZERO {@code level.explode()}!
 */
public final class DropPodDirector {
    public static final int SUPPORT_COOLDOWN_TICKS = 2400; // 2 min
    public static final int SITE02_SHAFT_HEIGHT = 52;
    public static final int SITE02_DURATION_TICKS = 280;   // 14.0s full cinema
    public static final int FAST_DURATION_TICKS = 90;      // 4.5s fast glance

    private static final Map<UUID, Long> SUPPORT_COOLDOWNS = new HashMap<>();

    private DropPodDirector() {}

    public static void clearCooldowns() {
        SUPPORT_COOLDOWNS.clear();
    }

    public static List<DropPodEntity> triggerSite02Drop(ServerLevel sl, List<ServerPlayer> players, BlockPos landingHall) {
        return triggerSite02Drop(sl, players, landingHall, null);
    }

    public static List<DropPodEntity> triggerSite02Drop(ServerLevel sl, List<ServerPlayer> players,
                                                        BlockPos landingHall, @Nullable String variantOverride) {
        List<DropPodEntity> pods = new ArrayList<>();
        if (sl == null || landingHall == null) return pods;

        int baseY = Math.max(sl.getMinBuildHeight() + 6, landingHall.getY());
        int startY = Math.min(sl.getMaxBuildHeight() - 6, baseY + SITE02_SHAFT_HEIGHT);
        BlockPos hallCenter = new BlockPos(landingHall.getX(), baseY, landingHall.getZ());

        // P0: Abort cleanly if shaft chunks are unloaded so landing zone is never left inside solid stone!
        if (!areShaftChunksLoaded(sl, hallCenter)) {
            for (ServerPlayer sp : players) {
                sp.displayClientMessage(Component.translatable("message.basenexus.drop_pod.unloaded"), true);
            }
            return pods;
        }

        // Clear vertical drop shaft + build rugged wood/iron/lantern shaft rings (protects bedrock, BEs, BaseCores!)
        carveAndDressDropShaft(sl, hallCenter, startY - baseY);

        int[][] offsets = new int[][]{
                {0, 0}, {3, 0}, {-3, 0}, {0, 3}
        };
        String[] defaultVariants = new String[]{
                DropPodEntity.VARIANT_AEGIS,
                DropPodEntity.VARIANT_AEGIS,
                DropPodEntity.VARIANT_RUST,
                DropPodEntity.VARIANT_SUPPLY
        };

        String leadVariant = DropPodEntity.normalizeVariant(variantOverride, DropPodEntity.VARIANT_AEGIS);
        DropPodEntity leadPod = null;

        for (int i = 0; i < 4; i++) {
            int ox = offsets[i][0];
            int oz = offsets[i][1];
            float podStartY = Math.min(sl.getMaxBuildHeight() - 4, startY + (i == 0 ? 0 : (i * 2)));
            String variant = (i == 0) ? leadVariant : defaultVariants[i];
            boolean cargo = (i == 3);

            DropPodEntity pod = BaseNexusMod.DROP_POD_ENTITY.get().create(sl);
            if (pod == null) continue;
            pod.moveTo(hallCenter.getX() + ox + 0.5D, podStartY, hallCenter.getZ() + oz + 0.5D, 180.0F, 0.0F);
            pod.configureDrop(variant, PodMode.SITE02_SHAFT, cargo, podStartY, (float) baseY, SITE02_DURATION_TICKS - 10);
            sl.addFreshEntity(pod);
            pods.add(pod);
            if (leadPod == null) leadPod = pod;

            if (i < players.size()) {
                ServerPlayer sp = players.get(i);
                sp.fallDistance = 0.0F;
                sp.teleportTo(sl, pod.getX(), pod.getY() + 0.90D, pod.getZ(), 180.0F, 0.0F);
                sp.startRiding(pod, true);
                PacketDistributor.sendToPlayer(sp, new NexusPackets.DropPodCinematicPayload(
                        pod.getId(), variant, true, true, SITE02_DURATION_TICKS, hallCenter));
                sp.displayClientMessage(Component.translatable("message.basenexus.drop_pod.site02_launch"), false);
            }
        }

        // Extra players (>4) or nearby observers receive fast camera cue safely
        if (leadPod != null) {
            for (int i = 4; i < players.size(); i++) {
                ServerPlayer sp = players.get(i);
                sp.teleportTo(sl, hallCenter.getX() + 0.5D, baseY + 1.0D, hallCenter.getZ() + 4.5D, 180.0F, 0.0F);
                PacketDistributor.sendToPlayer(sp, new NexusPackets.DropPodCinematicPayload(
                        leadPod.getId(), leadVariant, false, true, FAST_DURATION_TICKS, hallCenter));
            }
        }
        sl.playSound(null, hallCenter.above(SITE02_SHAFT_HEIGHT / 2),
                SoundEvents.PISTON_CONTRACT, SoundSource.BLOCKS, 2.0F, 0.55F);
        return pods;
    }

    public static int triggerSupportSquadDrop(ServerLevel sl, BlockPos targetPos, @Nullable UUID requester) {
        return triggerSupportSquadDrop(sl, targetPos, requester, null);
    }

    public static int triggerSupportSquadDrop(ServerLevel sl, BlockPos targetPos,
                                              @Nullable UUID requester, @Nullable String variantOverride) {
        if (sl == null || targetPos == null) return 0;
        long now = sl.getGameTime();
        if (requester != null) {
            long last = SUPPORT_COOLDOWNS.getOrDefault(requester, -(long) SUPPORT_COOLDOWN_TICKS);
            long rem = SUPPORT_COOLDOWN_TICKS - (now - last);
            if (rem > 0L) {
                ServerPlayer sp = sl.getServer().getPlayerList().getPlayer(requester);
                if (sp != null) {
                    sp.displayClientMessage(
                            Component.translatable("message.basenexus.drop_pod.cooldown", (rem + 19L) / 20L), true);
                }
                return 0;
            }
            SUPPORT_COOLDOWNS.put(requester, now);
        }

        int[][] ring = new int[][]{
                {4, 0}, {-4, 0}, {0, 4}, {0, -4}
        };
        String squadVariant = DropPodEntity.normalizeVariant(variantOverride, DropPodEntity.VARIANT_AEGIS);
        String supplyVariant = DropPodEntity.normalizeVariant(variantOverride, DropPodEntity.VARIANT_SUPPLY);

        int dropped = 0;
        DropPodEntity leadPod = null;
        for (int i = 0; i < ring.length; i++) {
            int tx = targetPos.getX() + ring[i][0];
            int tz = targetPos.getZ() + ring[i][1];
            int groundY = findSurfaceY(sl, tx, tz, targetPos.getY());
            float startY = Math.min(sl.getMaxBuildHeight() - 4, groundY + 56.0F);
            boolean cargo = i >= 2;
            String variant = cargo ? supplyVariant : squadVariant;

            DropPodEntity pod = BaseNexusMod.DROP_POD_ENTITY.get().create(sl);
            if (pod == null) continue;
            pod.moveTo(tx + 0.5D, startY, tz + 0.5D, i * 90.0F, 0.0F);
            pod.configureDrop(variant, PodMode.SUPPORT_SQUAD, cargo, startY, (float) groundY, 76 + i * 5);
            if (cargo) {
                pod.setSupplyRole(i - 2); // 0 = ammo/repair, 1 = capacitor/shield
            }
            sl.addFreshEntity(pod);
            if (leadPod == null) leadPod = pod;
            dropped++;
        }

        if (leadPod != null) {
            BlockPos notifyCenter = new BlockPos(targetPos.getX(),
                    findSurfaceY(sl, targetPos.getX(), targetPos.getZ(), targetPos.getY()), targetPos.getZ());
            notifyNearbyPlayers(sl, notifyCenter, leadPod.getId(), squadVariant, false, false, FAST_DURATION_TICKS);
            for (ServerPlayer sp : sl.getPlayers(p -> p.blockPosition().distSqr(notifyCenter) <= 64.0D * 64.0D)) {
                sp.displayClientMessage(Component.translatable("message.basenexus.drop_pod.support_incoming"), false);
            }
        }
        return dropped;
    }

    @Nullable
    public static DropPodEntity triggerLootPodDrop(ServerLevel sl, BlockPos surfaceTarget) {
        return triggerLootPodDrop(sl, surfaceTarget, null);
    }

    @Nullable
    public static DropPodEntity triggerLootPodDrop(ServerLevel sl, BlockPos surfaceTarget, @Nullable String variantOverride) {
        if (sl == null || surfaceTarget == null) return null;
        int groundY = findSurfaceY(sl, surfaceTarget.getX(), surfaceTarget.getZ(), surfaceTarget.getY());
        float startY = Math.min(sl.getMaxBuildHeight() - 4, groundY + 64.0F);
        String variant = DropPodEntity.normalizeVariant(variantOverride, DropPodEntity.VARIANT_RUST);

        DropPodEntity pod = BaseNexusMod.DROP_POD_ENTITY.get().create(sl);
        if (pod == null) return null;
        pod.moveTo(surfaceTarget.getX() + 0.5D, startY, surfaceTarget.getZ() + 0.5D,
                sl.random.nextFloat() * 360.0F, 0.0F);
        pod.configureDrop(variant, PodMode.LOOT_POD, true, startY, (float) groundY, 85);
        sl.addFreshEntity(pod);

        BlockPos landPos = new BlockPos(surfaceTarget.getX(), groundY, surfaceTarget.getZ());
        notifyNearbyPlayers(sl, landPos, pod.getId(), variant, false, false, 85);
        for (ServerPlayer sp : sl.getPlayers(p -> p.blockPosition().distSqr(landPos) <= 64.0D * 64.0D)) {
            sp.displayClientMessage(Component.translatable("message.basenexus.drop_pod.loot_incoming"), false);
        }
        return pod;
    }

    private static void notifyNearbyPlayers(ServerLevel sl, BlockPos center, int podId, String variant,
                                            boolean full, boolean tealFog, int durationTicks) {
        NexusPackets.DropPodCinematicPayload payload =
                new NexusPackets.DropPodCinematicPayload(podId, variant, full, tealFog, durationTicks, center);
        for (ServerPlayer sp : sl.getPlayers(p -> p.blockPosition().distSqr(center) <= 48.0D * 48.0D)) {
            PacketDistributor.sendToPlayer(sp, payload);
        }
    }

    private static int findSurfaceY(ServerLevel sl, int x, int z, int fallbackY) {
        if (!sl.hasChunk(x >> 4, z >> 4)) return fallbackY;
        int y = sl.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        if (y < sl.getMinBuildHeight() + 4) return fallbackY;
        return y;
    }

    private static boolean areShaftChunksLoaded(ServerLevel sl, BlockPos center) {
        int minCx = (center.getX() - 4) >> 4;
        int maxCx = (center.getX() + 4) >> 4;
        int minCz = (center.getZ() - 4) >> 4;
        int maxCz = (center.getZ() + 4) >> 4;
        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                if (!sl.hasChunk(cx, cz)) return false;
            }
        }
        return true;
    }

    private static boolean isProtectedShaftBlock(ServerLevel sl, BlockPos pos) {
        if (!sl.isLoaded(pos)) return true;
        if (PrologueSavedData.isInsideActiveSector01(sl, pos)) return true;
        for (BaseCoreBlockEntity core : BaseCoreRegistry.getCores(sl)) {
            if (core.isRemoved()) continue;
            double protectR = Math.max(12.0D, core.getShieldRadius() + 4.0D);
            if (core.getBlockPos().distSqr(pos) <= protectR * protectR) {
                return true;
            }
        }
        if (sl.getBlockEntity(pos) != null) return true;
        return sl.getBlockState(pos).getDestroySpeed(sl, pos) < 0.0F;
    }

    /**
     * Clears a clean 7x7 vertical shaft with solid deepslate landing pad and rugged
     * wood/iron/lantern shaft rings every 6m (zero collapsing scaffolding!).
     * Protects bedrock/unbreakable blocks, BlockEntities, and active BaseCore/Site-01 zones.
     */
    private static void carveAndDressDropShaft(ServerLevel sl, BlockPos center, int height) {
        int flags = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
        BlockState air = Blocks.AIR.defaultBlockState();
        BlockState pad = Blocks.POLISHED_DEEPSLATE.defaultBlockState();
        BlockState rim = Blocks.SPRUCE_PLANKS.defaultBlockState();
        BlockState bars = Blocks.IRON_BARS.defaultBlockState();
        BlockState lantern = Blocks.LANTERN.defaultBlockState();
        BlockState wall = Blocks.DEEPSLATE_BRICKS.defaultBlockState();

        BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
        // Solid landing floor (9x9)
        for (int dx = -4; dx <= 4; dx++) {
            for (int dz = -4; dz <= 4; dz++) {
                mp.set(center.getX() + dx, center.getY() - 1, center.getZ() + dz);
                if (!isProtectedShaftBlock(sl, mp)) sl.setBlock(mp, pad, flags);
            }
        }
        // Clear interior shaft (7x7) & seal perimeter ring every layer where fluids exist
        for (int dy = 0; dy <= height; dy++) {
            boolean ring = (dy >= 4 && dy % 6 == 0);
            int y = center.getY() + dy;
            for (int dx = -4; dx <= 4; dx++) {
                for (int dz = -4; dz <= 4; dz++) {
                    mp.set(center.getX() + dx, y, center.getZ() + dz);
                    if (isProtectedShaftBlock(sl, mp)) continue;
                    boolean edge = Math.abs(dx) == 4 || Math.abs(dz) == 4;
                    if (edge) {
                        boolean corner = Math.abs(dx) == 4 && Math.abs(dz) == 4;
                        if (ring) {
                            sl.setBlock(mp, corner ? rim : wall, flags);
                        } else if (!sl.getBlockState(mp).getFluidState().isEmpty()
                                || (dy <= 32 && sl.isEmptyBlock(mp))) {
                            sl.setBlock(mp, wall, flags);
                        }
                    } else {
                        boolean innerLip = ring && (Math.abs(dx) == 3 || Math.abs(dz) == 3);
                        if (innerLip) {
                            boolean corner = Math.abs(dx) == 3 && Math.abs(dz) == 3;
                            sl.setBlock(mp, corner ? rim : bars, flags);
                            if (corner) {
                                BlockPos lp = mp.above();
                                if (!isProtectedShaftBlock(sl, lp)) sl.setBlock(lp, lantern, flags);
                            }
                        } else {
                            sl.setBlock(mp, air, flags);
                        }
                    }
                }
            }
        }
    }
}
