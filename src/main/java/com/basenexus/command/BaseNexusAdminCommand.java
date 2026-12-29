package com.basenexus.command;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.BaseCoreBlock;
import com.basenexus.block.BaseCoreBlockEntity;
import com.basenexus.block.BaseCoreRegistry;
import com.basenexus.block.ConstructionScaffoldBlock;
import com.basenexus.block.DroneBuildQueue;
import com.basenexus.block.InfectedCoreBlockEntity;
import com.basenexus.block.NexusDummyBlock;
import com.basenexus.block.NexusDummyBlockEntity;
import com.basenexus.entity.NexusDroneEntity;
import com.basenexus.event.TacticalPingHandler;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.Skeleton;
import net.minecraft.world.entity.monster.Zombie;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import javax.annotation.Nullable;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Admin diagnostic command tree under /basenexus admin (OP level 2):
 * - /basenexus admin core spawn <tier> [<pos>]
 * - /basenexus admin trigger <siege|breach|blackout|wave> [<pos>] [<value>]
 * - /basenexus admin ports [<tier|outpost>]
 * - /basenexus admin clearzone [<radius>] [<pos>]
 * - /basenexus admin swarm [<pos>]
 * - /basenexus admin ping <danger|resources|defense|rally> [<pos>]
 *
 * ZERO client imports — reads geo.json port anchors cleanly from classpath resources.
 */
public final class BaseNexusAdminCommand {
    private static final List<String> PING_TYPES = List.of("danger", "resources", "defense", "rally");
    private static final List<String> PORT_TARGETS = List.of("0", "1", "2", "3", "4", "5", "outpost");
    private static final List<String> DROP_POD_VARIANTS = List.of("aegis", "rust", "supply");

    private static final SuggestionProvider<CommandSourceStack> PING_SUGGESTIONS =
            (ctx, builder) -> SharedSuggestionProvider.suggest(PING_TYPES, builder);
    private static final SuggestionProvider<CommandSourceStack> PORT_SUGGESTIONS =
            (ctx, builder) -> SharedSuggestionProvider.suggest(PORT_TARGETS, builder);
    private static final SuggestionProvider<CommandSourceStack> DROP_POD_VARIANT_SUGGESTIONS =
            (ctx, builder) -> SharedSuggestionProvider.suggest(DROP_POD_VARIANTS, builder);

    private BaseNexusAdminCommand() {}

