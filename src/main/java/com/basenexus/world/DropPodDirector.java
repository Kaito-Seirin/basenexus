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
 * Reusable V28 Drop-Pod Director powering all modes:
 * <ul>
 *   <li>Mode #1 {@link #triggerSite02Drop} -> delegates to {@link #triggerCavernChainDrop} (chained shaft, 3 breakable floors, zero open-sky rings!)</li>
 *   <li>Mode #3 {@link #triggerSupportSquadDrop}: 2 Aegis guard pods (4 guards) + 2 supply pods (2m cooldown)</li>
 *   <li>Mode #4 {@link #triggerLootPodDrop}: weathered salvage drop pod w/ beacon plume</li>
 * </ul>
 * ZERO client imports and ZERO {@code level.explode()}!
 */
public final class DropPodDirector {
    public static final int SUPPORT_COOLDOWN_TICKS = 2400; // 2 min
    public static final int SITE02_SHAFT_HEIGHT = 56;
    public static final int SITE02_DURATION_TICKS = 280;   // 14.0s legacy site02
    public static final int CAVERN_DURATION_TICKS = 340;   // 17.0s chained cavern descent
    public static final int FAST_DURATION_TICKS = 90;      // 4.5s fast glance

    private static final Map<UUID, Long> SUPPORT_COOLDOWNS = new HashMap<>();

    private DropPodDirector() {}

    public static void clearCooldowns() {
        SUPPORT_COOLDOWNS.clear();
    }

    public static List<DropPodEntity> triggerSite02Drop(ServerLevel sl, List<ServerPlayer> players, BlockPos landingHall) {
        return triggerCavernChainDrop(sl, players, landingHall, null);
    }

    public static List<DropPodEntity> triggerSite02Drop(ServerLevel sl, List<ServerPlayer> players,
                                                        BlockPos landingHall, @Nullable String variantOverride) {
        return triggerCavernChainDrop(sl, players, landingHall, variantOverride);
    }

    /**
     * V28 Chained Cavern Drop-Pod:
     * <ul>
     *   <li>Flush with terrain surface ({@code startY = surfaceY}), ZERO floating open-sky rings!</li>
     *   <li>Compact steel winch gantry at {@code surfaceY + 1..surfaceY + 4}.</li>
     *   <li>Digs DOWNWARD {@code 9×9} interior underground shaft into an {@code 11×11×7} subterranean Site-02 chamber.</li>
     *   <li>Places 3 breakable rocky false floors ({@code 0.72 / 0.46 / 0.20}) smashed mid-descent.</li>
     *   <li>Solo = 1 hero pod; Co-op = {@code clamp(players.size(), 1, 4)} pods (no empty filler pods!).</li>
     * </ul>
     */
    public static List<DropPodEntity> triggerCavernChainDrop(ServerLevel sl, List<ServerPlayer> players,
                                                             BlockPos landingHall, @Nullable String variantOverride) {
        List<DropPodEntity> pods = new ArrayList<>();
        if (sl == null || landingHall == null) return pods;

        int cx = landingHall.getX();
        int cz = landingHall.getZ();
        int surfaceY = findSurfaceY(sl, cx, cz, Math.max(sl.getMinBuildHeight() + 56, landingHall.getY() + 30));
        int baseY = Math.max(sl.getMinBuildHeight() + 14, surfaceY - SITE02_SHAFT_HEIGHT);
        int shaftHeight = Math.max(24, surfaceY - baseY);
        int startY = baseY + shaftHeight; // flush with surfaceY!
        BlockPos hallCenter = new BlockPos(cx, baseY, cz);

        if (!areShaftChunksLoaded(sl, hallCenter, 6)) {
            for (ServerPlayer sp : players) {
                sp.displayClientMessage(Component.translatable("message.basenexus.drop_pod.unloaded"), true);
            }
            return pods;
        }

        int f1 = baseY + Math.round(shaftHeight * 0.72F);
        int f2 = baseY + Math.round(shaftHeight * 0.46F);
        int f3 = Math.max(baseY + 7, baseY + Math.round(shaftHeight * 0.20F));
        int[] breachYs = new int[]{f1, f2, f3};

        carveCavernChainShaftAndChamber(sl, hallCenter, shaftHeight, breachYs);
        buildSurfaceWinchGantry(sl, new BlockPos(cx, startY, cz));

        int podCount = Math.min(4, Math.max(1, players.size()));
        double[][] offsets = new double[][]{
                {0.0D, 0.0D}, {2.6D, 0.0D}, {-2.6D, 0.0D}, {0.0D, 2.6D}
        };
        String[] defaultVariants = new String[]{
                DropPodEntity.VARIANT_AEGIS,
                DropPodEntity.VARIANT_AEGIS,
                DropPodEntity.VARIANT_RUST,
                DropPodEntity.VARIANT_SUPPLY
        };
        String leadVariant = DropPodEntity.normalizeVariant(variantOverride, DropPodEntity.VARIANT_AEGIS);
        float winchY = startY + 3.2F;
        DropPodEntity leadPod = null;

        for (int i = 0; i < podCount; i++) {
            double px = cx + offsets[i][0] + 0.5D;
            double pz = cz + offsets[i][1] + 0.5D;
            float podStartY = startY + (i == 0 ? 0.0F : (i * 0.6F));
            String variant = (i == 0) ? leadVariant : defaultVariants[i];

            DropPodEntity pod = BaseNexusMod.DROP_POD_ENTITY.get().create(sl);
            if (pod == null) continue;
            pod.moveTo(px, podStartY, pz, 180.0F, 0.0F);
            pod.configureCavernDrop(variant, podStartY, (float) baseY, winchY, breachYs, CAVERN_DURATION_TICKS - 12);
            sl.addFreshEntity(pod);
            pods.add(pod);
            if (leadPod == null) leadPod = pod;

            if (i < players.size()) {
                ServerPlayer sp = players.get(i);
                sp.fallDistance = 0.0F;
                sp.teleportTo(sl, px, podStartY + 0.90D, pz, 180.0F, 0.0F);
                sp.startRiding(pod, true);
                PacketDistributor.sendToPlayer(sp, new NexusPackets.DropPodCinematicPayload(
                        pod.getId(), variant, true, true, CAVERN_DURATION_TICKS, hallCenter));
                sp.displayClientMessage(Component.translatable("message.basenexus.drop_pod.site02_launch"), false);
            }
        }

        if (leadPod != null) {
            for (int i = 4; i < players.size(); i++) {
                ServerPlayer sp = players.get(i);
                sp.teleportTo(sl, cx + 0.5D, baseY + 1.0D, cz + 4.0D, 180.0F, 0.0F);
                PacketDistributor.sendToPlayer(sp, new NexusPackets.DropPodCinematicPayload(
                        leadPod.getId(), leadVariant, false, true, FAST_DURATION_TICKS, hallCenter));
            }
        }
        sl.playSound(null, new BlockPos(cx, startY + 2, cz),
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
                pod.setSupplyRole(i - 2);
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

    private static boolean areShaftChunksLoaded(ServerLevel sl, BlockPos center, int radius) {
        int minCx = (center.getX() - radius) >> 4;
        int maxCx = (center.getX() + radius) >> 4;
        int minCz = (center.getZ() - radius) >> 4;
        int maxCz = (center.getZ() + radius) >> 4;
        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                if (!sl.hasChunk(cx, cz)) return false;
            }
        }
        return true;
    }

