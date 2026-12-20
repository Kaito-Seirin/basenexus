package com.basenexus.network;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.BaseCoreBlockEntity;
import com.basenexus.block.ControlTerminalBlockEntity;
import com.basenexus.block.ShieldGateBlockEntity;
import com.basenexus.block.SensorRadarBlockEntity;
import com.basenexus.block.HoloTacticalTableBlockEntity;
import com.basenexus.client.ControlTerminalScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class NexusPackets {
    private NexusPackets() {}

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
        registrar.playToClient(TerminalSyncPayload.TYPE, TerminalSyncPayload.STREAM_CODEC, NexusPackets::handleTerminalSync);
    }

    private static void handleGateConfig(GateConfigPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer sp && sp.level().isLoaded(payload.pos())) {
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
        ctx.enqueueWork(() -> {
            if (Minecraft.getInstance().screen instanceof ControlTerminalScreen screen) {
                screen.updateSyncData(payload.corePos(), payload.allies(), payload.candidates(), payload.blips());
            }
        });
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
                if (sp.level().getBlockEntity(payload.pos()) instanceof SensorRadarBlockEntity radar) {
                    radar.handleRadarAction(sp, payload.actionId());
                }
            }
        });
    }

    private static void handleTacticalAction(TacticalActionPayload payload, IPayloadContext ctx) {
        ctx.enqueueWork(() -> {
            if (ctx.player() instanceof ServerPlayer sp && sp.level().isLoaded(payload.pos())) {
                if (sp.level().getBlockEntity(payload.pos()) instanceof HoloTacticalTableBlockEntity table) {
                    table.handleTacticalAction(sp, payload.actionId());
                }
            }
        });
    }
}
