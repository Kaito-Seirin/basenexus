package com.basenexus.network;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.BaseCoreBlock;
import com.basenexus.block.BaseCoreBlockEntity;
import com.basenexus.block.ControlTerminalBlockEntity;
import com.basenexus.block.DroneBuildQueue;
import com.basenexus.block.NexusDummyBlock;
import com.basenexus.block.ShieldGateBlock;
import com.basenexus.block.ShieldGateBlockEntity;
import com.basenexus.block.ShieldShapeHelper;
import com.basenexus.block.SensorRadarBlockEntity;
import com.basenexus.block.HoloTacticalTableBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

public final class NexusPackets {
    private static final double MAX_INTERACT_DIST_SQR = 144.0D;
    private static Consumer<TerminalSyncPayload> terminalSyncHandler = payload -> {};
    private static Consumer<DroneQueueSyncPayload> droneQueueSyncHandler = payload -> {};
    private static Consumer<SelfDestructVoicePayload> selfDestructVoiceHandler = payload -> {};
    private static Consumer<RtsMaterialStatusPayload> rtsMaterialStatusHandler = payload -> {};
    private static Consumer<ShieldBreachPayload> shieldBreachHandler = payload -> {};
    private static Consumer<RtsTurretCatalogSyncPayload> rtsTurretCatalogHandler = payload -> {};
    private static Consumer<PrototypeSyncPayload> prototypeSyncHandler = payload -> {};
    private static Consumer<OverwatchSyncPayload> overwatchSyncHandler = payload -> {};
    private static Consumer<WorldPingSyncPayload> worldPingHandler = payload -> {};
    private static Consumer<OpenHackingScreenPayload> openHackingScreenHandler = payload -> {};
    private static Consumer<PrologueSubtitlePayload> prologueSubtitleHandler = payload -> {};
    private static Consumer<PrologueEffectPayload> prologueEffectHandler = payload -> {};
    private static Consumer<PrologueLobbySyncPayload> prologueLobbySyncHandler = payload -> {};
    private static Consumer<CraterVaultSyncPayload> craterVaultSyncHandler = payload -> {};
    private static Consumer<PlayerAnimSyncPayload> playerAnimSyncHandler = payload -> {};
    private static Consumer<PrologueCallsignCuePayload> prologueCallsignCueHandler = payload -> {};
    private static Consumer<WorldStartChoiceSyncPayload> worldStartChoiceSyncHandler = payload -> {};
    private static Consumer<PrologueWaypointPayload> prologueWaypointHandler = payload -> {};
    private static Consumer<PrologueAvatarSyncPayload> prologueAvatarSyncHandler = payload -> {};
    private static Consumer<PdaDormantSyncPayload> pdaDormantSyncHandler = payload -> {};
    private static Consumer<DropPodCinematicPayload> dropPodCinematicHandler = payload -> {};

    private NexusPackets() {}

    public static void setTerminalSyncHandler(Consumer<TerminalSyncPayload> handler) {
        terminalSyncHandler = handler != null ? handler : payload -> {};
    }

    public static void setDroneQueueSyncHandler(Consumer<DroneQueueSyncPayload> handler) {
        droneQueueSyncHandler = handler != null ? handler : payload -> {};
    }

    public static void setSelfDestructVoiceHandler(Consumer<SelfDestructVoicePayload> handler) {
        selfDestructVoiceHandler = handler != null ? handler : payload -> {};
    }

    public static void setRtsMaterialStatusHandler(Consumer<RtsMaterialStatusPayload> handler) {
        rtsMaterialStatusHandler = handler != null ? handler : payload -> {};
    }

    public static void setShieldBreachHandler(Consumer<ShieldBreachPayload> handler) {
        shieldBreachHandler = handler != null ? handler : payload -> {};
    }

    public static void setRtsTurretCatalogHandler(Consumer<RtsTurretCatalogSyncPayload> handler) {
        rtsTurretCatalogHandler = handler != null ? handler : payload -> {};
    }

    public static void setPrototypeSyncHandler(Consumer<PrototypeSyncPayload> handler) {
        prototypeSyncHandler = handler != null ? handler : payload -> {};
    }

    public static void setOverwatchSyncHandler(Consumer<OverwatchSyncPayload> handler) {
        overwatchSyncHandler = handler != null ? handler : payload -> {};
    }

    public static void setWorldPingHandler(Consumer<WorldPingSyncPayload> handler) {
        worldPingHandler = handler != null ? handler : payload -> {};
    }

    public static void setOpenHackingScreenHandler(Consumer<OpenHackingScreenPayload> handler) {
        openHackingScreenHandler = handler != null ? handler : payload -> {};
    }

    public static void setPrologueSubtitleHandler(Consumer<PrologueSubtitlePayload> handler) {
        prologueSubtitleHandler = handler != null ? handler : payload -> {};
    }

    public static void setPrologueEffectHandler(Consumer<PrologueEffectPayload> handler) {
        prologueEffectHandler = handler != null ? handler : payload -> {};
    }

    public static void setPrologueLobbySyncHandler(Consumer<PrologueLobbySyncPayload> handler) {
        prologueLobbySyncHandler = handler != null ? handler : payload -> {};
    }

    public static void setCraterVaultSyncHandler(Consumer<CraterVaultSyncPayload> handler) {
        craterVaultSyncHandler = handler != null ? handler : payload -> {};
    }

    public static void setPlayerAnimSyncHandler(Consumer<PlayerAnimSyncPayload> handler) {
        playerAnimSyncHandler = handler != null ? handler : payload -> {};
    }

    public static void setPrologueCallsignCueHandler(Consumer<PrologueCallsignCuePayload> handler) {
        prologueCallsignCueHandler = handler != null ? handler : payload -> {};
    }

    public static void setWorldStartChoiceSyncHandler(Consumer<WorldStartChoiceSyncPayload> handler) {
        worldStartChoiceSyncHandler = handler != null ? handler : payload -> {};
    }

    public static void setPrologueWaypointHandler(Consumer<PrologueWaypointPayload> handler) {
        prologueWaypointHandler = handler != null ? handler : payload -> {};
    }

    public static void setPrologueAvatarSyncHandler(Consumer<PrologueAvatarSyncPayload> handler) {
        prologueAvatarSyncHandler = handler != null ? handler : payload -> {};
    }

    public static void setPdaDormantSyncHandler(Consumer<PdaDormantSyncPayload> handler) {
        pdaDormantSyncHandler = handler != null ? handler : payload -> {};
    }

    public static void setDropPodCinematicHandler(Consumer<DropPodCinematicPayload> handler) {
        dropPodCinematicHandler = handler != null ? handler : payload -> {};
    }