    public static boolean isProtectedShaftBlock(ServerLevel sl, BlockPos pos) {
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
     * Digs strictly DOWNWARD from surfaceY into a 9x9 interior shaft (walls at +/-5, zero walls in sky!)
     * terminating in an 11x11x7 subterranean Site-02 chamber with 3 breakable rocky false floors.
     */
    private static void carveCavernChainShaftAndChamber(ServerLevel sl, BlockPos baseCenter, int shaftHeight, int[] breachYs) {
        int flags = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
        BlockState air = Blocks.AIR.defaultBlockState();
        BlockState pad = Blocks.POLISHED_DEEPSLATE.defaultBlockState();
        BlockState wall = Blocks.DEEPSLATE_BRICKS.defaultBlockState();
        BlockState rim = Blocks.SPRUCE_PLANKS.defaultBlockState();
        BlockState bars = Blocks.IRON_BARS.defaultBlockState();
        BlockState lantern = Blocks.LANTERN.defaultBlockState();
        BlockState rockA = Blocks.COBBLED_DEEPSLATE.defaultBlockState();
        BlockState rockB = Blocks.TUFF.defaultBlockState();
        BlockState rockC = Blocks.GRAVEL.defaultBlockState();

        int cx = baseCenter.getX();
        int baseY = baseCenter.getY();
        int cz = baseCenter.getZ();
        int chamberTopDy = Math.max(7, (breachYs.length > 0 ? breachYs[breachYs.length - 1] - baseY : 7));

        BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();

        // 1. Subterranean Site-02 landing chamber (11x11 interior, solid floor at baseY-1, brick shell at +/-6)
        for (int dy = -1; dy <= chamberTopDy; dy++) {
            int y = baseY + dy;
            for (int dx = -6; dx <= 6; dx++) {
                for (int dz = -6; dz <= 6; dz++) {
                    mp.set(cx + dx, y, cz + dz);
                    if (isProtectedShaftBlock(sl, mp)) continue;
                    boolean wallCol = Math.abs(dx) == 6 || Math.abs(dz) == 6;
                    if (dy == -1) {
                        sl.setBlock(mp, pad, flags);
                    } else if (wallCol) {
                        sl.setBlock(mp, wall, flags);
                    } else {
                        sl.setBlock(mp, air, flags);
                    }
                }
            }
        }
        // Corner warm work lanterns seated on chamber ledges
        for (int sx = -5; sx <= 5; sx += 10) {
            for (int sz = -5; sz <= 5; sz += 10) {
                mp.set(cx + sx, baseY + 1, cz + sz);
                if (!isProtectedShaftBlock(sl, mp)) sl.setBlock(mp, lantern, flags);
            }
        }

        // 2. Underground 9x9 interior shaft (dx/dz -4..4, solid brick walls at +/-5, strictly <= baseY+shaftHeight!)
        for (int dy = chamberTopDy; dy <= shaftHeight; dy++) {
            int y = baseY + dy;
            boolean ring = dy > chamberTopDy + 2 && dy < shaftHeight - 2 && ((dy - chamberTopDy) % 7 == 0);
            for (int dx = -5; dx <= 5; dx++) {
                for (int dz = -5; dz <= 5; dz++) {
                    mp.set(cx + dx, y, cz + dz);
                    if (isProtectedShaftBlock(sl, mp)) continue;
                    boolean outerWall = Math.abs(dx) == 5 || Math.abs(dz) == 5;
                    if (outerWall) {
                        boolean corner = Math.abs(dx) == 5 && Math.abs(dz) == 5;
                        sl.setBlock(mp, (ring && corner) ? rim : wall, flags);
                    } else {
                        boolean edgeLip = ring && (Math.abs(dx) == 4 || Math.abs(dz) == 4);
                        if (edgeLip) {
                            boolean corner = Math.abs(dx) == 4 && Math.abs(dz) == 4;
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

        // 3. Place 3 breakable rocky false floors inside shaft (final floor doubles as Site-02 cavern ceiling!)
        for (int i = 0; i < breachYs.length; i++) {
            int fy = breachYs[i];
            int half = (i == breachYs.length - 1) ? 5 : 4;
            for (int dx = -half; dx <= half; dx++) {
                for (int dz = -half; dz <= half; dz++) {
                    mp.set(cx + dx, fy, cz + dz);
                    if (isProtectedShaftBlock(sl, mp)) continue;
                    int h = Math.floorMod(dx * 31 + dz * 17 + i * 13, 5);
                    BlockState bs = (h == 0) ? rockC : (h <= 2 ? rockA : rockB);
                    sl.setBlock(mp, bs, flags);
                }
            }
        }
    }

    /**
     * Compact grounded surface steel winch gantry (surfaceY+1..surfaceY+4) — ZERO floating sky rings!
     */
    private static void buildSurfaceWinchGantry(ServerLevel sl, BlockPos surfaceCenter) {
        int flags = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
        int cx = surfaceCenter.getX();
        int sy = surfaceCenter.getY();
        int cz = surfaceCenter.getZ();
        BlockState steel = Blocks.IRON_BLOCK.defaultBlockState();
        BlockState bars = Blocks.IRON_BARS.defaultBlockState();
        BlockState brick = Blocks.DEEPSLATE_BRICKS.defaultBlockState();
        BlockState chain = Blocks.CHAIN.defaultBlockState();
        BlockState lantern = Blocks.LANTERN.defaultBlockState();
        BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();

        // Surface collar rim around shaft mouth
        for (int dx = -5; dx <= 5; dx++) {
            for (int dz = -5; dz <= 5; dz++) {
                if (Math.abs(dx) != 5 && Math.abs(dz) != 5) continue;
                mp.set(cx + dx, sy, cz + dz);
                if (!isProtectedShaftBlock(sl, mp)) sl.setBlock(mp, brick, flags);
            }
        }
        // 4 corner steel legs rising to y = sy + 4
        for (int sx = -5; sx <= 5; sx += 10) {
            for (int sz = -5; sz <= 5; sz += 10) {
                for (int dy = 1; dy <= 4; dy++) {
                    mp.set(cx + sx, sy + dy, cz + sz);
                    if (!isProtectedShaftBlock(sl, mp)) sl.setBlock(mp, dy == 4 ? steel : bars, flags);
                }
            }
        }
        // Crossbar overhead beams + central winch drum + hanging chain mount
        for (int d = -5; d <= 5; d++) {
            mp.set(cx + d, sy + 4, cz);
            if (!isProtectedShaftBlock(sl, mp)) sl.setBlock(mp, steel, flags);
            mp.set(cx, sy + 4, cz + d);
            if (!isProtectedShaftBlock(sl, mp)) sl.setBlock(mp, steel, flags);
        }
        mp.set(cx, sy + 3, cz);
        if (!isProtectedShaftBlock(sl, mp)) sl.setBlock(mp, Blocks.GRINDSTONE.defaultBlockState(), flags);
        mp.set(cx, sy + 2, cz);
        if (!isProtectedShaftBlock(sl, mp)) sl.setBlock(mp, chain, flags);
        mp.set(cx + 2, sy + 3, cz);
        if (!isProtectedShaftBlock(sl, mp)) sl.setBlock(mp, lantern, flags);
        mp.set(cx - 2, sy + 3, cz);
        if (!isProtectedShaftBlock(sl, mp)) sl.setBlock(mp, lantern, flags);
    }
}
