package com.basenexus.event;

import com.basenexus.BaseNexusMod;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.AdvancementProgress;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.AABB;

/**
 * Lightweight server-side helper to grant BaseNexus progression advancements safely.
 */
public final class NexusAdvancements {
    private static final String CRITERION = "done";

    private NexusAdvancements() {}

    public static void grant(ServerPlayer player, String id) {
        if (player == null || player.getServer() == null) return;
        ResourceLocation rl = ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, id);
        AdvancementHolder holder = player.getServer().getAdvancements().get(rl);
        if (holder == null) return;
        AdvancementProgress progress = player.getAdvancements().getOrStartProgress(holder);
        if (!progress.isDone()) {
            for (String remaining : progress.getRemainingCriteria()) {
                player.getAdvancements().award(holder, remaining);
            }
        }
    }

    public static void grantNearby(ServerLevel level, BlockPos center, double radius, String id) {
        AABB box = new AABB(center).inflate(radius);
        for (ServerPlayer sp : level.getEntitiesOfClass(ServerPlayer.class, box)) {
            grant(sp, id);
        }
    }
}
