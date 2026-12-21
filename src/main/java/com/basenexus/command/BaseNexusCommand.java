package com.basenexus.command;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.ArkBeaconBlockEntity;
import com.basenexus.block.BaseCoreBlockEntity;
import com.basenexus.block.BaseCoreRegistry;
import com.basenexus.block.DroneBlackBoxBlockEntity;
import com.basenexus.block.InfectedCoreBlockEntity;
import com.basenexus.block.PowerRelayPoleBlockEntity;
import com.basenexus.block.SporeVivariumBlockEntity;
import com.basenexus.entity.NexusDroneEntity;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import javax.annotation.Nullable;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

/**
 * Admin debug and event-trigger command:
 * - /basenexus test <event>
 * - /basenexus status
 */
public final class BaseNexusCommand {
    private static final List<String> TEST_EVENTS = List.of(
            "blackout",
            "overheat",
            "vivarium_breach",
            "orbital_pod",
            "pole_overload",
            "infected_breach",
            "black_box",
            "ark_evac",
            "upgrade_finish",
            "self_destruct_abort"
    );

    private static final SuggestionProvider<CommandSourceStack> EVENT_SUGGESTIONS =
            (ctx, builder) -> SharedSuggestionProvider.suggest(TEST_EVENTS, builder);

    private BaseNexusCommand() {}

    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(
                Commands.literal("basenexus")
                        .requires(src -> src.hasPermission(2))
                        .then(Commands.literal("status")
                                .executes(BaseNexusCommand::executeStatus))
                        .then(Commands.literal("test")
                                .then(Commands.argument("event", StringArgumentType.word())
                                        .suggests(EVENT_SUGGESTIONS)
                                        .executes(BaseNexusCommand::executeTest)))
        );
    }

    private static int executeStatus(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        ServerLevel sl = src.getLevel();
        BlockPos origin = BlockPos.containing(src.getPosition());

        BaseCoreBlockEntity core = BaseCoreRegistry.findNearestCore(sl, origin, 256.0D);
        PowerRelayPoleBlockEntity pole = findNearestPole(sl, origin, 128.0D, false);
        SporeVivariumBlockEntity viv = findNearestBlockEntity(sl, origin, 6, SporeVivariumBlockEntity.class);

        src.sendSuccess(() -> Component.translatable("command.basenexus.status.header"), false);
        if (core != null) {
            BlockPos cp = core.getBlockPos();
            src.sendSuccess(() -> Component.literal(String.format(
                    "§b[Core @ %d,%d,%d] §fT%d | HP: %.0f/%.0f | Shield: %.0f/%.0f | FE: %d/%d | Heat: %.0f%% | Blackout: %s | Upgr: %ds | AbortCD: %ds",
                    cp.getX(), cp.getY(), cp.getZ(),
                    core.getTier(),
                    core.getCoreHp(), core.getMaxCoreHp(),
                    core.getShieldHp(), core.getMaxShieldHp(),
                    core.getEnergyStored(), core.getMaxEnergy(),
                    core.getOverheatProgress(),
                    core.isBlackoutActive() ? "ON" : "OFF",
                    (core.getUpgradeTicksRemaining() + 19) / 20,
                    (core.getPostAbortCooldownTicks() + 19) / 20
            )), false);
        } else {
            src.sendSuccess(() -> Component.translatable("command.basenexus.status.no_core"), false);
        }

        if (pole != null) {
            BlockPos pp = pole.getBlockPos();
            src.sendSuccess(() -> Component.literal(String.format(
                    "§e[Pole %s @ %d,%d,%d] §fFE: %d/%d | Overload: %d%% | TripCD: %ds",
                    pole.getTier().name(),
                    pp.getX(), pp.getY(), pp.getZ(),
                    pole.getEnergyStorage().getEnergyStored(),
                    pole.getEnergyStorage().getMaxEnergyStored(),
                    pole.getOverloadPct(),
                    (pole.getTrippedCooldownTicks() + 19) / 20
            )), false);
        } else {
            src.sendSuccess(() -> Component.translatable("command.basenexus.status.no_pole"), false);
        }

        if (viv != null) {
            BlockPos vp = viv.getBlockPos();
            src.sendSuccess(() -> Component.literal(String.format(
                    "§d[Vivarium @ %d,%d,%d] §fSpecimen: %s | Powered: %s",
                    vp.getX(), vp.getY(), vp.getZ(),
                    viv.hasSpecimen() ? "YES" : "EMPTY",
                    viv.isContainmentPowered() ? "YES" : "NO"
            )), false);
        } else {
            src.sendSuccess(() -> Component.translatable("command.basenexus.status.no_vivarium"), false);
        }
        return 1;
    }

    private static int executeTest(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        ServerLevel sl = src.getLevel();
        BlockPos origin = BlockPos.containing(src.getPosition());
        String ev = StringArgumentType.getString(ctx, "event").toLowerCase();

        switch (ev) {
            case "blackout" -> {
                BaseCoreBlockEntity core = BaseCoreRegistry.findNearestCore(sl, origin, 256.0D);
                if (core == null) {
                    src.sendFailure(Component.translatable("command.basenexus.error.no_core"));
                    return 0;
                }
                core.triggerBlackout(sl);
                src.sendSuccess(() -> Component.translatable("command.basenexus.test.ok", ev), true);
                return 1;
            }
            case "overheat" -> {
                BaseCoreBlockEntity core = BaseCoreRegistry.findNearestCore(sl, origin, 256.0D);
                if (core == null) {
                    src.sendFailure(Component.translatable("command.basenexus.error.no_core"));
                    return 0;
                }
                if (!setCoreFloatField(core, "overheatProgress", 85.0F)) {
                    src.sendFailure(Component.literal("Failed to set overheatProgress"));
                    return 0;
                }
                core.markDirtyAndSync();
                src.sendSuccess(() -> Component.translatable("command.basenexus.test.ok", ev), true);
                return 1;
            }
            case "vivarium_breach" -> {
                SporeVivariumBlockEntity viv = findNearestBlockEntity(sl, origin, 6, SporeVivariumBlockEntity.class);
                if (viv == null) {
                    src.sendFailure(Component.translatable("command.basenexus.error.no_vivarium"));
                    return 0;
                }
                try {
                    Method m = SporeVivariumBlockEntity.class.getDeclaredMethod("triggerContainmentBreach", ServerLevel.class);
                    m.setAccessible(true);
                    m.invoke(viv, sl);
                } catch (Exception ex) {
                    src.sendFailure(Component.literal("Vivarium breach error: " + ex.getMessage()));
                    return 0;
                }
                src.sendSuccess(() -> Component.translatable("command.basenexus.test.ok", ev), true);
                return 1;
            }
            case "orbital_pod" -> {
                BlockPos dropPos = findSurfaceDropPos(sl, origin, 4.0D, 9.0D);
                if (dropPos == null) {
                    src.sendFailure(Component.translatable("command.basenexus.error.no_space"));
                    return 0;
                }
                sl.setBlock(dropPos, BaseNexusMod.ORBITAL_SUPPLY_POD_BLOCK.get().defaultBlockState(), Block.UPDATE_ALL);
                sl.playSound(null, dropPos.above(16), SoundEvents.FIREWORK_ROCKET_LAUNCH, SoundSource.BLOCKS, 1.4F, 0.7F);
                sl.playSound(null, dropPos, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 1.4F, 0.85F);
                sl.playSound(null, dropPos, SoundEvents.ANVIL_LAND, SoundSource.BLOCKS, 1.2F, 0.65F);
                sl.sendParticles(ParticleTypes.EXPLOSION, dropPos.getX() + 0.5D, dropPos.getY() + 0.5D, dropPos.getZ() + 0.5D, 3, 0.3D, 0.3D, 0.3D, 0.02D);
                sl.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, dropPos.getX() + 0.5D, dropPos.getY() + 1.0D, dropPos.getZ() + 0.5D, 24, 0.7D, 1.2D, 0.7D, 0.04D);
                src.sendSuccess(() -> Component.translatable("command.basenexus.test.ok", ev), true);
                return 1;
            }
            case "pole_overload" -> {
                PowerRelayPoleBlockEntity pole = findNearestPole(sl, origin, 128.0D, true);
                if (pole == null) {
                    src.sendFailure(Component.translatable("command.basenexus.error.no_lvmv_pole"));
                    return 0;
                }
                pole.forceOverloadTrip(sl);
                src.sendSuccess(() -> Component.translatable("command.basenexus.test.ok", ev), true);
                return 1;
            }
            case "infected_breach" -> {
                InfectedCoreBlockEntity infected = findNearestBlockEntity(sl, origin, 6, InfectedCoreBlockEntity.class);
                if (infected == null) {
                    src.sendFailure(Component.translatable("command.basenexus.error.no_infected_core"));
                    return 0;
                }
                BlockPos icp = infected.getBlockPos();
                float angle = (float) Math.atan2(origin.getZ() - icp.getZ(), origin.getX() - icp.getX());
                infected.openBreach(sl, angle, InfectedCoreBlockEntity.BREACH_DURATION_TICKS);
                src.sendSuccess(() -> Component.translatable("command.basenexus.test.ok", ev), true);
                return 1;
            }
            case "black_box" -> {
                BlockPos dropPos = findSurfaceDropPos(sl, origin, 3.0D, 6.0D);
                if (dropPos == null) {
                    src.sendFailure(Component.translatable("command.basenexus.error.no_space"));
                    return 0;
                }
                sl.setBlock(dropPos, BaseNexusMod.DRONE_BLACK_BOX_BLOCK.get().defaultBlockState(), Block.UPDATE_ALL);
                if (sl.getBlockEntity(dropPos) instanceof DroneBlackBoxBlockEntity box) {
                    box.populateDefaultLoot(NexusDroneEntity.Role.SCOUT, sl.random);
                }
                sl.sendParticles(ParticleTypes.EXPLOSION, dropPos.getX() + 0.5D, dropPos.getY() + 0.5D, dropPos.getZ() + 0.5D, 2, 0.2D, 0.2D, 0.2D, 0.02D);
                src.sendSuccess(() -> Component.translatable("command.basenexus.test.ok", ev), true);
                return 1;
            }
            case "ark_evac" -> {
                ServerPlayer sp = src.getPlayer();
                if (sp == null) {
                    src.sendFailure(Component.translatable("command.basenexus.error.player_required"));
                    return 0;
                }
                ArkBeaconBlockEntity beacon = findNearestBlockEntity(sl, origin, 6, ArkBeaconBlockEntity.class);
                if (beacon == null) {
                    src.sendFailure(Component.translatable("command.basenexus.error.no_ark_beacon"));
                    return 0;
                }
                beacon.activateEvacuation(sp);
                src.sendSuccess(() -> Component.translatable("command.basenexus.test.ok", ev), true);
                return 1;
            }
            case "upgrade_finish" -> {
                BaseCoreBlockEntity core = BaseCoreRegistry.findNearestCore(sl, origin, 256.0D);
                if (core == null) {
                    src.sendFailure(Component.translatable("command.basenexus.error.no_core"));
                    return 0;
                }
                if (core.getUpgradeTicksRemaining() <= 0) {
                    src.sendFailure(Component.translatable("command.basenexus.error.no_upgrade"));
                    return 0;
                }
                if (!setCoreIntField(core, "upgradeTicksRemaining", 20)) {
                    src.sendFailure(Component.literal("Failed to set upgradeTicksRemaining"));
                    return 0;
                }
                core.markDirtyAndSync();
                src.sendSuccess(() -> Component.translatable("command.basenexus.test.ok", ev), true);
                return 1;
            }
            case "self_destruct_abort" -> {
                BaseCoreBlockEntity core = BaseCoreRegistry.findNearestCore(sl, origin, 256.0D);
                if (core == null) {
                    src.sendFailure(Component.translatable("command.basenexus.error.no_core"));
                    return 0;
                }
                core.applyPostAbortPenalties(sl, 0.5F);
                src.sendSuccess(() -> Component.translatable("command.basenexus.test.ok", ev), true);
                return 1;
            }
            default -> {
                src.sendFailure(Component.translatable("command.basenexus.error.unknown_event", ev));
                return 0;
            }
        }
    }

    private static boolean setCoreFloatField(BaseCoreBlockEntity core, String name, float value) {
        try {
            Field f = BaseCoreBlockEntity.class.getDeclaredField(name);
            f.setAccessible(true);
            f.setFloat(core, value);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private static boolean setCoreIntField(BaseCoreBlockEntity core, String name, int value) {
        try {
            Field f = BaseCoreBlockEntity.class.getDeclaredField(name);
            f.setAccessible(true);
            f.setInt(core, value);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    @Nullable
    private static PowerRelayPoleBlockEntity findNearestPole(ServerLevel sl, BlockPos origin, double maxRadius, boolean onlyLvMv) {
        PowerRelayPoleBlockEntity best = null;
        double bestSq = maxRadius * maxRadius;
        for (BlockPos pos : PowerRelayPoleBlockEntity.getAllPoles(sl)) {
            if (!sl.isLoaded(pos)) continue;
            if (sl.getBlockEntity(pos) instanceof PowerRelayPoleBlockEntity pole && !pole.isRemoved()) {
                if (onlyLvMv && pole.getTier() == com.basenexus.block.PoleTier.HV) continue;
                double d = origin.distSqr(pos);
                if (d <= bestSq) {
                    bestSq = d;
                    best = pole;
                }
            }
        }
        return best;
    }

    @Nullable
    private static <T extends BlockEntity> T findNearestBlockEntity(ServerLevel sl, BlockPos origin, int chunkRadius, Class<T> type) {
        int ocx = origin.getX() >> 4;
        int ocz = origin.getZ() >> 4;
        T best = null;
        double bestSq = Double.MAX_VALUE;
        for (int cx = ocx - chunkRadius; cx <= ocx + chunkRadius; cx++) {
            for (int cz = ocz - chunkRadius; cz <= ocz + chunkRadius; cz++) {
                if (!sl.hasChunk(cx, cz)) continue;
                LevelChunk chunk = sl.getChunk(cx, cz);
                for (BlockEntity be : chunk.getBlockEntities().values()) {
                    if (type.isInstance(be) && !be.isRemoved()) {
                        double d = origin.distSqr(be.getBlockPos());
                        if (d < bestSq) {
                            bestSq = d;
                            best = type.cast(be);
                        }
                    }
                }
            }
        }
        return best;
    }

    @Nullable
    private static BlockPos findSurfaceDropPos(ServerLevel sl, BlockPos origin, double minDist, double maxDist) {
        for (int attempt = 0; attempt < 12; attempt++) {
            double ang = sl.random.nextDouble() * Math.PI * 2.0D;
            double dist = minDist + sl.random.nextDouble() * (maxDist - minDist);
            int px = Mth.floor(origin.getX() + 0.5D + Math.cos(ang) * dist);
            int pz = Mth.floor(origin.getZ() + 0.5D + Math.sin(ang) * dist);
            int py = sl.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, px, pz);
            BlockPos pos = new BlockPos(px, py, pz);
            if (sl.isLoaded(pos) && sl.getBlockState(pos).canBeReplaced()) {
                return pos;
            }
        }
        return null;
    }
}