    public record AllyEntry(UUID uuid, String name) {
        public static final StreamCodec<FriendlyByteBuf, AllyEntry> STREAM_CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, AllyEntry::uuid,
                ByteBufCodecs.STRING_UTF8, AllyEntry::name,
                AllyEntry::new
        );
    }

    /**
     * kind: 0=open gate, 1=closed gate, 2=hostile mob, 3=Spore/Hordes bio-threat, 4=ally player
     */
    public record RadarBlip(int dx, int dz, int kind) {
        public static final StreamCodec<FriendlyByteBuf, RadarBlip> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, RadarBlip::dx,
                ByteBufCodecs.VAR_INT, RadarBlip::dz,
                ByteBufCodecs.VAR_INT, RadarBlip::kind,
                RadarBlip::new
        );
    }

    public record GateConfigPayload(BlockPos pos, int actionId, int value) implements CustomPacketPayload {
        public static final Type<GateConfigPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "gate_config"));

        public static final StreamCodec<FriendlyByteBuf, GateConfigPayload> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, GateConfigPayload::pos,
                ByteBufCodecs.VAR_INT, GateConfigPayload::actionId,
                ByteBufCodecs.VAR_INT, GateConfigPayload::value,
                GateConfigPayload::new
        );

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record TerminalActionPayload(BlockPos corePos, int actionId) implements CustomPacketPayload {
        public static final Type<TerminalActionPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "terminal_action"));

        public static final StreamCodec<FriendlyByteBuf, TerminalActionPayload> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, TerminalActionPayload::corePos,
                ByteBufCodecs.VAR_INT, TerminalActionPayload::actionId,
                TerminalActionPayload::new
        );

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record TerminalAllyPayload(BlockPos corePos, UUID targetId, boolean add) implements CustomPacketPayload {
        public static final Type<TerminalAllyPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "terminal_ally"));

        public static final StreamCodec<FriendlyByteBuf, TerminalAllyPayload> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, TerminalAllyPayload::corePos,
                UUIDUtil.STREAM_CODEC, TerminalAllyPayload::targetId,
                ByteBufCodecs.BOOL, TerminalAllyPayload::add,
                TerminalAllyPayload::new
        );

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record TerminalSyncPayload(BlockPos corePos, List<AllyEntry> allies, List<AllyEntry> candidates, List<RadarBlip> blips) implements CustomPacketPayload {
        public static final Type<TerminalSyncPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "terminal_sync"));

        public static final StreamCodec<FriendlyByteBuf, TerminalSyncPayload> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, TerminalSyncPayload::corePos,
                AllyEntry.STREAM_CODEC.apply(ByteBufCodecs.collection(ArrayList::new)), TerminalSyncPayload::allies,
                AllyEntry.STREAM_CODEC.apply(ByteBufCodecs.collection(ArrayList::new)), TerminalSyncPayload::candidates,
                RadarBlip.STREAM_CODEC.apply(ByteBufCodecs.collection(ArrayList::new)), TerminalSyncPayload::blips,
                TerminalSyncPayload::new
        );

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        PayloadRegistrar registrar = event.registrar("1");
        registrar.playToServer(GateConfigPayload.TYPE, GateConfigPayload.STREAM_CODEC, NexusPackets::handleGateConfig);
        registrar.playToServer(TerminalActionPayload.TYPE, TerminalActionPayload.STREAM_CODEC, NexusPackets::handleTerminalAction);
        registrar.playToServer(TerminalAllyPayload.TYPE, TerminalAllyPayload.STREAM_CODEC, NexusPackets::handleTerminalAlly);
        registrar.playToServer(RadarActionPayload.TYPE, RadarActionPayload.STREAM_CODEC, NexusPackets::handleRadarAction);
        registrar.playToServer(TacticalActionPayload.TYPE, TacticalActionPayload.STREAM_CODEC, NexusPackets::handleTacticalAction);
        registrar.playToServer(RtsBuildCommandPayload.TYPE, RtsBuildCommandPayload.STREAM_CODEC, NexusPackets::handleRtsBuildCommand);
        registrar.playToServer(RtsBuildBatchPayload.TYPE, RtsBuildBatchPayload.STREAM_CODEC, NexusPackets::handleRtsBuildBatch);
        registrar.playToServer(RtsBlueprintBuildPayload.TYPE, RtsBlueprintBuildPayload.STREAM_CODEC, NexusPackets::handleRtsBlueprintBuild);
        registrar.playToServer(RtsMaterialCheckPayload.TYPE, RtsMaterialCheckPayload.STREAM_CODEC, NexusPackets::handleRtsMaterialCheck);
        registrar.playToServer(RtsQueueActionPayload.TYPE, RtsQueueActionPayload.STREAM_CODEC, NexusPackets::handleRtsQueueAction);
        registrar.playToServer(CoolingUnitActionPayload.TYPE, CoolingUnitActionPayload.STREAM_CODEC, NexusPackets::handleCoolingUnitAction);
        registrar.playToServer(RtsTurretCatalogRequestPayload.TYPE, RtsTurretCatalogRequestPayload.STREAM_CODEC, NexusPackets::handleRtsTurretCatalogRequest);
        registrar.playToServer(RtsPlaceTurretPayload.TYPE, RtsPlaceTurretPayload.STREAM_CODEC, NexusPackets::handleRtsPlaceTurret);
        registrar.playToServer(PrototypeCraftPayload.TYPE, PrototypeCraftPayload.STREAM_CODEC, NexusPackets::handlePrototypeCraft);
        registrar.playToServer(PrototypeFailPayload.TYPE, PrototypeFailPayload.STREAM_CODEC, NexusPackets::handlePrototypeFail);
        registrar.playToClient(TerminalSyncPayload.TYPE, TerminalSyncPayload.STREAM_CODEC, NexusPackets::handleTerminalSync);
        registrar.playToClient(DroneQueueSyncPayload.TYPE, DroneQueueSyncPayload.STREAM_CODEC, NexusPackets::handleDroneQueueSync);
        registrar.playToClient(SelfDestructVoicePayload.TYPE, SelfDestructVoicePayload.STREAM_CODEC, NexusPackets::handleSelfDestructVoice);
        registrar.playToClient(RtsMaterialStatusPayload.TYPE, RtsMaterialStatusPayload.STREAM_CODEC, NexusPackets::handleRtsMaterialStatus);
        registrar.playToClient(ShieldBreachPayload.TYPE, ShieldBreachPayload.STREAM_CODEC, NexusPackets::handleShieldBreach);
        registrar.playToClient(RtsTurretCatalogSyncPayload.TYPE, RtsTurretCatalogSyncPayload.STREAM_CODEC, NexusPackets::handleRtsTurretCatalogSync);
        registrar.playToClient(PrototypeSyncPayload.TYPE, PrototypeSyncPayload.STREAM_CODEC, NexusPackets::handlePrototypeSync);
        registrar.playToServer(OverwatchControlPayload.TYPE, OverwatchControlPayload.STREAM_CODEC, NexusPackets::handleOverwatchControl);
        registrar.playToServer(OverwatchActionPayload.TYPE, OverwatchActionPayload.STREAM_CODEC, NexusPackets::handleOverwatchAction);
        registrar.playToClient(OverwatchSyncPayload.TYPE, OverwatchSyncPayload.STREAM_CODEC, NexusPackets::handleOverwatchSync);
        registrar.playToClient(WorldPingSyncPayload.TYPE, WorldPingSyncPayload.STREAM_CODEC, NexusPackets::handleWorldPingSync);
        registrar.playToServer(TacticalPingPayload.TYPE, TacticalPingPayload.STREAM_CODEC, NexusPackets::handleTacticalPing);
        registrar.playToClient(OpenHackingScreenPayload.TYPE, OpenHackingScreenPayload.STREAM_CODEC, NexusPackets::handleOpenHackingScreen);
        registrar.playToServer(InfectedHackCompletePayload.TYPE, InfectedHackCompletePayload.STREAM_CODEC, NexusPackets::handleInfectedHackComplete);
        registrar.playToClient(PrologueSubtitlePayload.TYPE, PrologueSubtitlePayload.STREAM_CODEC, NexusPackets::handlePrologueSubtitle);
        registrar.playToClient(PrologueEffectPayload.TYPE, PrologueEffectPayload.STREAM_CODEC, NexusPackets::handlePrologueEffect);
        registrar.playToClient(PrologueLobbySyncPayload.TYPE, PrologueLobbySyncPayload.STREAM_CODEC, NexusPackets::handlePrologueLobbySync);
        registrar.playToClient(CraterVaultSyncPayload.TYPE, CraterVaultSyncPayload.STREAM_CODEC, NexusPackets::handleCraterVaultSync);
        registrar.playToClient(PlayerAnimSyncPayload.TYPE, PlayerAnimSyncPayload.STREAM_CODEC, NexusPackets::handlePlayerAnimSync);
        registrar.playToServer(PrologueLobbyActionPayload.TYPE, PrologueLobbyActionPayload.STREAM_CODEC, NexusPackets::handlePrologueLobbyAction);
        registrar.playToClient(PrologueCallsignCuePayload.TYPE, PrologueCallsignCuePayload.STREAM_CODEC, NexusPackets::handlePrologueCallsignCue);
        registrar.playToClient(WorldStartChoiceSyncPayload.TYPE, WorldStartChoiceSyncPayload.STREAM_CODEC, NexusPackets::handleWorldStartChoiceSync);
        registrar.playToClient(PrologueWaypointPayload.TYPE, PrologueWaypointPayload.STREAM_CODEC, NexusPackets::handlePrologueWaypoint);
        registrar.playToClient(PrologueAvatarSyncPayload.TYPE, PrologueAvatarSyncPayload.STREAM_CODEC, NexusPackets::handlePrologueAvatarSync);
        registrar.playToClient(PdaDormantSyncPayload.TYPE, PdaDormantSyncPayload.STREAM_CODEC, NexusPackets::handlePdaDormantSync);
        registrar.playToClient(DropPodCinematicPayload.TYPE, DropPodCinematicPayload.STREAM_CODEC, NexusPackets::handleDropPodCinematic);
        registrar.playToServer(WorldStartChoiceActionPayload.TYPE, WorldStartChoiceActionPayload.STREAM_CODEC, NexusPackets::handleWorldStartChoiceAction);
    }

    private static void handleGateConfig(GateConfigPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer sp && sp.level().isLoaded(payload.pos())) {
                if (sp.blockPosition().distSqr(payload.pos()) > MAX_INTERACT_DIST_SQR) return;
                if (sp.level().getBlockEntity(payload.pos()) instanceof ShieldGateBlockEntity gate) {
                    gate.handleConfigAction(sp, payload.actionId(), payload.value());
                }
            }
        });
    }

    private static void handleTerminalAction(TerminalActionPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer sp && sp.level().isLoaded(payload.corePos())) {
                if (sp.level().getBlockEntity(payload.corePos()) instanceof BaseCoreBlockEntity core) {
                    if (!core.isOwnerOrAlly(sp.getUUID()) && !sp.isCreative()) return;
                    ControlTerminalBlockEntity.handleCoreAction(sp, core, payload.actionId());
                }
            }
        });
    }

    private static void handleTerminalAlly(TerminalAllyPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer sp && sp.level().isLoaded(payload.corePos())) {
                if (sp.level().getBlockEntity(payload.corePos()) instanceof BaseCoreBlockEntity core) {
                    if (!core.isOwnerOrAlly(sp.getUUID()) && !sp.isCreative()) return;
                    if (payload.add()) {
                        core.addAlly(payload.targetId());
                    } else {
                        core.removeAlly(payload.targetId());
                    }
                    core.sendTerminalSync(sp);
                }
            }
        });
    }

    private static void handleTerminalSync(TerminalSyncPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> terminalSyncHandler.accept(payload));
    }

    public record RadarActionPayload(BlockPos pos, int actionId) implements CustomPacketPayload {
        public static final Type<RadarActionPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "radar_action"));

        public static final StreamCodec<FriendlyByteBuf, RadarActionPayload> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, RadarActionPayload::pos,
                ByteBufCodecs.VAR_INT, RadarActionPayload::actionId,
                RadarActionPayload::new
        );

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record TacticalActionPayload(BlockPos pos, int actionId) implements CustomPacketPayload {
        public static final Type<TacticalActionPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "tactical_action"));

        public static final StreamCodec<FriendlyByteBuf, TacticalActionPayload> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, TacticalActionPayload::pos,
                ByteBufCodecs.VAR_INT, TacticalActionPayload::actionId,
                TacticalActionPayload::new
        );

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    private static void handleRadarAction(RadarActionPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer sp && sp.level().isLoaded(payload.pos())) {
                if (sp.blockPosition().distSqr(payload.pos()) > MAX_INTERACT_DIST_SQR) return;
                if (sp.level().getBlockEntity(payload.pos()) instanceof SensorRadarBlockEntity radar) {
                    BaseCoreBlockEntity core = radar.findLinkedCore();
                    if (core != null && !core.isOwnerOrAlly(sp.getUUID()) && !sp.isCreative()) return;
                    radar.handleRadarAction(sp, payload.actionId());
                }
            }
        });
    }

    private static void handleTacticalAction(TacticalActionPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer sp && sp.level().isLoaded(payload.pos())) {
                if (sp.blockPosition().distSqr(payload.pos()) > MAX_INTERACT_DIST_SQR) return;
                if (sp.level().getBlockEntity(payload.pos()) instanceof HoloTacticalTableBlockEntity table) {
                    BaseCoreBlockEntity core = table.findLinkedCore();
                    if (core != null && !core.isOwnerOrAlly(sp.getUUID()) && !sp.isCreative()) return;
                    table.handleTacticalAction(sp, payload.actionId());
                }
            }
        });
    }

    public record RtsBuildCommandPayload(BlockPos corePos, BlockPos targetPos, ResourceLocation blockId) implements CustomPacketPayload {
        public static final Type<RtsBuildCommandPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "rts_build_command"));

        public static final StreamCodec<FriendlyByteBuf, RtsBuildCommandPayload> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, RtsBuildCommandPayload::corePos,
                BlockPos.STREAM_CODEC, RtsBuildCommandPayload::targetPos,
                ResourceLocation.STREAM_CODEC, RtsBuildCommandPayload::blockId,
                RtsBuildCommandPayload::new
        );

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    private static void handleRtsBuildCommand(RtsBuildCommandPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer sp
                    && sp.level().isLoaded(payload.corePos())
                    && sp.level().isLoaded(payload.targetPos())) {
                if (sp.level().getBlockEntity(payload.corePos()) instanceof BaseCoreBlockEntity core) {
                    if (!core.isOwnerOrAlly(sp.getUUID()) && !sp.isCreative()) return;
                    double maxR = core.getShieldRadius() + 8.0D;
                    if (payload.targetPos().distSqr(payload.corePos()) > maxR * maxR) {
                        sp.displayClientMessage(Component.translatable("message.basenexus.rts.out_of_range"), true);
                        return;
                    }
                    BuiltInRegistries.BLOCK.getOptional(payload.blockId()).ifPresent(block -> {
                        if (isForbiddenRtsBlock(block)) {
                            sp.displayClientMessage(Component.translatable("message.basenexus.rts.forbidden_block"), true);
                            return;
                        }
                        BlockPos target = payload.targetPos();
                        if (isNearCoreModule(block) && !isInNearCoreZone(core, target)) {
                            sp.displayClientMessage(Component.translatable("message.basenexus.rts.near_core_only"), true);
                            return;
                        }
                        BlockState placeState = block.defaultBlockState();
                        if (block instanceof ShieldGateBlock && !core.isInoperable() && core.isShieldActive()) {
                            Vec3 ref = Vec3.atCenterOf(target);
                            if (ShieldShapeHelper.distanceToBoundary(core, ref) <= 14.0D) {
                                target = ShieldShapeHelper.snapBlockToBoundary(core, ref);
                                Direction facing = ShieldShapeHelper.outwardHorizontalFacing(core, Vec3.atCenterOf(target));
                                placeState = placeState.setValue(ShieldGateBlock.FACING, facing);
                            }
                        }
                        core.getDroneBuildQueue().enqueue(target, placeState, DroneBuildQueue.DEFAULT_BUILD_TICKS);
                        core.setChanged();
                        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(sp,
                                new DroneQueueSyncPayload(payload.corePos(), core.getDroneBuildQueue().getQueuedPositions()));
                        sp.displayClientMessage(Component.translatable("message.basenexus.rts.queued_one", core.getDroneBuildQueue().size()), true);
                    });
                }
            }
        });
    }

    public record RtsBuildBatchPayload(BlockPos corePos, List<BlockPos> positions, ResourceLocation blockId) implements CustomPacketPayload {
        public static final Type<RtsBuildBatchPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "rts_build_batch"));

        public static final StreamCodec<FriendlyByteBuf, RtsBuildBatchPayload> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, RtsBuildBatchPayload::corePos,
                BlockPos.STREAM_CODEC.apply(ByteBufCodecs.collection(ArrayList::new)), RtsBuildBatchPayload::positions,
                ResourceLocation.STREAM_CODEC, RtsBuildBatchPayload::blockId,
                RtsBuildBatchPayload::new
        );

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record RtsQueueActionPayload(BlockPos corePos, int actionId) implements CustomPacketPayload {
        public static final Type<RtsQueueActionPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "rts_queue_action"));

        public static final StreamCodec<FriendlyByteBuf, RtsQueueActionPayload> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, RtsQueueActionPayload::corePos,
                ByteBufCodecs.VAR_INT, RtsQueueActionPayload::actionId,
                RtsQueueActionPayload::new
        );

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record DroneQueueSyncPayload(BlockPos corePos, List<BlockPos> queuedPositions) implements CustomPacketPayload {
        public static final Type<DroneQueueSyncPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "drone_queue_sync"));

        public static final StreamCodec<FriendlyByteBuf, DroneQueueSyncPayload> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, DroneQueueSyncPayload::corePos,
                BlockPos.STREAM_CODEC.apply(ByteBufCodecs.collection(ArrayList::new)), DroneQueueSyncPayload::queuedPositions,
                DroneQueueSyncPayload::new
        );

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record SelfDestructVoicePayload(BlockPos corePos, String langKey) implements CustomPacketPayload {
        public static final Type<SelfDestructVoicePayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "sd_voice"));

        public static final StreamCodec<FriendlyByteBuf, SelfDestructVoicePayload> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, SelfDestructVoicePayload::corePos,
                ByteBufCodecs.STRING_UTF8, SelfDestructVoicePayload::langKey,
                SelfDestructVoicePayload::new
        );

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    private static void handleSelfDestructVoice(SelfDestructVoicePayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> selfDestructVoiceHandler.accept(payload));
    }

    public record RtsBlueprintBuildPayload(BlockPos corePos, BlockPos origin, int blueprintId, int rot,
                                           int presetIdx, int cableRouteMode, boolean upgradeInPlace) implements CustomPacketPayload {
        public static final Type<RtsBlueprintBuildPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "rts_blueprint_build"));

        public static final StreamCodec<FriendlyByteBuf, RtsBlueprintBuildPayload> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeBlockPos(p.corePos());
                    buf.writeBlockPos(p.origin());
                    buf.writeVarInt(p.blueprintId());
                    buf.writeVarInt(p.rot());
                    buf.writeVarInt(p.presetIdx());
                    buf.writeVarInt(p.cableRouteMode());
                    buf.writeBoolean(p.upgradeInPlace());
                },
                buf -> new RtsBlueprintBuildPayload(
                        buf.readBlockPos(),
                        buf.readBlockPos(),
                        buf.readVarInt(),
                        buf.readVarInt(),
                        buf.readVarInt(),
                        buf.readVarInt(),
                        buf.readBoolean()
                )
        );

        @Override
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record RtsMaterialCheckPayload(BlockPos corePos, int blueprintId, int presetIdx) implements CustomPacketPayload {
        public static final Type<RtsMaterialCheckPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "rts_mat_check"));

        public static final StreamCodec<FriendlyByteBuf, RtsMaterialCheckPayload> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, RtsMaterialCheckPayload::corePos,
                ByteBufCodecs.VAR_INT, RtsMaterialCheckPayload::blueprintId,
                ByteBufCodecs.VAR_INT, RtsMaterialCheckPayload::presetIdx,
                RtsMaterialCheckPayload::new
        );

        @Override
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record RtsMaterialStatusPayload(int haveWall, int needWall, int totalNeed) implements CustomPacketPayload {
        public static final Type<RtsMaterialStatusPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "rts_mat_status"));

        public static final StreamCodec<FriendlyByteBuf, RtsMaterialStatusPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, RtsMaterialStatusPayload::haveWall,
                ByteBufCodecs.VAR_INT, RtsMaterialStatusPayload::needWall,
                ByteBufCodecs.VAR_INT, RtsMaterialStatusPayload::totalNeed,
                RtsMaterialStatusPayload::new
        );

        @Override
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    private static void handleRtsMaterialStatus(RtsMaterialStatusPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> rtsMaterialStatusHandler.accept(payload));
    }

    private static void handleRtsMaterialCheck(RtsMaterialCheckPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer sp) || !(sp.level() instanceof net.minecraft.server.level.ServerLevel sl)) return;
            if (!sl.isLoaded(payload.corePos())) return;
            if (!(sl.getBlockEntity(payload.corePos()) instanceof BaseCoreBlockEntity core)) return;
            var preset = com.basenexus.block.RtsBlueprints.MaterialPreset.byIdx(payload.presetIdx());
            var entries = com.basenexus.block.RtsBlueprints.build(payload.blueprintId(), BlockPos.ZERO, 0, preset);
            int needWall = 0;
            java.util.Set<net.minecraft.world.item.Item> structItems = new java.util.HashSet<>();
            for (var e : entries) {
                if (e.structural()) {
                    needWall++;
                    net.minecraft.world.item.Item it = e.block().asItem();
                    if (it != net.minecraft.world.item.Items.AIR) structItems.add(it);
                }
            }
            int haveWall = sp.isCreative() ? 9999 : 0;
            if (!sp.isCreative()) {
                double depotR = core.getShieldRadius() + 24.0D;
                for (net.minecraft.world.item.Item it : structItems) {
                    haveWall += com.basenexus.block.SupplyDepotBlockEntity.countItemAcrossDepots(sl, payload.corePos(), depotR, it);
                }
                for (int i = 0; i < sp.getInventory().getContainerSize(); i++) {
                    var st = sp.getInventory().getItem(i);
                    if (!st.isEmpty() && structItems.contains(st.getItem())) haveWall += st.getCount();
                }
            }
            net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(sp,
                    new RtsMaterialStatusPayload(haveWall, needWall, entries.size()));
        });
    }

    private static void handleRtsBlueprintBuild(RtsBlueprintBuildPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer sp) || !(sp.level() instanceof net.minecraft.server.level.ServerLevel sl)) return;
            if (!sl.isLoaded(payload.corePos())) return;
            if (!(sl.getBlockEntity(payload.corePos()) instanceof BaseCoreBlockEntity core)) return;
            if (!core.isOwnerOrAlly(sp.getUUID()) && !sp.isCreative()) return;
            if (core.isInoperable()) {
                sp.displayClientMessage(Component.translatable("message.basenexus.rts.core_inop"), true);
                return;
            }
            var preset = com.basenexus.block.RtsBlueprints.MaterialPreset.byIdx(payload.presetIdx());
            var def = com.basenexus.block.RtsBlueprints.byId(payload.blueprintId());
            var entries = com.basenexus.block.RtsBlueprints.build(payload.blueprintId(), payload.origin(), payload.rot(), preset);
            double maxR = core.getShieldRadius() + 10.0D;
            double maxRSq = maxR * maxR;
            var structMgr = com.basenexus.block.BaseStructureManager.get(sl);
            for (var entry : entries) {
                BlockPos checkPos = entry.pos();
                Block blk = entry.block();
                if (isForbiddenRtsBlock(blk)) continue;
                if (blk instanceof ShieldGateBlock && core.isShieldActive()) {
                    Vec3 ref = Vec3.atCenterOf(checkPos);
                    if (ShieldShapeHelper.distanceToBoundary(core, ref) <= 14.0D) {
                        checkPos = ShieldShapeHelper.snapBlockToBoundary(core, ref);
                    }
                }
                if (!sl.isLoaded(checkPos)) continue;
                if ((!payload.upgradeInPlace() && structMgr.findAt(checkPos) != null)
                        || isNonReplaceableNexusBlock(sl, checkPos)) {
                    sp.displayClientMessage(Component.translatable("message.basenexus.rts.overlap"), true);
                    return;
                }
            }
            int added = 0;
            List<BlockPos> structBlocks = new ArrayList<>();
            java.util.UUID bpJobId = DroneBuildQueue.newJobId();
            net.minecraft.world.phys.AABB bpBounds = DroneBuildQueue.computeBounds(entries);
            for (var entry : entries) {
                BlockPos bp = entry.pos();
                Block blk = entry.block();
                if (isForbiddenRtsBlock(blk)) continue;
                BlockState st = entry.state();
                if (blk instanceof ShieldGateBlock && core.isShieldActive()) {
                    Vec3 ref = Vec3.atCenterOf(bp);
                    if (ShieldShapeHelper.distanceToBoundary(core, ref) <= 14.0D) {
                        bp = ShieldShapeHelper.snapBlockToBoundary(core, ref);
                        st = st.setValue(ShieldGateBlock.FACING, ShieldShapeHelper.outwardHorizontalFacing(core, Vec3.atCenterOf(bp)));
                    }
                }
                if (!sl.isLoaded(bp) || bp.distSqr(payload.corePos()) > maxRSq) continue;
                boolean canReplace = payload.upgradeInPlace() && entry.structural();
                if (!canReplace && !sl.getBlockState(bp).canBeReplaced()
                        && !(sl.getBlockState(bp).getBlock() instanceof com.basenexus.block.ConstructionScaffoldBlock)) continue;
                if (core.getDroneBuildQueue().enqueueWithScaffold(sl, bp, st, DroneBuildQueue.DEFAULT_BUILD_TICKS, canReplace, bpJobId, bpBounds)) {
                    added++;
                    structBlocks.add(bp.immutable());
                }
            }
            // Register persistent ConstructedStructure with real HP & destructibility!
            if (!structBlocks.isEmpty()) {
                com.basenexus.block.BaseStructureManager.get(sl).registerStructure(
                        def.id(), def.label(), payload.origin(), payload.corePos(),
                        payload.presetIdx(), preset.maxHp, structBlocks);
            }
            // Auto-route physical underground cables, surface cables, or overhead poles for powered structures (NO Bluetooth!)
            int cableCount = 0;
            if (def.needsPower()) {
                int routeMode = payload.cableRouteMode();
                boolean creative = sp.isCreative();
                if (routeMode == 0) {
                    BlockPos startNode = com.basenexus.block.AutoCableRouter.findNearestConnectedNode(sl, core.getBlockPos(), payload.origin());
                    routeMode = com.basenexus.block.AutoCableRouter.chooseSmartMode(sl, startNode, core.getBlockPos(), payload.origin(), creative);
                }
                if (routeMode > 0) {
                    cableCount = com.basenexus.block.AutoCableRouter.routePowerLine(sl, core, payload.origin(), routeMode, creative);
                }
            }
            core.setChanged();
            net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(sp,
                    new DroneQueueSyncPayload(payload.corePos(), core.getDroneBuildQueue().getQueuedPositions()));
            Component cableNote = cableCount > 0 ? Component.translatable("message.basenexus.rts.cable_note", cableCount) : Component.empty();
            sp.displayClientMessage(added > 0
                    ? Component.translatable("message.basenexus.rts.bp_queued", def.displayName(), preset.displayName(), Math.round(preset.maxHp), added, cableNote)
                    : Component.translatable("message.basenexus.rts.bp_no_space", def.displayName()), true);
        });
    }

    private static boolean isNonReplaceableNexusBlock(net.minecraft.server.level.ServerLevel sl, BlockPos bp) {
        BlockState st = sl.getBlockState(bp);
        if (st.canBeReplaced() || st.getBlock() instanceof com.basenexus.block.ConstructionScaffoldBlock) return false;
        ResourceLocation key = BuiltInRegistries.BLOCK.getKey(st.getBlock());
        return BaseNexusMod.MOD_ID.equals(key.getNamespace())
                || sl.getBlockEntity(bp) instanceof com.basenexus.block.NexusDummyBlockEntity
                || sl.getBlockEntity(bp) instanceof com.basenexus.block.IMultiblockMaster;
    }

    private static boolean isForbiddenRtsBlock(Block block) {
        return block instanceof BaseCoreBlock
                || block instanceof NexusDummyBlock
                || block == Blocks.BEDROCK
                || block == Blocks.BARRIER
                || block == Blocks.COMMAND_BLOCK
                || block == Blocks.CHAIN_COMMAND_BLOCK
                || block == Blocks.REPEATING_COMMAND_BLOCK;
    }

    private static boolean isNearCoreModule(Block block) {
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(block);
        return BaseNexusMod.MOD_ID.equals(id.getNamespace()) && "core_cooling_unit".equals(id.getPath());
    }

    private static boolean isInNearCoreZone(BaseCoreBlockEntity core, BlockPos pos) {
        int tier = core.getTier();
        int edgeHalf = tier == 0 ? 0 : (tier >= 5 ? 2 : 1);
        int maxDist = edgeHalf + 3;
        BlockPos cp = core.getBlockPos();
        return Math.abs(pos.getX() - cp.getX()) <= maxDist
                && Math.abs(pos.getZ() - cp.getZ()) <= maxDist
                && Math.abs(pos.getY() - cp.getY()) <= 4;
    }

    private static boolean isNexusDeviceBlock(Block block) {
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(block);
        return BaseNexusMod.MOD_ID.equals(id.getNamespace())
                && block != BaseNexusMod.ENERGY_FLOOR_PLATE_BLOCK.get()
                && block != BaseNexusMod.ENERGY_CABLE_BLOCK.get();
    }

    private static void handleRtsBuildBatch(RtsBuildBatchPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer sp)) return;
            if (!sp.level().isLoaded(payload.corePos())) return;
            if (!(sp.level().getBlockEntity(payload.corePos()) instanceof BaseCoreBlockEntity core)) return;
            if (!core.isOwnerOrAlly(sp.getUUID()) && !sp.isCreative()) return;
            if (core.isInoperable()) {
                sp.displayClientMessage(Component.translatable("message.basenexus.rts.core_inop_build"), true);
                return;
            }
            var optBlock = BuiltInRegistries.BLOCK.getOptional(payload.blockId());
            if (optBlock.isEmpty()) return;
            Block block = optBlock.get();
            if (isForbiddenRtsBlock(block)) {
                sp.displayClientMessage(Component.translatable("message.basenexus.rts.forbidden_block"), true);
                return;
            }
            int limit = Math.min(isNexusDeviceBlock(block) ? 1 : 128, payload.positions().size());
            double maxR = core.getShieldRadius() + 8.0D;
            double maxRSq = maxR * maxR;
            int added = 0;
            int skippedRange = 0;
            boolean snappedGate = false;
            for (int i = 0; i < limit; i++) {
                BlockPos bp = payload.positions().get(i);
                BlockState placeState = block.defaultBlockState();
                if (block instanceof ShieldGateBlock && core.isShieldActive()) {
                    Vec3 ref = Vec3.atCenterOf(bp);
                    if (ShieldShapeHelper.distanceToBoundary(core, ref) <= 14.0D) {
                        bp = ShieldShapeHelper.snapBlockToBoundary(core, ref);
                        Direction facing = ShieldShapeHelper.outwardHorizontalFacing(core, Vec3.atCenterOf(bp));
                        placeState = placeState.setValue(ShieldGateBlock.FACING, facing);
                        snappedGate = true;
                    }
                }
                if (!sp.level().isLoaded(bp)) continue;
                if (isNearCoreModule(block) && !isInNearCoreZone(core, bp)) {
                    skippedRange++;
                    continue;
                }
                if (bp.distSqr(payload.corePos()) > maxRSq) {
                    skippedRange++;
                    continue;
                }
                if (!sp.level().getBlockState(bp).canBeReplaced()) continue;
                if (core.getDroneBuildQueue().enqueue(bp, placeState, DroneBuildQueue.DEFAULT_BUILD_TICKS)) {
                    added++;
                }
            }
            core.setChanged();
            net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(sp,
                    new DroneQueueSyncPayload(payload.corePos(), core.getDroneBuildQueue().getQueuedPositions()));
            if (added > 0) {
                if (snappedGate) {
                    sp.displayClientMessage(Component.translatable("message.basenexus.rts.gate_queued"), true);
                } else {
                    sp.displayClientMessage(Component.translatable("message.basenexus.rts.batch_queued", added, core.getDroneBuildQueue().size()), true);
                }
            } else if (skippedRange > 0) {
                sp.displayClientMessage(Component.translatable("message.basenexus.rts.points_out_of_range"), true);
            } else {
                sp.displayClientMessage(Component.translatable("message.basenexus.rts.no_free_pos"), true);
            }
        });
    }

    private static void handleRtsQueueAction(RtsQueueActionPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer sp)) return;
            if (!sp.level().isLoaded(payload.corePos())) return;
            if (!(sp.level().getBlockEntity(payload.corePos()) instanceof BaseCoreBlockEntity core)) return;
            if (!core.isOwnerOrAlly(sp.getUUID()) && !sp.isCreative()) return;

            switch (payload.actionId()) {
                case 0 -> {
                    // Sync queue
                    net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(sp,
                            new DroneQueueSyncPayload(payload.corePos(), core.getDroneBuildQueue().getQueuedPositions()));
                }
                case 1 -> {
                    // Clear queue + remove leftover temporary construction scaffolding!
                    core.getDroneBuildQueue().clear(sp.level() instanceof net.minecraft.server.level.ServerLevel sl ? sl : null);
                    core.setChanged();
                    net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(sp,
                            new DroneQueueSyncPayload(payload.corePos(), core.getDroneBuildQueue().getQueuedPositions()));
                    sp.displayClientMessage(Component.translatable("message.basenexus.rts.queue_cleared"), true);
                }
                case 2 -> {
                    // Dispatch/spawn builder drones up to DRONE_BAY limit
                    if (core.isInoperable()) {
                        sp.displayClientMessage(Component.translatable("message.basenexus.rts.core_inop"), true);
                        return;
                    }
                    if (sp.level() instanceof net.minecraft.server.level.ServerLevel sl) {
                        int maxBuilders = core.getMaxBuilderDrones();
                        int spawned = core.spawnBuilderDrones(sl, maxBuilders);
                        sp.displayClientMessage(spawned > 0
                                ? Component.translatable("message.basenexus.rts.builders_spawned", spawned, maxBuilders)
                                : Component.translatable("message.basenexus.rts.builders_full", maxBuilders), true);
                    }
                    net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(sp,
                            new DroneQueueSyncPayload(payload.corePos(), core.getDroneBuildQueue().getQueuedPositions()));
                }
            }
        });
    }

    private static void handleDroneQueueSync(DroneQueueSyncPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> droneQueueSyncHandler.accept(payload));
    }

    public record ShieldBreachPayload(BlockPos corePos, float radius, int colorRgb, boolean isSelfDestruct) implements CustomPacketPayload {
        public static final Type<ShieldBreachPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "shield_breach"));

        public static final StreamCodec<FriendlyByteBuf, ShieldBreachPayload> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, ShieldBreachPayload::corePos,
                ByteBufCodecs.FLOAT, ShieldBreachPayload::radius,
                ByteBufCodecs.VAR_INT, ShieldBreachPayload::colorRgb,
                ByteBufCodecs.BOOL, ShieldBreachPayload::isSelfDestruct,
                ShieldBreachPayload::new
        );

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    private static void handleShieldBreach(ShieldBreachPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> shieldBreachHandler.accept(payload));
    }

    public record CoolingUnitActionPayload(BlockPos pos, int actionId) implements CustomPacketPayload {
        public static final Type<CoolingUnitActionPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "cooling_unit_action"));

        public static final StreamCodec<FriendlyByteBuf, CoolingUnitActionPayload> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, CoolingUnitActionPayload::pos,
                ByteBufCodecs.VAR_INT, CoolingUnitActionPayload::actionId,
                CoolingUnitActionPayload::new
        );

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    private static void handleCoolingUnitAction(CoolingUnitActionPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer sp && sp.level().isLoaded(payload.pos())) {
                if (sp.blockPosition().distSqr(payload.pos()) > MAX_INTERACT_DIST_SQR) return;
                if (sp.level().getBlockEntity(payload.pos()) instanceof com.basenexus.block.CoreCoolingUnitBlockEntity unit) {
                    unit.handleAction(sp, payload.actionId());
                }
            }
        });
    }

    // === RTS TaCZ Turret Catalog & Placement ===

    public record TurretGunNetEntry(ResourceLocation itemId, String gunId, String displayName) {
        public static final StreamCodec<FriendlyByteBuf, TurretGunNetEntry> STREAM_CODEC = StreamCodec.composite(
                ResourceLocation.STREAM_CODEC, TurretGunNetEntry::itemId,
                ByteBufCodecs.STRING_UTF8, TurretGunNetEntry::gunId,
                ByteBufCodecs.STRING_UTF8, TurretGunNetEntry::displayName,
                TurretGunNetEntry::new
        );
    }

    public record RtsTurretCatalogRequestPayload(BlockPos corePos) implements CustomPacketPayload {
        public static final Type<RtsTurretCatalogRequestPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "rts_turret_cat_req"));
        public static final StreamCodec<FriendlyByteBuf, RtsTurretCatalogRequestPayload> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, RtsTurretCatalogRequestPayload::corePos,
                RtsTurretCatalogRequestPayload::new
        );
        @Override
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record RtsTurretCatalogSyncPayload(List<ResourceLocation> turretIds, List<TurretGunNetEntry> guns) implements CustomPacketPayload {
        public static final Type<RtsTurretCatalogSyncPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "rts_turret_cat_sync"));
        public static final StreamCodec<FriendlyByteBuf, RtsTurretCatalogSyncPayload> STREAM_CODEC = StreamCodec.composite(
                ResourceLocation.STREAM_CODEC.apply(ByteBufCodecs.collection(ArrayList::new)), RtsTurretCatalogSyncPayload::turretIds,
                TurretGunNetEntry.STREAM_CODEC.apply(ByteBufCodecs.collection(ArrayList::new)), RtsTurretCatalogSyncPayload::guns,
                RtsTurretCatalogSyncPayload::new
        );
        @Override
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record RtsPlaceTurretPayload(BlockPos corePos, BlockPos targetPos, ResourceLocation turretId,
                                        ResourceLocation gunItemId, String gunId) implements CustomPacketPayload {
        public static final Type<RtsPlaceTurretPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "rts_place_turret"));
        public static final StreamCodec<FriendlyByteBuf, RtsPlaceTurretPayload> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, RtsPlaceTurretPayload::corePos,
                BlockPos.STREAM_CODEC, RtsPlaceTurretPayload::targetPos,
                ResourceLocation.STREAM_CODEC, RtsPlaceTurretPayload::turretId,
                ResourceLocation.STREAM_CODEC, RtsPlaceTurretPayload::gunItemId,
                ByteBufCodecs.STRING_UTF8, RtsPlaceTurretPayload::gunId,
                RtsPlaceTurretPayload::new
        );
        @Override
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    private static void handleRtsTurretCatalogSync(RtsTurretCatalogSyncPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> rtsTurretCatalogHandler.accept(payload));
    }

    private static void handleRtsTurretCatalogRequest(RtsTurretCatalogRequestPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer sp) || !(sp.level() instanceof net.minecraft.server.level.ServerLevel sl)) return;
            if (!sl.isLoaded(payload.corePos())) return;
            if (!(sl.getBlockEntity(payload.corePos()) instanceof BaseCoreBlockEntity core)) return;
            if (!core.isOwnerOrAlly(sp.getUUID()) && !sp.isCreative()) return;

            List<ResourceLocation> turrets = new ArrayList<>();
            List<TurretGunNetEntry> guns = new ArrayList<>();
            if (sp.isCreative()) {
                turrets.addAll(com.basenexus.compat.TaczTurretsCompat.getAllTurretTypeIds());
                for (var g : com.basenexus.compat.TaczTurretsCompat.getAllCreativeGuns()) {
                    guns.add(new TurretGunNetEntry(g.itemId(), g.gunId(), g.displayName()));
                }
            } else {
                double r = Math.max(32.0D, core.getShieldRadius() + 24.0D);
                java.util.LinkedHashSet<ResourceLocation> foundTurrets = new java.util.LinkedHashSet<>();
                java.util.Map<String, TurretGunNetEntry> foundGuns = new java.util.LinkedHashMap<>();

                List<net.neoforged.neoforge.items.IItemHandler> handlers = new ArrayList<>();
                for (var depot : com.basenexus.block.SupplyDepotBlockEntity.findDepotsNear(sl, payload.corePos(), r)) {
                    handlers.addAll(depot.collectHandlers(sl));
                }
                for (var h : handlers) {
                    for (int s = 0; s < h.getSlots(); s++) {
                        var st = h.getStackInSlot(s);
                        if (st.isEmpty()) continue;
                        if (com.basenexus.compat.TaczTurretsCompat.isTurretItem(st)) {
                            foundTurrets.add(BuiltInRegistries.ITEM.getKey(st.getItem()));
                        } else if (com.basenexus.compat.TaczTurretsCompat.isTaczGun(st)) {
                            ResourceLocation itemId = BuiltInRegistries.ITEM.getKey(st.getItem());
                            String gid = com.basenexus.compat.TaczTurretsCompat.getGunId(st);
                            foundGuns.putIfAbsent(itemId + "|" + gid,
                                    new TurretGunNetEntry(itemId, gid, st.getHoverName().getString()));
                        }
                    }
                }
                for (int i = 0; i < sp.getInventory().getContainerSize(); i++) {
                    var st = sp.getInventory().getItem(i);
                    if (st.isEmpty()) continue;
                    if (com.basenexus.compat.TaczTurretsCompat.isTurretItem(st)) {
                        foundTurrets.add(BuiltInRegistries.ITEM.getKey(st.getItem()));
                    } else if (com.basenexus.compat.TaczTurretsCompat.isTaczGun(st)) {
                        ResourceLocation itemId = BuiltInRegistries.ITEM.getKey(st.getItem());
                        String gid = com.basenexus.compat.TaczTurretsCompat.getGunId(st);
                        foundGuns.putIfAbsent(itemId + "|" + gid,
                                new TurretGunNetEntry(itemId, gid, st.getHoverName().getString()));
                    }
                }
                if (foundTurrets.isEmpty()) {
                    foundTurrets.addAll(com.basenexus.compat.TaczTurretsCompat.getAllTurretTypeIds());
                }
                turrets.addAll(foundTurrets);
                guns.addAll(foundGuns.values());
            }

            net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(sp,
                    new RtsTurretCatalogSyncPayload(turrets, guns));
        });
    }

    private static void handleRtsPlaceTurret(RtsPlaceTurretPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer sp) || !(sp.level() instanceof net.minecraft.server.level.ServerLevel sl)) return;
            if (!sl.isLoaded(payload.corePos()) || !sl.isLoaded(payload.targetPos())) return;
            if (!(sl.getBlockEntity(payload.corePos()) instanceof BaseCoreBlockEntity core)) return;
            if (!core.isOwnerOrAlly(sp.getUUID()) && !sp.isCreative()) return;
            if (core.isInoperable()) {
                sp.displayClientMessage(Component.translatable("message.basenexus.rts.core_inop"), true);
                return;
            }
            double maxR = core.getShieldRadius() + 10.0D;
            if (payload.targetPos().distSqr(payload.corePos()) > maxR * maxR) {
                sp.displayClientMessage(Component.translatable("message.basenexus.rts.out_of_range"), true);
                return;
            }
            if (core.getDroneBuildQueue().enqueueTurret(
                    payload.targetPos(), payload.turretId(), payload.gunItemId(), payload.gunId(),
                    sp.getUUID(), DroneBuildQueue.DEFAULT_BUILD_TICKS * 2)) {
                core.setChanged();
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(sp,
                        new DroneQueueSyncPayload(payload.corePos(), core.getDroneBuildQueue().getQueuedPositions()));
                sp.displayClientMessage(Component.translatable("message.basenexus.rts.turret_queued"), true);
            }
        });
    }

    // === Prototype Assembly Bench ===

    public record PrototypeCraftPayload(BlockPos benchPos, String recipeId, boolean autoCraft, boolean minigamePassed) implements CustomPacketPayload {
        public static final Type<PrototypeCraftPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "prototype_craft"));

        public static final StreamCodec<FriendlyByteBuf, PrototypeCraftPayload> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, PrototypeCraftPayload::benchPos,
                ByteBufCodecs.STRING_UTF8, PrototypeCraftPayload::recipeId,
                ByteBufCodecs.BOOL, PrototypeCraftPayload::autoCraft,
                ByteBufCodecs.BOOL, PrototypeCraftPayload::minigamePassed,
                PrototypeCraftPayload::new
        );

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record PrototypeFailPayload(BlockPos benchPos) implements CustomPacketPayload {
        public static final Type<PrototypeFailPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "prototype_fail"));

        public static final StreamCodec<FriendlyByteBuf, PrototypeFailPayload> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, PrototypeFailPayload::benchPos,
                PrototypeFailPayload::new
        );

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record PrototypeSyncPayload(BlockPos benchPos, int cooldownTicks, int availableFe,
                                       boolean coreLinked, boolean depotLinked, List<String> unlockedRecipes) implements CustomPacketPayload {
        public static final Type<PrototypeSyncPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "prototype_sync"));

        public static final StreamCodec<FriendlyByteBuf, PrototypeSyncPayload> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, PrototypeSyncPayload::benchPos,
                ByteBufCodecs.VAR_INT, PrototypeSyncPayload::cooldownTicks,
                ByteBufCodecs.VAR_INT, PrototypeSyncPayload::availableFe,
                ByteBufCodecs.BOOL, PrototypeSyncPayload::coreLinked,
                ByteBufCodecs.BOOL, PrototypeSyncPayload::depotLinked,
                ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.collection(ArrayList::new)), PrototypeSyncPayload::unlockedRecipes,
                PrototypeSyncPayload::new
        );

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    private static void handlePrototypeCraft(PrototypeCraftPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer sp && sp.level().isLoaded(payload.benchPos())) {
                if (sp.blockPosition().distSqr(payload.benchPos()) > MAX_INTERACT_DIST_SQR) return;
                if (sp.level().getBlockEntity(payload.benchPos()) instanceof com.basenexus.block.PrototypeAssemblyBenchBlockEntity bench) {
                    bench.handleCraft(sp, payload.recipeId(), payload.autoCraft(), payload.minigamePassed());
                }
            }
        });
    }

    private static void handlePrototypeFail(PrototypeFailPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer sp && sp.level().isLoaded(payload.benchPos())) {
                if (sp.blockPosition().distSqr(payload.benchPos()) > MAX_INTERACT_DIST_SQR) return;
                if (sp.level().getBlockEntity(payload.benchPos()) instanceof com.basenexus.block.PrototypeAssemblyBenchBlockEntity bench) {
                    bench.handleMinigameFail(sp);
                }
            }
        });
    }

    private static void handlePrototypeSync(PrototypeSyncPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> prototypeSyncHandler.accept(payload));
    }

    // === Overwatch Drone Operator (#6) ===

    public record OverwatchSyncPayload(boolean active, int droneEntityId, BlockPos corePos, BlockPos tablePos,
                                       int spotlightCd, int dropCd, int pulseCd) implements CustomPacketPayload {
        public static final Type<OverwatchSyncPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "overwatch_sync"));

        public static final StreamCodec<FriendlyByteBuf, OverwatchSyncPayload> STREAM_CODEC = StreamCodec.of(
                (buf, p) -> {
                    buf.writeBoolean(p.active);
                    buf.writeVarInt(p.droneEntityId);
                    buf.writeBlockPos(p.corePos);
                    buf.writeBlockPos(p.tablePos);
                    buf.writeVarInt(p.spotlightCd);
                    buf.writeVarInt(p.dropCd);
                    buf.writeVarInt(p.pulseCd);
                },
                buf -> new OverwatchSyncPayload(
                        buf.readBoolean(), buf.readVarInt(), buf.readBlockPos(), buf.readBlockPos(),
                        buf.readVarInt(), buf.readVarInt(), buf.readVarInt()
                )
        );

        @Override
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record OverwatchControlPayload(int droneEntityId, float fwd, float strafe, float vert,
                                          float yaw, float pitch) implements CustomPacketPayload {
        public static final Type<OverwatchControlPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "overwatch_ctrl"));

        public static final StreamCodec<FriendlyByteBuf, OverwatchControlPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, OverwatchControlPayload::droneEntityId,
                ByteBufCodecs.FLOAT, OverwatchControlPayload::fwd,
                ByteBufCodecs.FLOAT, OverwatchControlPayload::strafe,
                ByteBufCodecs.FLOAT, OverwatchControlPayload::vert,
                ByteBufCodecs.FLOAT, OverwatchControlPayload::yaw,
                ByteBufCodecs.FLOAT, OverwatchControlPayload::pitch,
                OverwatchControlPayload::new
        );

        @Override
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record OverwatchActionPayload(int droneEntityId, int actionId, BlockPos targetPos, int pingKind) implements CustomPacketPayload {
        public static final Type<OverwatchActionPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "overwatch_act"));

        public static final StreamCodec<FriendlyByteBuf, OverwatchActionPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, OverwatchActionPayload::droneEntityId,
                ByteBufCodecs.VAR_INT, OverwatchActionPayload::actionId,
                BlockPos.STREAM_CODEC, OverwatchActionPayload::targetPos,
                ByteBufCodecs.VAR_INT, OverwatchActionPayload::pingKind,
                OverwatchActionPayload::new
        );

        @Override
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record WorldPingSyncPayload(BlockPos pos, int kind, String author, int durationTicks) implements CustomPacketPayload {
        public static final Type<WorldPingSyncPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "world_ping_sync"));

        public static final StreamCodec<FriendlyByteBuf, WorldPingSyncPayload> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, WorldPingSyncPayload::pos,
                ByteBufCodecs.VAR_INT, WorldPingSyncPayload::kind,
                ByteBufCodecs.STRING_UTF8, WorldPingSyncPayload::author,
                ByteBufCodecs.VAR_INT, WorldPingSyncPayload::durationTicks,
                WorldPingSyncPayload::new
        );

        @Override
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    private static void handleOverwatchControl(OverwatchControlPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer sp)) return;
            if (sp.level().getEntity(payload.droneEntityId()) instanceof com.basenexus.entity.NexusDroneEntity drone && drone.isAlive()) {
                drone.applyOverwatchInput(sp.getUUID(), payload.fwd(), payload.strafe(), payload.vert(), payload.yaw(), payload.pitch());
            }
        });
    }

    private static void handleOverwatchAction(OverwatchActionPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer sp) || !(sp.level() instanceof net.minecraft.server.level.ServerLevel sl)) return;
            if (!(sl.getEntity(payload.droneEntityId()) instanceof com.basenexus.entity.NexusDroneEntity drone) || !drone.isAlive()) return;
            if (!sp.getUUID().equals(drone.getOverwatchOperator())) return;

            if (payload.actionId() == 0) {
                drone.setOverwatchOperator(null, BlockPos.ZERO);
                return;
            }

            BlockPos corePos = drone.getHomeCorePos();
            if (corePos == BlockPos.ZERO || !sl.isLoaded(corePos)
                    || !(sl.getBlockEntity(corePos) instanceof BaseCoreBlockEntity core)) {
                return;
            }
            if (!core.isOwnerOrAlly(sp.getUUID()) && !sp.isCreative()) return;

            if (payload.targetPos().distSqr(drone.blockPosition()) > 128.0D * 128.0D) return;

            switch (payload.actionId()) {
                case 1 -> drone.triggerSpotlight(sp, core, payload.targetPos());
                case 2 -> drone.triggerSupplyDrop(sp, core, payload.targetPos());
                case 3 -> drone.triggerUltrasonicPulse(sp, core);
                case 4 -> {
                    int kind = Math.max(0, Math.min(3, payload.pingKind()));
                    WorldPingSyncPayload ping = new WorldPingSyncPayload(payload.targetPos(), kind, sp.getGameProfile().getName(), 240);
                    for (ServerPlayer ally : sl.players()) {
                        if (core.isOwnerOrAlly(ally.getUUID()) || ally.blockPosition().distSqr(corePos) <= 256.0D * 256.0D) {
                            net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(ally, ping);
                        }
                    }
                }
            }
        });
    }

    private static void handleOverwatchSync(OverwatchSyncPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> overwatchSyncHandler.accept(payload));
    }

    private static void handleWorldPingSync(WorldPingSyncPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> worldPingHandler.accept(payload));
    }

    public record TacticalPingPayload(BlockPos pos, int typeId, int durationTicks, BlockPos corePos) implements CustomPacketPayload {
        public static final Type<TacticalPingPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "tactical_ping"));
        public static final StreamCodec<FriendlyByteBuf, TacticalPingPayload> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, TacticalPingPayload::pos,
                ByteBufCodecs.VAR_INT, TacticalPingPayload::typeId,
                ByteBufCodecs.VAR_INT, TacticalPingPayload::durationTicks,
                BlockPos.STREAM_CODEC, TacticalPingPayload::corePos,
                TacticalPingPayload::new
        );

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    private static void handleTacticalPing(TacticalPingPayload p, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer sp && sp.level() instanceof net.minecraft.server.level.ServerLevel sl) {
                BlockPos cp = p.corePos().equals(BlockPos.ZERO) ? null : p.corePos();
                com.basenexus.event.TacticalPingHandler.createPing(
                        sl, sp,
                        com.basenexus.event.TacticalPingHandler.PingType.byId(p.typeId()),
                        p.pos(), p.durationTicks(), cp
                );
            }
        });
    }

    public record OpenHackingScreenPayload(BlockPos corePos, int tier, float angle) implements CustomPacketPayload {
        public static final Type<OpenHackingScreenPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "open_hacking_screen"));

        public static final StreamCodec<FriendlyByteBuf, OpenHackingScreenPayload> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, OpenHackingScreenPayload::corePos,
                ByteBufCodecs.VAR_INT, OpenHackingScreenPayload::tier,
                ByteBufCodecs.FLOAT, OpenHackingScreenPayload::angle,
                OpenHackingScreenPayload::new
        );

        @Override
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record InfectedHackCompletePayload(BlockPos corePos, float angle) implements CustomPacketPayload {
        public static final Type<InfectedHackCompletePayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "infected_hack_complete"));

        public static final StreamCodec<FriendlyByteBuf, InfectedHackCompletePayload> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, InfectedHackCompletePayload::corePos,
                ByteBufCodecs.FLOAT, InfectedHackCompletePayload::angle,
                InfectedHackCompletePayload::new
        );

        @Override
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    private static void handleOpenHackingScreen(OpenHackingScreenPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> openHackingScreenHandler.accept(payload));
    }

    private static void handleInfectedHackComplete(InfectedHackCompletePayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (!(ctx.player() instanceof ServerPlayer sp) || !(sp.level() instanceof net.minecraft.server.level.ServerLevel sl)) return;
            if (!sl.isLoaded(payload.corePos())) return;
            if (!(sl.getBlockEntity(payload.corePos()) instanceof com.basenexus.block.InfectedCoreBlockEntity core)) return;
            if (!core.isShieldActive()) return;
            double maxDist = core.getShieldRadius() + 12.0D;
            if (sp.position().distanceToSqr(payload.corePos().getCenter()) > maxDist * maxDist) return;
            boolean holdingDevice = sp.getMainHandItem().is(BaseNexusMod.HACKING_DEVICE.get())
                    || sp.getOffhandItem().is(BaseNexusMod.HACKING_DEVICE.get());
            if (!holdingDevice && !sp.isCreative()) return;

            core.openBreach(sl, payload.angle(), com.basenexus.block.InfectedCoreBlockEntity.BREACH_DURATION_TICKS);
        });
    }

    // -------------------------------------------------------------------------
    // V15.1 Sector-01 Co-op Prologue & Player Animation Sync Payloads
    // -------------------------------------------------------------------------

    public record PrologueLobbyPlayer(UUID uuid, String name, String callsign, boolean ready, boolean host) {
        public PrologueLobbyPlayer(UUID uuid, String name, boolean ready, boolean host) {
            this(uuid, name, "", ready, host);
        }

        public static final StreamCodec<FriendlyByteBuf, PrologueLobbyPlayer> STREAM_CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, PrologueLobbyPlayer::uuid,
                ByteBufCodecs.STRING_UTF8, PrologueLobbyPlayer::name,
                ByteBufCodecs.STRING_UTF8, PrologueLobbyPlayer::callsign,
                ByteBufCodecs.BOOL, PrologueLobbyPlayer::ready,
                ByteBufCodecs.BOOL, PrologueLobbyPlayer::host,
                PrologueLobbyPlayer::new
        );
    }

    public record PrologueSubtitlePayload(String cueId) implements CustomPacketPayload {
        public static final Type<PrologueSubtitlePayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "prologue_subtitle"));

        public static final StreamCodec<FriendlyByteBuf, PrologueSubtitlePayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, PrologueSubtitlePayload::cueId,
                PrologueSubtitlePayload::new
        );

        @Override
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record PrologueEffectPayload(String effectId, int durationTicks, float intensity) implements CustomPacketPayload {
        public static final Type<PrologueEffectPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "prologue_effect"));

        public static final StreamCodec<FriendlyByteBuf, PrologueEffectPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, PrologueEffectPayload::effectId,
                ByteBufCodecs.VAR_INT, PrologueEffectPayload::durationTicks,
                ByteBufCodecs.FLOAT, PrologueEffectPayload::intensity,
                PrologueEffectPayload::new
        );

        @Override
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record PrologueLobbySyncPayload(String state, float genProgress, List<PrologueLobbyPlayer> players,
                                           boolean isHost, boolean autoOpen) implements CustomPacketPayload {
        public static final Type<PrologueLobbySyncPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "prologue_lobby_sync"));

        public static final StreamCodec<FriendlyByteBuf, PrologueLobbySyncPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, PrologueLobbySyncPayload::state,
                ByteBufCodecs.FLOAT, PrologueLobbySyncPayload::genProgress,
                PrologueLobbyPlayer.STREAM_CODEC.apply(ByteBufCodecs.collection(ArrayList::new)), PrologueLobbySyncPayload::players,
                ByteBufCodecs.BOOL, PrologueLobbySyncPayload::isHost,
                ByteBufCodecs.BOOL, PrologueLobbySyncPayload::autoOpen,
                PrologueLobbySyncPayload::new
        );

        @Override
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record CraterVaultSyncPayload(BlockPos vaultPos) implements CustomPacketPayload {
        public static final Type<CraterVaultSyncPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "crater_vault_sync"));

        public static final StreamCodec<FriendlyByteBuf, CraterVaultSyncPayload> STREAM_CODEC = StreamCodec.composite(
                BlockPos.STREAM_CODEC, CraterVaultSyncPayload::vaultPos,
                CraterVaultSyncPayload::new
        );

        @Override
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record PlayerAnimSyncPayload(UUID playerUuid, String animId, boolean stop, int fadeTicks) implements CustomPacketPayload {
        public static final Type<PlayerAnimSyncPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "player_anim_sync"));

        public static final StreamCodec<FriendlyByteBuf, PlayerAnimSyncPayload> STREAM_CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, PlayerAnimSyncPayload::playerUuid,
                ByteBufCodecs.STRING_UTF8, PlayerAnimSyncPayload::animId,
                ByteBufCodecs.BOOL, PlayerAnimSyncPayload::stop,
                ByteBufCodecs.VAR_INT, PlayerAnimSyncPayload::fadeTicks,
                PlayerAnimSyncPayload::new
        );

        @Override
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record PrologueLobbyActionPayload(int actionId) implements CustomPacketPayload {
        public static final Type<PrologueLobbyActionPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "prologue_lobby_action"));

        public static final StreamCodec<FriendlyByteBuf, PrologueLobbyActionPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, PrologueLobbyActionPayload::actionId,
                PrologueLobbyActionPayload::new
        );

        @Override
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    private static void handlePrologueSubtitle(PrologueSubtitlePayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> prologueSubtitleHandler.accept(payload));
    }

    private static void handlePrologueEffect(PrologueEffectPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> prologueEffectHandler.accept(payload));
    }

    private static void handlePrologueLobbySync(PrologueLobbySyncPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> prologueLobbySyncHandler.accept(payload));
    }

    private static void handleCraterVaultSync(CraterVaultSyncPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> craterVaultSyncHandler.accept(payload));
    }

    private static void handlePlayerAnimSync(PlayerAnimSyncPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> playerAnimSyncHandler.accept(payload));
    }

    private static void handlePrologueLobbyAction(PrologueLobbyActionPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer sp) {
                com.basenexus.prologue.PrologueEvents.handleLobbyAction(sp, payload.actionId());
            }
        });
    }

    // -------------------------------------------------------------------------
    // V16.1 Aegis-Nexus Site-01 Payloads (Zero client imports!)
    // -------------------------------------------------------------------------

    public record PrologueCallsignCuePayload(String cueId, String callsignKey, String displayName) implements CustomPacketPayload {
        public static final Type<PrologueCallsignCuePayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "prologue_callsign_cue"));

        public static final StreamCodec<FriendlyByteBuf, PrologueCallsignCuePayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, PrologueCallsignCuePayload::cueId,
                ByteBufCodecs.STRING_UTF8, PrologueCallsignCuePayload::callsignKey,
                ByteBufCodecs.STRING_UTF8, PrologueCallsignCuePayload::displayName,
                PrologueCallsignCuePayload::new
        );

        @Override
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record WorldStartChoiceSyncPayload(String defaultCallsign) implements CustomPacketPayload {
        public static final Type<WorldStartChoiceSyncPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "world_start_choice_sync"));

        public static final StreamCodec<FriendlyByteBuf, WorldStartChoiceSyncPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, WorldStartChoiceSyncPayload::defaultCallsign,
                WorldStartChoiceSyncPayload::new
        );

        @Override
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record PrologueWaypointPayload(String labelKey, BlockPos pos, int colorRgb) implements CustomPacketPayload {
        public static final Type<PrologueWaypointPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "prologue_waypoint"));

        public static final StreamCodec<FriendlyByteBuf, PrologueWaypointPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, PrologueWaypointPayload::labelKey,
                BlockPos.STREAM_CODEC, PrologueWaypointPayload::pos,
                ByteBufCodecs.VAR_INT, PrologueWaypointPayload::colorRgb,
                PrologueWaypointPayload::new
        );

        @Override
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record PrologueAvatarSyncPayload(UUID subjectUuid, boolean wearingCryoSuit, boolean carryingBackCase) implements CustomPacketPayload {
        public static final Type<PrologueAvatarSyncPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "prologue_avatar_sync"));

        public static final StreamCodec<FriendlyByteBuf, PrologueAvatarSyncPayload> STREAM_CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, PrologueAvatarSyncPayload::subjectUuid,
                ByteBufCodecs.BOOL, PrologueAvatarSyncPayload::wearingCryoSuit,
                ByteBufCodecs.BOOL, PrologueAvatarSyncPayload::carryingBackCase,
                PrologueAvatarSyncPayload::new
        );

        @Override
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record PdaDormantSyncPayload(boolean dormant) implements CustomPacketPayload {
        public static final Type<PdaDormantSyncPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "pda_dormant_sync"));

        public static final StreamCodec<FriendlyByteBuf, PdaDormantSyncPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL, PdaDormantSyncPayload::dormant,
                PdaDormantSyncPayload::new
        );

        @Override
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    public record WorldStartChoiceActionPayload(boolean startPrologue, String callsign, boolean coopMode) implements CustomPacketPayload {
        public static final Type<WorldStartChoiceActionPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "world_start_choice_action"));

        public static final StreamCodec<FriendlyByteBuf, WorldStartChoiceActionPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL, WorldStartChoiceActionPayload::startPrologue,
                ByteBufCodecs.STRING_UTF8, WorldStartChoiceActionPayload::callsign,
                ByteBufCodecs.BOOL, WorldStartChoiceActionPayload::coopMode,
                WorldStartChoiceActionPayload::new
        );

        @Override
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    private static void handlePrologueCallsignCue(PrologueCallsignCuePayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> prologueCallsignCueHandler.accept(payload));
    }

    private static void handleWorldStartChoiceSync(WorldStartChoiceSyncPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> worldStartChoiceSyncHandler.accept(payload));
    }

    private static void handlePrologueWaypoint(PrologueWaypointPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> prologueWaypointHandler.accept(payload));
    }

    private static void handlePrologueAvatarSync(PrologueAvatarSyncPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> prologueAvatarSyncHandler.accept(payload));
    }

    private static void handlePdaDormantSync(PdaDormantSyncPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> pdaDormantSyncHandler.accept(payload));
    }

    public record DropPodCinematicPayload(
            int podEntityId,
            String variant,
            boolean full,
            boolean tealFog,
            int durationTicks,
            BlockPos targetPos
    ) implements CustomPacketPayload {
        public static final Type<DropPodCinematicPayload> TYPE =
                new Type<>(ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "drop_pod_cinematic"));

        public static final StreamCodec<FriendlyByteBuf, DropPodCinematicPayload> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, DropPodCinematicPayload::podEntityId,
                ByteBufCodecs.STRING_UTF8, DropPodCinematicPayload::variant,
                ByteBufCodecs.BOOL, DropPodCinematicPayload::full,
                ByteBufCodecs.BOOL, DropPodCinematicPayload::tealFog,
                ByteBufCodecs.VAR_INT, DropPodCinematicPayload::durationTicks,
                BlockPos.STREAM_CODEC, DropPodCinematicPayload::targetPos,
                DropPodCinematicPayload::new
        );

        @Override
        public Type<? extends CustomPacketPayload> type() { return TYPE; }
    }

    private static void handleDropPodCinematic(DropPodCinematicPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> dropPodCinematicHandler.accept(payload));
    }

    private static void handleWorldStartChoiceAction(WorldStartChoiceActionPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer sp) {
                com.basenexus.prologue.PrologueEvents.handleWorldStartChoice(
                        sp, payload.startPrologue(), payload.callsign(), payload.coopMode());
            }
        });
    }
}
