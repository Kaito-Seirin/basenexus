package com.basenexus.command;

import com.basenexus.BaseNexusMod;
import com.basenexus.item.SeedZeroCaseItem;
import com.basenexus.prologue.PrologueEvents;
import com.basenexus.prologue.PrologueMeltdownDirector;
import com.basenexus.prologue.PrologueSavedData;
import com.basenexus.prologue.PrologueStructurePlacer;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

/**
 * Sector-01 Co-op Prologue command suite:
 *   /basenexus prologue start [seconds 300..600]
 *   /basenexus prologue ready
 *   /basenexus prologue skip
 *   /basenexus prologue status
 *   /basenexus prologue recover
 *   /basenexus prologue reset
 *
 * `ready`, `status`, and `recover` are permission 0 so offline/e4mc friends can use them directly!
 */
public final class PrologueCommand {
    private PrologueCommand() {}

    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(
                Commands.literal("basenexus")
                        .then(Commands.literal("prologue")
                                .then(Commands.literal("start")
                                        .requires(src -> src.hasPermission(2))
                                        .executes(ctx -> executeStart(ctx, 420))
                                        .then(Commands.argument("seconds", IntegerArgumentType.integer(300, 600))
                                                .executes(ctx -> executeStart(ctx, IntegerArgumentType.getInteger(ctx, "seconds")))))
                                .then(Commands.literal("ready")
                                        .executes(PrologueCommand::executeReady))
                                .then(Commands.literal("skip")
                                        .requires(src -> src.hasPermission(2))
                                        .executes(PrologueCommand::executeSkip))
                                .then(Commands.literal("status")
                                        .executes(PrologueCommand::executeStatus))
                                .then(Commands.literal("choice")
                                        .requires(src -> src.hasPermission(2))
                                        .executes(PrologueCommand::executeChoice))
                                .then(Commands.literal("transfer")
                                        .requires(src -> src.hasPermission(2))
                                        .executes(PrologueCommand::executeTransfer))
                                .then(Commands.literal("recover")
                                        .executes(PrologueCommand::executeRecover))
                                .then(Commands.literal("reset")
                                        .requires(src -> src.hasPermission(2))
                                        .executes(PrologueCommand::executeReset)))
        );
    }

    private static int executeStart(CommandContext<CommandSourceStack> ctx, int seconds) {
        CommandSourceStack src = ctx.getSource();
        ServerLevel sl = src.getLevel();
        ServerPlayer host = src.getPlayer();
        if (host == null) {
            src.sendFailure(Component.translatable("command.basenexus.prologue.player_only"));
            return 0;
        }
        PrologueEvents.beginPrologueRun(sl, host, seconds);
        src.sendSuccess(() -> Component.translatable("command.basenexus.prologue.started", seconds), true);
        return 1;
    }

    private static int executeReady(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        ServerPlayer sp = src.getPlayer();
        if (sp == null) {
            src.sendFailure(Component.translatable("command.basenexus.prologue.player_only"));
            return 0;
        }
        ServerLevel sl = src.getLevel();
        PrologueSavedData data = PrologueSavedData.get(sl);
        if (data.getState() != PrologueSavedData.State.LOBBY) {
            src.sendFailure(Component.translatable("command.basenexus.prologue.not_in_lobby"));
            return 0;
        }
        PrologueEvents.handleLobbyAction(sp, 0);
        return 1;
    }

    private static int executeSkip(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        ServerLevel sl = src.getLevel();
        PrologueSavedData data = PrologueSavedData.get(sl);
        switch (data.getState()) {
            case LOBBY -> PrologueEvents.startWakeupSequence(sl, data);
            case WAKEUP -> {
                data.setState(PrologueSavedData.State.BRIEFING);
                data.setBriefingTicks(0);
                PrologueMeltdownDirector.emitLobbySync(sl, data);
            }
            case BRIEFING -> PrologueMeltdownDirector.startMeltdown(sl, data);
            case MELTDOWN -> PrologueMeltdownDirector.skipToNextBeat(sl, data);
            default -> {
                src.sendFailure(Component.translatable("command.basenexus.prologue.not_active"));
                return 0;
            }
        }
        src.sendSuccess(() -> Component.translatable("command.basenexus.prologue.skipped", data.getState().name()), true);
        return 1;
    }

    private static int executeStatus(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        ServerLevel sl = src.getLevel();
        PrologueSavedData data = PrologueSavedData.get(sl);
        int remSec = data.getMeltdownTicksRemaining() / 20;
        int buildPct = Math.round(data.getBuildProgress() * 100.0F);
        src.sendSuccess(() -> Component.translatable("command.basenexus.prologue.status",
                data.getState().name(),
                data.getCheckpoint().name(),
                data.getReadyPlayers().size(),
                data.getParticipants().size(),
                remSec,
                buildPct,
                data.getDeconBoltsCutCount(),
                data.getDeconWeldBoltPositions().size(),
                data.isDeconHacked() ? "OK" : "LOCKED"), false);
        return 1;
    }

    private static int executeChoice(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        ServerPlayer sp = src.getPlayer();
        if (sp == null) {
            src.sendFailure(Component.translatable("command.basenexus.prologue.player_only"));
            return 0;
        }
        PrologueSavedData data = PrologueSavedData.get(src.getLevel());
        data.setStartChoicePending(true);
        PrologueMeltdownDirector.emitWorldStartChoice(src.getLevel(), sp);
        return 1;
    }

    private static int executeTransfer(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        ServerPlayer sp = src.getPlayer();
        if (sp == null) {
            src.sendFailure(Component.translatable("command.basenexus.prologue.player_only"));
            return 0;
        }
        PrologueEvents.onBaseCoreT0Placed(src.getLevel(), sp, sp.blockPosition());
        return 1;
    }

    private static int executeRecover(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        ServerPlayer sp = src.getPlayer();
        if (sp == null) {
            src.sendFailure(Component.translatable("command.basenexus.prologue.player_only"));
            return 0;
        }
        ServerLevel sl = src.getLevel();
        PrologueSavedData data = PrologueSavedData.get(sl);
        if (data.isActiveRun()) {
            PrologueEvents.ensureSeedZeroCase(sp, data);
            src.sendSuccess(() -> Component.translatable("command.basenexus.prologue.recovered_case"), false);
        } else {
            boolean hasCore = false;
            for (int i = 0; i < sp.getInventory().getContainerSize(); i++) {
                if (sp.getInventory().getItem(i).is(BaseNexusMod.BASE_CORE_ITEM.get())) {
                    hasCore = true;
                    break;
                }
            }
            if (!hasCore) {
                ItemStack core = new ItemStack(BaseNexusMod.BASE_CORE_ITEM.get());
                if (!sp.getInventory().add(core)) {
                    sp.drop(core, false);
                }
                data.markCoreT0Granted(sp.getUUID());
            } else {
                SeedZeroCaseItem.convertToBaseCore(sp, sl, data);
            }
            src.sendSuccess(() -> Component.translatable("command.basenexus.prologue.recovered_core"), false);
        }
        return 1;
    }

    private static int executeReset(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        ServerLevel sl = src.getLevel();
        PrologueSavedData data = PrologueSavedData.get(sl);
        PrologueEvents.clearTransientState();
        data.resetAll();
        PrologueMeltdownDirector.emitLobbySync(sl, data);
        src.sendSuccess(() -> Component.translatable("command.basenexus.prologue.reset"), true);
        return 1;
    }
}