    public static void onRegisterCommands(RegisterCommandsEvent event) {
        register(event.getDispatcher());
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(
                Commands.literal("basenexus")
                        .requires(src -> src.hasPermission(2))
                        .then(Commands.literal("admin")
                                .then(Commands.literal("core")
                                        .then(Commands.literal("spawn")
                                                .then(Commands.argument("tier", IntegerArgumentType.integer(0, 5))
                                                        .executes(ctx -> spawnCore(ctx,
                                                                IntegerArgumentType.getInteger(ctx, "tier"),
                                                                BlockPos.containing(ctx.getSource().getPosition()).offset(0, 0, 3)))
                                                        .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                                                .executes(ctx -> spawnCore(ctx,
                                                                        IntegerArgumentType.getInteger(ctx, "tier"),
                                                                        BlockPosArgument.getLoadedBlockPos(ctx, "pos")))))))
                                .then(Commands.literal("trigger")
                                        .then(Commands.literal("siege")
                                                .executes(ctx -> triggerSiege(ctx, BlockPos.containing(ctx.getSource().getPosition())))
                                                .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                                        .executes(ctx -> triggerSiege(ctx, BlockPosArgument.getLoadedBlockPos(ctx, "pos")))))
                                        .then(Commands.literal("breach")
                                                .executes(ctx -> triggerBreach(ctx, BlockPos.containing(ctx.getSource().getPosition()), 200))
                                                .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                                        .executes(ctx -> triggerBreach(ctx, BlockPosArgument.getLoadedBlockPos(ctx, "pos"), 200))
                                                        .then(Commands.argument("ticks", IntegerArgumentType.integer(20, 2400))
                                                                .executes(ctx -> triggerBreach(ctx,
                                                                        BlockPosArgument.getLoadedBlockPos(ctx, "pos"),
                                                                        IntegerArgumentType.getInteger(ctx, "ticks"))))))
                                        .then(Commands.literal("blackout")
                                                .executes(ctx -> triggerBlackout(ctx, BlockPos.containing(ctx.getSource().getPosition())))
                                                .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                                        .executes(ctx -> triggerBlackout(ctx, BlockPosArgument.getLoadedBlockPos(ctx, "pos")))))
                                        .then(Commands.literal("wave")
                                                .executes(ctx -> triggerWave(ctx, BlockPos.containing(ctx.getSource().getPosition()), 6))
                                                .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                                        .executes(ctx -> triggerWave(ctx, BlockPosArgument.getLoadedBlockPos(ctx, "pos"), 6))
                                                        .then(Commands.argument("count", IntegerArgumentType.integer(1, 24))
                                                                .executes(ctx -> triggerWave(ctx,
                                                                        BlockPosArgument.getLoadedBlockPos(ctx, "pos"),
                                                                        IntegerArgumentType.getInteger(ctx, "count")))))))
                                .then(Commands.literal("ports")
                                        .executes(ctx -> inspectPorts(ctx, "5"))
                                        .then(Commands.argument("target", StringArgumentType.word())
                                                .suggests(PORT_SUGGESTIONS)
                                                .executes(ctx -> inspectPorts(ctx, StringArgumentType.getString(ctx, "target")))))
                                .then(Commands.literal("clearzone")
                                        .executes(ctx -> clearZone(ctx, 12, BlockPos.containing(ctx.getSource().getPosition())))
                                        .then(Commands.argument("radius", IntegerArgumentType.integer(1, 32))
                                                .executes(ctx -> clearZone(ctx,
                                                        IntegerArgumentType.getInteger(ctx, "radius"),
                                                        BlockPos.containing(ctx.getSource().getPosition())))
                                                .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                                        .executes(ctx -> clearZone(ctx,
                                                                IntegerArgumentType.getInteger(ctx, "radius"),
                                                                BlockPosArgument.getLoadedBlockPos(ctx, "pos"))))))
                                .then(Commands.literal("swarm")
                                        .executes(ctx -> inspectSwarm(ctx, BlockPos.containing(ctx.getSource().getPosition())))
                                        .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                                .executes(ctx -> inspectSwarm(ctx, BlockPosArgument.getLoadedBlockPos(ctx, "pos")))))
                                .then(Commands.literal("ping")
                                        .then(Commands.argument("type", StringArgumentType.word())
                                                .suggests(PING_SUGGESTIONS)
                                                .executes(ctx -> sendPing(ctx,
                                                        StringArgumentType.getString(ctx, "type"),
                                                        BlockPos.containing(ctx.getSource().getPosition())))
                                                .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                                        .executes(ctx -> sendPing(ctx,
                                                                StringArgumentType.getString(ctx, "type"),
                                                                BlockPosArgument.getLoadedBlockPos(ctx, "pos"))))))
                        )
                        .then(Commands.literal("test")
                                .then(Commands.literal("droppod")
                                        .then(Commands.literal("site02")
                                                .executes(ctx -> testDropPod(ctx, "site02", null))
                                                .then(Commands.argument("variant", StringArgumentType.word())
                                                        .suggests(DROP_POD_VARIANT_SUGGESTIONS)
                                                        .executes(ctx -> testDropPod(ctx, "site02",
                                                                StringArgumentType.getString(ctx, "variant")))))
                                        .then(Commands.literal("support")
                                                .executes(ctx -> testDropPod(ctx, "support", null))
                                                .then(Commands.argument("variant", StringArgumentType.word())
                                                        .suggests(DROP_POD_VARIANT_SUGGESTIONS)
                                                        .executes(ctx -> testDropPod(ctx, "support",
                                                                StringArgumentType.getString(ctx, "variant")))))
                                        .then(Commands.literal("loot")
                                                .executes(ctx -> testDropPod(ctx, "loot", null))
                                                .then(Commands.argument("variant", StringArgumentType.word())
                                                        .suggests(DROP_POD_VARIANT_SUGGESTIONS)
                                                        .executes(ctx -> testDropPod(ctx, "loot",
                                                                StringArgumentType.getString(ctx, "variant")))))))
        );
    }

    private static int testDropPod(CommandContext<CommandSourceStack> ctx, String mode, @Nullable String variant) {
        CommandSourceStack src = ctx.getSource();
        ServerLevel sl = src.getLevel();
        ServerPlayer sp = src.getPlayer();
        BlockPos target = BlockPos.containing(src.getPosition());
        switch (mode) {
            case "site02" -> {
                BlockPos hall = new BlockPos(target.getX(), Math.max(sl.getMinBuildHeight() + 12, target.getY() - 28), target.getZ());
                List<ServerPlayer> riders = sp != null ? List.of(sp) : List.of();
                int count = com.basenexus.world.DropPodDirector.triggerSite02Drop(sl, riders, hall, variant).size();
                src.sendSuccess(() -> Component.translatable("message.basenexus.drop_pod.test_site02", count), true);
                return count > 0 ? 1 : 0;
            }
            case "support" -> {
                int count = com.basenexus.world.DropPodDirector.triggerSupportSquadDrop(sl, target, null, variant);
                src.sendSuccess(() -> Component.translatable("message.basenexus.drop_pod.test_support", count), true);
                return count > 0 ? 1 : 0;
            }
            default -> {
                var pod = com.basenexus.world.DropPodDirector.triggerLootPodDrop(sl, target.offset(3, 0, 0), variant);
                if (pod == null) return 0;
                src.sendSuccess(() -> Component.translatable("message.basenexus.drop_pod.test_loot", pod.getVariant()), true);
                return 1;
            }
        }
    }

    private static int spawnCore(CommandContext<CommandSourceStack> ctx, int targetTier, BlockPos pos) {
        CommandSourceStack src = ctx.getSource();
        ServerLevel sl = src.getLevel();
        ServerPlayer sp = src.getPlayer();

        sl.setBlock(pos, BaseNexusMod.BASE_CORE_BLOCK.get().defaultBlockState(), Block.UPDATE_ALL);
        BlockPos curPos = pos;
        if (!(sl.getBlockEntity(curPos) instanceof BaseCoreBlockEntity core)) {
            src.sendFailure(Component.translatable("command.basenexus.admin.spawn_failed"));
            return 0;
        }
        if (sp != null) {
            core.setOwnerUuid(sp.getUUID());
        }
        // Step cleanly through T0 -> T1 (lift +1 Y) -> ... -> targetTier using real multiblock logic
        if (targetTier > 0 && sp != null) {
            for (int t = 1; t <= targetTier; t++) {
                boolean ok = core.startTimedUpgrade(t, sp, true);
                if (!ok) {
                    src.sendFailure(Component.translatable("command.basenexus.admin.upgrade_failed", t));
                    return 0;
                }
                if (t == 1 && sl.getBlockEntity(curPos.above()) instanceof BaseCoreBlockEntity lifted) {
                    curPos = curPos.above();
                    core = lifted;
                } else if (sl.getBlockEntity(curPos) instanceof BaseCoreBlockEntity same) {
                    core = same;
                }
            }
        }
        core.getEnergyStorage().receiveEnergy(core.getMaxEnergy() / 2, false);
        core.markDirtyAndSync();
        final BlockPos finalPos = curPos;
        final int finalTier = core.getTier();
        src.sendSuccess(() -> Component.translatable("command.basenexus.admin.core_spawned",
                finalTier, finalPos.getX(), finalPos.getY(), finalPos.getZ()), true);
        return 1;
    }

    private static int triggerSiege(CommandContext<CommandSourceStack> ctx, BlockPos origin) {
        CommandSourceStack src = ctx.getSource();
        ServerLevel sl = src.getLevel();
        BaseCoreBlockEntity core = findNearestCore(sl, origin);
        if (core == null) {
            src.sendFailure(Component.translatable("command.basenexus.error.no_core"));
            return 0;
        }
        boolean next = !core.isSiegeMode();
        core.setSiegeMode(next);
        src.sendSuccess(() -> Component.translatable("command.basenexus.admin.siege",
                next ? "ON" : "OFF", core.getBlockPos().toShortString()), true);
        return 1;
    }

    private static int triggerBreach(CommandContext<CommandSourceStack> ctx, BlockPos origin, int ticks) {
        CommandSourceStack src = ctx.getSource();
        ServerLevel sl = src.getLevel();

        // Check Infected Core first if closer within 96m
        InfectedCoreBlockEntity infected = findNearestInfected(sl, origin, 96.0D);
        BaseCoreBlockEntity core = findNearestCore(sl, origin);
        if (infected != null && (core == null || infected.getBlockPos().distSqr(origin) < core.getBlockPos().distSqr(origin))) {
            BlockPos icp = infected.getBlockPos();
            float angle = (float) Math.atan2(origin.getZ() - icp.getZ(), origin.getX() - icp.getX());
            infected.openBreach(sl, angle, ticks);
            src.sendSuccess(() -> Component.translatable("command.basenexus.admin.breach_infected",
                    ticks, icp.toShortString()), true);
            return 1;
        }
        if (core == null) {
            src.sendFailure(Component.translatable("command.basenexus.error.no_core"));
            return 0;
        }
        core.triggerMicroBreach(ticks);
        src.sendSuccess(() -> Component.translatable("command.basenexus.admin.breach_core",
                ticks, core.getBlockPos().toShortString()), true);
        return 1;
    }

    private static int triggerBlackout(CommandContext<CommandSourceStack> ctx, BlockPos origin) {
        CommandSourceStack src = ctx.getSource();
        ServerLevel sl = src.getLevel();
        BaseCoreBlockEntity core = findNearestCore(sl, origin);
        if (core == null) {
            src.sendFailure(Component.translatable("command.basenexus.error.no_core"));
            return 0;
        }
        core.triggerBlackout(sl);
        src.sendSuccess(() -> Component.translatable("command.basenexus.admin.blackout",
                core.getBlockPos().toShortString()), true);
        return 1;
    }

    private static int triggerWave(CommandContext<CommandSourceStack> ctx, BlockPos origin, int count) {
        CommandSourceStack src = ctx.getSource();
        ServerLevel sl = src.getLevel();
        BaseCoreBlockEntity core = findNearestCore(sl, origin);
        BlockPos center = core != null ? core.getBlockPos() : origin;
        double spawnRadius = core != null ? Math.max(16.0D, core.getShieldRadius() + 4.0D) : 18.0D;

        int spawned = 0;
        for (int i = 0; i < count; i++) {
            double ang = (Math.PI * 2.0D * i) / Math.max(1, count);
            int x = (int) Math.round(center.getX() + 0.5D + Math.cos(ang) * spawnRadius);
            int z = (int) Math.round(center.getZ() + 0.5D + Math.sin(ang) * spawnRadius);
            int y = sl.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            Entity mob = (i % 3 == 0) ? new Skeleton(EntityType.SKELETON, sl) : new Zombie(EntityType.ZOMBIE, sl);
            mob.moveTo(x + 0.5D, y, z + 0.5D, (float) (ang * 180.0D / Math.PI) + 90.0F, 0.0F);
            if (sl.addFreshEntity(mob)) {
                spawned++;
                sl.sendParticles(ParticleTypes.SMOKE, x + 0.5D, y + 1.0D, z + 0.5D, 6, 0.25D, 0.4D, 0.25D, 0.02D);
            }
        }
        final int total = spawned;
        src.sendSuccess(() -> Component.translatable("command.basenexus.admin.wave", total, center.toShortString()), true);
        return total;
    }

    private static int inspectPorts(CommandContext<CommandSourceStack> ctx, String target) {
        CommandSourceStack src = ctx.getSource();
        String norm = target.trim().toLowerCase();
        List<String> paths = new ArrayList<>();
        if ("outpost".equals(norm)) {
            paths.add("/assets/basenexus/geo/block/outpost_node.geo.json");
            paths.add("/assets/basenexus/geo/block/outpost_node_corrupted.geo.json");
        } else {
            paths.add("/assets/basenexus/geo/block/base_core_t" + norm + ".geo.json");
        }

        int foundAny = 0;
        for (String path : paths) {
            List<String> portBones = readPortBonesFromResource(path);
            if (portBones == null) {
                src.sendFailure(Component.translatable("command.basenexus.admin.ports_missing", path));
                continue;
            }
            foundAny++;
            final String p = path;
            final int count = portBones.size();
            final String names = portBones.isEmpty() ? "-" : String.join(", ", portBones);
            src.sendSuccess(() -> Component.translatable("command.basenexus.admin.ports_result", p, count, names), false);
        }
        return foundAny;
    }

    @Nullable
    private static List<String> readPortBonesFromResource(String resourcePath) {
        try (InputStream is = BaseNexusMod.class.getResourceAsStream(resourcePath)) {
            if (is == null) return null;
            JsonObject root = JsonParser.parseReader(new InputStreamReader(is, StandardCharsets.UTF_8)).getAsJsonObject();
            JsonArray geos = root.getAsJsonArray("minecraft:geometry");
            if (geos == null || geos.isEmpty()) return List.of();
            JsonArray bones = geos.get(0).getAsJsonObject().getAsJsonArray("bones");
            if (bones == null) return List.of();
            List<String> matches = new ArrayList<>();
            for (JsonElement el : bones) {
                JsonObject bone = el.getAsJsonObject();
                if (!bone.has("name")) continue;
                String name = bone.get("name").getAsString();
                if (name.startsWith("port_") || name.startsWith("wire_anchor")) {
                    matches.add(name);
                }
            }
            return matches;
        } catch (Exception ex) {
            return null;
        }
    }

    private static int clearZone(CommandContext<CommandSourceStack> ctx, int radius, BlockPos center) {
        CommandSourceStack src = ctx.getSource();
        ServerLevel sl = src.getLevel();
        int r = Math.max(1, Math.min(32, radius));
        int removedBlocks = 0;
        int removedEntities = 0;

        // First disassemble any BaseCores inside the zone so their registries/dummies clean up properly
        BlockPos min = center.offset(-r, -Math.min(r, 12), -r);
        BlockPos max = center.offset(r, Math.min(r, 16), r);
        List<BlockPos> coresToRemove = new ArrayList<>();
        for (BlockPos bp : BlockPos.betweenClosed(min, max)) {
            if (!sl.isLoaded(bp)) continue;
            BlockEntity be = sl.getBlockEntity(bp);
            if (be instanceof BaseCoreBlockEntity) {
                coresToRemove.add(bp.immutable());
            }
        }
        for (BlockPos cp : coresToRemove) {
            if (sl.getBlockEntity(cp) instanceof BaseCoreBlockEntity core) {
                core.disassembleMultiblock();
            }
            sl.setBlock(cp, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            removedBlocks++;
        }

        // Remove leftover test scaffolds & orphaned nexus dummies
        for (BlockPos bp : BlockPos.betweenClosed(min, max)) {
            if (!sl.isLoaded(bp)) continue;
            Block b = sl.getBlockState(bp).getBlock();
            if (b instanceof ConstructionScaffoldBlock
                    || b instanceof NexusDummyBlock
                    || b instanceof BaseCoreBlock) {
                if (sl.getBlockEntity(bp) instanceof NexusDummyBlockEntity) {
                    sl.removeBlockEntity(bp);
                }
                sl.setBlock(bp, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                removedBlocks++;
            }
        }

        // Remove test hostile mobs, loose items, and idle drones in box
        AABB box = new AABB(center).inflate(r);
        for (Entity e : sl.getEntities((Entity) null, box, ent ->
                ent instanceof Enemy || ent instanceof ItemEntity || ent instanceof NexusDroneEntity)) {
            e.discard();
            removedEntities++;
        }

        final int rb = removedBlocks;
        final int re = removedEntities;
        src.sendSuccess(() -> Component.translatable("command.basenexus.admin.clearzone", r, rb, re), true);
        return 1;
    }

    private static int inspectSwarm(CommandContext<CommandSourceStack> ctx, BlockPos origin) {
        CommandSourceStack src = ctx.getSource();
        ServerLevel sl = src.getLevel();
        BaseCoreBlockEntity core = findNearestCore(sl, origin);
        if (core == null) {
            src.sendFailure(Component.translatable("command.basenexus.error.no_core"));
            return 0;
        }
        DroneBuildQueue q = core.getDroneBuildQueue();
        int jobs = q.getActiveJobCount();
        int claimed = q.getClaimedTaskCount();
        int queued = q.size();
        float topMult = 1.0F;
        for (UUID jid : q.getActiveJobIds()) {
            topMult = Math.max(topMult, q.getSwarmSpeedMultiplier(jid));
        }
        final int fQueued = queued;
        final int fJobs = jobs;
        final int fClaimed = claimed;
        final int fBonusPct = Math.round((topMult - 1.0F) * 100.0F);
        src.sendSuccess(() -> Component.translatable("command.basenexus.admin.swarm_status",
                fQueued, fJobs, fClaimed, fBonusPct), false);
        return 1;
    }

    private static int sendPing(CommandContext<CommandSourceStack> ctx, String typeName, BlockPos pos) {
        CommandSourceStack src = ctx.getSource();
        ServerPlayer sp = src.getPlayer();
        if (sp == null) {
            src.sendFailure(Component.translatable("command.basenexus.error.player_required"));
            return 0;
        }
        TacticalPingHandler.PingType type = TacticalPingHandler.PingType.byName(typeName);
        TacticalPingHandler.TacticalPing ping = TacticalPingHandler.createPing(
                src.getLevel(), sp, type, pos, TacticalPingHandler.DEFAULT_DURATION_TICKS, null);
        if (ping == null) {
            src.sendFailure(Component.translatable("command.basenexus.ping.rate_limited"));
            return 0;
        }
        src.sendSuccess(() -> Component.translatable("command.basenexus.admin.ping_sent",
                Component.translatable(type.langKey), pos.toShortString()), false);
        return 1;
    }

    @Nullable
    private static BaseCoreBlockEntity findNearestCore(ServerLevel sl, BlockPos origin) {
        return BaseCoreRegistry.findNearestCore(sl, origin, 256.0D);
    }

    @Nullable
    private static InfectedCoreBlockEntity findNearestInfected(ServerLevel sl, BlockPos origin, double maxRadius) {
        InfectedCoreBlockEntity best = null;
        double bestSq = maxRadius * maxRadius;
        for (InfectedCoreBlockEntity ic : com.basenexus.block.InfectedCoreRegistry.getInfectedCores(sl)) {
            if (ic.isRemoved()) continue;
            double d = ic.getBlockPos().distSqr(origin);
            if (d <= bestSq) {
                bestSq = d;
                best = ic;
            }
        }
        return best;
    }
}
