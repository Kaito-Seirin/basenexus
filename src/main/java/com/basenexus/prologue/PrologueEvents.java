package com.basenexus.prologue;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.CryoPodBlock;
import com.basenexus.block.CryoPodBlockEntity;
import com.basenexus.block.TacticalLockerBlock.LockerRole;
import com.basenexus.block.TacticalLockerBlockEntity;
import com.basenexus.item.HackingDeviceItem;
import com.basenexus.item.SeedZeroCaseItem;
import com.basenexus.item.ThermalCutterItem;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.item.ItemTossEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.living.FinalizeSpawnEvent;
import net.neoforged.neoforge.event.entity.living.MobSpawnEvent;
import net.minecraft.world.entity.MobSpawnType;
import com.basenexus.compat.ColdSweatCompat;
import com.basenexus.compat.EasyNpcCompat;
import com.basenexus.compat.SporeBridgeCompat;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * V16.1 Aegis-Nexus Site-01 Softlock Immunity & Lifecycle Events:
 * - First-join WorldStartChoiceScreen modal trigger (Ordinary Survival vs Prologue!)
 * - Chunk-keyed build (<= 280/t) & ruin (<= 128/t) draining on ServerTick + ChunkEvent.Load
 * - Cryo-Ward 4.5s wakeup -> Locker Wing 2.2s fade-to-black -> Seed-Zero Vault 2.5s pickup
 * - Dormant PDA AI -> Base Core T0 transfer on placement
 * - Scoped keepInventory, checkpoint respawn, soulbound Seed-Zero Case, straggler TP, DC bypass
 *
 * ZERO client imports!
 */
public class PrologueEvents {
    private static final int WAKEUP_DURATION_TICKS = 90;  // 4.5s light-adaptation wakeup
    private static final int BRIEFING_AUTO_TICKS = 1200;  // 60s safety fallback
    private static final int GENERATING_MAX_TICKS = 200;  // 10s anti-stall cap on unloaded edge chunks
    private static int generatingTicks = 0;

    private static final Map<UUID, List<ItemStack>> DEATH_INV_SNAPSHOT = new HashMap<>();
    private static final Map<UUID, List<ItemStack>> STASHED_INVENTORY = new HashMap<>();
    // V25/V25.1: Dimension-keyed sets — ChunkEvent.Load ONLY enqueues chunk keys; ServerTickEvent drains safely!
    private static final Map<ResourceKey<net.minecraft.world.level.Level>, java.util.Set<Long>> DEFERRED_LOADED_BUILD_CHUNKS = new HashMap<>();
    private static final Map<ResourceKey<net.minecraft.world.level.Level>, java.util.Set<Long>> DEFERRED_LOADED_RUIN_CHUNKS = new HashMap<>();

    public static void clearTransientState() {
        DEATH_INV_SNAPSHOT.clear();
        STASHED_INVENTORY.clear();
        DEFERRED_LOADED_BUILD_CHUNKS.clear();
        DEFERRED_LOADED_RUIN_CHUNKS.clear();
        PrologueMeltdownDirector.resetRuntimeState();
        com.basenexus.block.PrologueBulkheadDoorBlockEntity.clearActivePries();
        generatingTicks = 0;
    }

    public static void stashAndClearInventory(ServerPlayer sp) {
        UUID uid = sp.getUUID();
        if (!STASHED_INVENTORY.containsKey(uid)) {
            List<ItemStack> snap = new ArrayList<>();
            Inventory inv = sp.getInventory();
            for (int i = 0; i < inv.getContainerSize(); i++) {
                snap.add(inv.getItem(i).copy());
            }
            STASHED_INVENTORY.put(uid, snap);
        }
        sp.getInventory().clearContent();
        sp.inventoryMenu.broadcastChanges();
    }

    public static void restoreStashedInventory(ServerPlayer sp) {
        List<ItemStack> snap = STASHED_INVENTORY.remove(sp.getUUID());
        if (snap == null) return;
        Inventory inv = sp.getInventory();
        for (ItemStack st : snap) {
            if (!st.isEmpty() && !inv.add(st)) {
                sp.drop(st, false);
            }
        }
        sp.inventoryMenu.broadcastChanges();
    }

    public static List<ServerPlayer> getOnlineParticipants(ServerLevel sl, PrologueSavedData data) {
        List<ServerPlayer> out = new ArrayList<>();
        MinecraftServer server = sl.getServer();
        if (server == null) return out;
        for (ServerPlayer sp : server.getPlayerList().getPlayers()) {
            if (data.getParticipants().isEmpty() || data.getParticipants().contains(sp.getUUID())
                    || data.containsPos(sl, sp.blockPosition())) {
                out.add(sp);
            }
        }
        return out;
    }

    public static void syncAvatarFlags(ServerLevel sl, ServerPlayer subject, PrologueSavedData data) {
        boolean cryo = data.isWearingCryoSuit(subject.getUUID());
        boolean backCase = data.isCarryingBackCase(subject.getUUID());
        for (ServerPlayer viewer : sl.getServer().getPlayerList().getPlayers()) {
            PrologueMeltdownDirector.emitAvatarSync(sl, viewer, subject.getUUID(), cryo, backCase);
        }
    }

    /**
     * Handles the first-join WorldStartChoiceScreen decision cleanly on the server.
     */
    public static void handleWorldStartChoice(ServerPlayer sp, boolean startPrologue, String callsign, boolean coopMode) {
        if (!(sp.level() instanceof ServerLevel sl)) return;
        PrologueSavedData data = PrologueSavedData.get(sl);
        String resolvedCallsign = (callsign == null || callsign.isBlank()) ? sp.getGameProfile().getName() : callsign;
        data.setStartChoicePending(false);
        data.setCallsign(resolvedCallsign);
        data.setPlayerCallsign(sp.getUUID(), resolvedCallsign);
        data.setCoopMode(coopMode);

        if (!startPrologue) {
            data.setPrologueChosen(false);
            data.setPdaAiTransferred(true); // Normal survival = full PDA unlocked!
            PrologueMeltdownDirector.emitPdaDormant(sl, sp, false);
            sp.displayClientMessage(Component.translatable("message.basenexus.start.survival_selected"), false);
            return;
        }

        data.setPrologueChosen(true);
        data.setPdaAiTransferred(false);
        PrologueMeltdownDirector.emitPdaDormant(sl, sp, true);

        if (coopMode) {
            // V28.1: Enter instant Holographic E4MC Lobby BEFORE generating Site-01 so Host can invite friends first!
            data.setHostUuid(sp.getUUID());
            data.addParticipant(sp.getUUID());
            data.markReady(sp.getUUID(), false);
            data.setStructurePlaced(false);
            data.setLobbyCompleted(false);
            data.setState(PrologueSavedData.State.LOBBY);
            data.setLobbyTicks(0);
            sp.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 120, 4, false, false));
            sp.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 120, 10, false, false));
            PrologueMeltdownDirector.emitLobbySyncTo(sl, data, sp, true);
            return;
        }

        beginPrologueRun(sl, sp, PrologueSavedData.DEFAULT_MELTDOWN_TICKS / 20, true);
    }

    public static void beginPrologueRun(ServerLevel sl, ServerPlayer host, int durationSeconds) {
        beginPrologueRun(sl, host, durationSeconds, false);
    }

    public static void beginPrologueRun(ServerLevel sl, ServerPlayer host, int durationSeconds, boolean soloMode) {
        beginPrologueRun(sl, host, durationSeconds, soloMode, false);
    }

    private static void beginPrologueRun(ServerLevel sl, ServerPlayer host, int durationSeconds,
                                         boolean soloMode, boolean lobbyAlreadyCompleted) {
        PrologueSavedData data = PrologueSavedData.get(sl);
        Set<UUID> prevParticipants = new java.util.HashSet<>(data.getParticipants());
        UUID savedHost = data.getHostUuid() != null ? data.getHostUuid() : host.getUUID();
        clearTransientState();
        PrologueStructurePlacer.beginPlacement(sl, data, host.blockPosition());
        data.setPrologueChosen(true);
        data.setStartChoicePending(false);
        data.setCoopMode(!soloMode);
        data.setLobbyCompleted(lobbyAlreadyCompleted);
        data.setMeltdownDurationTicks(durationSeconds * 20);
        data.setState(PrologueSavedData.State.GENERATING);
        data.setHostUuid(savedHost);
        data.setLobbyTicks(0);
        generatingTicks = 0;

        for (UUID uid : prevParticipants) {
            data.addParticipant(uid);
        }
        List<ServerPlayer> online = sl.getServer().getPlayerList().getPlayers();
        List<BlockPos> pods = data.getCryoPodPositions();
        for (int i = 0; i < online.size(); i++) {
            ServerPlayer sp = online.get(i);
            data.addParticipant(sp.getUUID());
            if (!data.hasPlayerCallsign(sp.getUUID())) {
                data.setPlayerCallsign(sp.getUUID(), sp.getGameProfile().getName());
            }
            sp.removeEffect(MobEffects.MOVEMENT_SLOWDOWN);
            // V18 Survival horror start: stash/clear starting flashlight & guidebook so player wakes up empty-handed!
            stashAndClearInventory(sp);
            data.setWearingCryoSuit(sp.getUUID(), true);
            data.setCarryingBackCase(sp.getUUID(), false);
            syncAvatarFlags(sl, sp, data);
            PrologueMeltdownDirector.emitPdaDormant(sl, sp, !data.isPdaAiTransferred());

            BlockPos podPos = pods.isEmpty() ? data.getCheckpointPos(PrologueSavedData.Checkpoint.CRYO)
                    : pods.get(i % pods.size());
            BlockPos standPos = podPos;
            float yaw = i % 2 == 0 ? -90.0F : 90.0F;
            if (!pods.isEmpty() && sl.getBlockState(podPos).hasProperty(CryoPodBlock.FACING)) {
                Direction facing = sl.getBlockState(podPos).getValue(CryoPodBlock.FACING);
                standPos = podPos.relative(facing);
                yaw = facing.toYRot();
            }
            sp.teleportTo(sl, standPos.getX() + 0.5D, standPos.getY(), standPos.getZ() + 0.5D, yaw, 0.0F);
            sp.fallDistance = 0.0F;
        }
        PrologueMeltdownDirector.emitLobbySync(sl, data);
    }

    public static void handleLobbyAction(ServerPlayer sp, int actionId) {
        if (!(sp.level() instanceof ServerLevel sl)) return;
        PrologueSavedData data = PrologueSavedData.get(sl);
        if (data.getState() != PrologueSavedData.State.LOBBY) return;

        if (actionId == 0) {
            boolean nextReady = !data.isReady(sp.getUUID());
            data.markReady(sp.getUUID(), nextReady);
            sp.displayClientMessage(Component.translatable(nextReady
                    ? "message.basenexus.prologue.ready_on"
                    : "message.basenexus.prologue.ready_off"), true);
            tryAdvanceFromLobby(sl, data);
        } else if (actionId == 1) {
            boolean isHost = sp.hasPermissions(2)
                    || (data.getHostUuid() != null && data.getHostUuid().equals(sp.getUUID()));
            if (isHost) {
                if (!data.isStructurePlaced()) {
                    beginPrologueRun(sl, sp, PrologueSavedData.DEFAULT_MELTDOWN_TICKS / 20, false, true);
                    return;
                }
                startWakeupSequence(sl, data);
            } else {
                sp.displayClientMessage(Component.translatable("message.basenexus.prologue.host_only"), true);
            }
        } else if (actionId == 10 || actionId == 11 || actionId == 12) {
            String key = switch (actionId) {
                case 10 -> "kaito";
                case 11 -> "nikita";
                default -> "specialist";
            };
            data.setPlayerCallsign(sp.getUUID(), key);
            boolean isHost = data.getHostUuid() != null && data.getHostUuid().equals(sp.getUUID());
            if (isHost) {
                data.setCallsign(key);
            }
        }
        PrologueMeltdownDirector.emitLobbySync(sl, data);
    }

    public static void tryAdvanceFromLobby(ServerLevel sl, PrologueSavedData data) {
        if (data.getState() != PrologueSavedData.State.LOBBY) return;
        List<ServerPlayer> players = getOnlineParticipants(sl, data);
        if (players.isEmpty()) return;
        boolean allReady = players.stream().allMatch(p -> data.isReady(p.getUUID()));
        if (allReady) {
            if (!data.isStructurePlaced()) {
                ServerPlayer host = players.stream()
                        .filter(p -> data.getHostUuid() != null && data.getHostUuid().equals(p.getUUID()))
                        .findFirst()
                        .orElse(players.get(0));
                beginPrologueRun(sl, host, PrologueSavedData.DEFAULT_MELTDOWN_TICKS / 20, false, true);
            } else {
                startWakeupSequence(sl, data);
            }
        }
    }

    public static void startWakeupSequence(ServerLevel sl, PrologueSavedData data) {
        if (data.hasPendingBuild()) {
            PrologueStructurePlacer.flushBuildQueue(sl, data);
        }
        PrologueStructurePlacer.finalizePlacedBlockEntities(sl, data);

        data.setState(PrologueSavedData.State.WAKEUP);
        data.setWakeupTicks(0);

        List<ServerPlayer> players = getOnlineParticipants(sl, data);
        List<BlockPos> pods = data.getCryoPodPositions();
        for (int i = 0; i < players.size(); i++) {
            ServerPlayer sp = players.get(i);
            if (i < pods.size() && sl.getBlockEntity(pods.get(i)) instanceof CryoPodBlockEntity pod) {
                pod.triggerWakeup(sp);
            }
            sp.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 70, 1, false, false));
            sp.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 100, 4, false, false));
        }

        PrologueMeltdownDirector.emitCallsignCueAll(sl, data,
                PrologueMeltdownDirector.CUE_CRYO_WAKE, "ALLIED", 0x2EE6FF, 12600);
        PrologueMeltdownDirector.emitEffectAll(sl, data, "cryo_wakeup", WAKEUP_DURATION_TICKS, 1.0F);
        PrologueMeltdownDirector.emitLobbySync(sl, data);
    }

    public static void onKitClaimed(ServerLevel sl, ServerPlayer sp, PrologueSavedData data) {
        // Clear cryo-suit visual + 2.2s fade-to-black dressing (NO inventory GUI!)
        // Triggers helmet_equip animation so guard skins visibly re-equip helmet/visor at the locker!
        data.setWearingCryoSuit(sp.getUUID(), false);
        syncAvatarFlags(sl, sp, data);
        PrologueMeltdownDirector.emitEffectPlayer(sl, sp, "locker_fade", 44, 1.0F);
        PrologueMeltdownDirector.emitEffectPlayer(sl, sp, "helmet_equip", 32, 1.0F);
        PrologueMeltdownDirector.emitCuePlayer(sl, sp,
                PrologueMeltdownDirector.CUE_LOCKER_DRESSED, "ALLIED", 0x2EE6FF, 8000);
        PrologueMeltdownDirector.emitWaypoint(sl, sp, "waypoint.basenexus.seed_zero_case",
                data.getSeedZeroPedestalPos(), 0xFFB020);

        if (data.getState() != PrologueSavedData.State.BRIEFING) return;
        List<ServerPlayer> players = getOnlineParticipants(sl, data);
        boolean allClaimed = !players.isEmpty() && players.stream().allMatch(p -> data.hasClaimedKit(p.getUUID()));
        if (allClaimed) {
            PrologueMeltdownDirector.startMeltdown(sl, data);
        }
    }

    public static void onBaseCoreT0Placed(ServerLevel sl, ServerPlayer sp, BlockPos corePos) {
        PrologueSavedData data = PrologueSavedData.get(sl);
        if (!data.isPrologueChosen() || data.isPdaAiTransferred()) return;

        data.setPdaAiTransferred(true);
        data.setCarryingBackCase(sp.getUUID(), false);
        syncAvatarFlags(sl, sp, data);
        sl.sendParticles(ParticleTypes.TOTEM_OF_UNDYING,
                corePos.getX() + 0.5D, corePos.getY() + 1.1D, corePos.getZ() + 0.5D, 40, 0.7, 0.9, 0.7, 0.18);
        sl.sendParticles(ParticleTypes.ELECTRIC_SPARK,
                corePos.getX() + 0.5D, corePos.getY() + 1.2D, corePos.getZ() + 0.5D, 24, 0.6, 0.6, 0.6, 0.12);
        sl.playSound(null, corePos, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 1.4F, 1.25F);
        PrologueMeltdownDirector.emitAriaTransfer(sl, sp, data);
    }

    public static void ensureSeedZeroCase(ServerPlayer sp, PrologueSavedData data) {
        boolean hasCase = false;
        Inventory inv = sp.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            if (inv.getItem(i).getItem() instanceof SeedZeroCaseItem) {
                hasCase = true;
                break;
            }
        }
        if (!hasCase) {
            ItemStack st = new ItemStack(BaseNexusMod.SEED_ZERO_CASE.get());
            if (!inv.add(st)) {
                sp.drop(st, false);
            }
            data.markSeedZeroGranted(sp.getUUID());
            data.setCarryingBackCase(sp.getUUID(), true);
            if (sp.level() instanceof ServerLevel sl) {
                syncAvatarFlags(sl, sp, data);
            }
            sp.inventoryMenu.broadcastChanges();
        }
    }

    public static void claimSeedZeroFromPedestal(ServerLevel sl, ServerPlayer sp, BlockPos pos) {
        PrologueSavedData data = PrologueSavedData.get(sl);
        if (sl.getBlockEntity(pos) instanceof com.basenexus.block.SeedZeroPedestalBlockEntity ped) {
            ped.releaseCase();
        }
        if (data.isCasePickedUp()) return;
        data.setCasePickedUp(true);
        ensureSeedZeroCase(sp, data);
        // V22: IMMEDIATELY unlock ALL escape bulkheads with clear green visual/audio feedback!
        PrologueMeltdownDirector.unlockEscapeBulkheads(sl, data);
        PrologueMeltdownDirector.emitCueAll(sl, data,
                PrologueMeltdownDirector.CUE_SEED_ZERO_PICKUP, "ALLIED", 0xFFB020, 7500);
        PrologueMeltdownDirector.emitEffectPlayer(sl, sp, "case_pickup", 70, 1.0F);
        // V25.1: Route escape briefly through Reactor Gallery Overlook before switching to Decon Airlock
        if (!data.isGalleryTriggered()) {
            PrologueMeltdownDirector.emitWaypoint(sl, sp, "waypoint.basenexus.gallery",
                    data.getCheckpointPos(PrologueSavedData.Checkpoint.GALLERY), 0xFFB020);
        } else {
            PrologueMeltdownDirector.emitWaypoint(sl, sp, "waypoint.basenexus.exit",
                    data.getDeconControllerPos(), 0x28E08B);
        }
        sp.displayClientMessage(Component.translatable("message.basenexus.seed_zero.picked_up"), false);
        if (data.getState() == PrologueSavedData.State.BRIEFING) {
            PrologueMeltdownDirector.startMeltdown(sl, data);
        }
    }

    public static boolean tryCutWeldBolt(ServerLevel sl, ServerPlayer sp, BlockPos pos) {
        PrologueSavedData data = PrologueSavedData.get(sl);
        if (!data.isActiveRun()) return false;
        if (!data.getDeconWeldBoltPositions().contains(pos)) return false;
        if (data.getCutWeldBolts().contains(pos)) return true;

        data.markBoltCut(pos);
        sl.setBlock(pos, Blocks.AIR.defaultBlockState(), 3);
        sl.sendParticles(ParticleTypes.FLAME, pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D,
                20, 0.25, 0.25, 0.25, 0.06);
        sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D,
                24, 0.35, 0.35, 0.35, 0.12);
        SoundEvent sfx = BuiltInRegistries.SOUND_EVENT
                .getOptional(ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "cutter_weld"))
                .orElse(SoundEvents.LAVA_EXTINGUISH);
        sl.playSound(null, pos, sfx, SoundSource.BLOCKS, 1.1F, 1.2F);
        PrologueMeltdownDirector.emitSfx(sl, sp, "cutter_weld", pos);

        int cut = data.getDeconBoltsCutCount();
        int total = data.getDeconWeldBoltPositions().size();
        sp.displayClientMessage(Component.translatable("message.basenexus.prologue.bolt_cut", cut, total), true);

        if (cut >= total && data.isDeconHacked()) {
            PrologueMeltdownDirector.unlockDeconAirlock(sl, data);
        }
        return true;
    }

    // -------------------------------------------------------------------------
    // Game Event Listeners
    // -------------------------------------------------------------------------

    @SubscribeEvent
    public void onServerTick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        ServerLevel overworld = server.overworld();
        if (overworld == null) return;

        PrologueSavedData data = PrologueSavedData.get(overworld);
        ServerLevel dimLevel = server.getLevel(ResourceKey.create(Registries.DIMENSION, data.getDimensionId()));
        ServerLevel sl = dimLevel != null ? dimLevel : overworld;

        // 1. Drain deferred ChunkEvent.Load chunks + chunk-keyed build/ruin queues strictly in ServerTick!
        drainDeferredChunks(sl, data);
        if (data.hasPendingBuild()) {
            PrologueStructurePlacer.drainLoadedBuilds(sl, data);
        }
        if (data.hasPendingRuin()) {
            PrologueStructurePlacer.drainLoadedRuins(sl, data);
        }

        // V23: tick active unpowered bulkhead pry-open heartbeats (0 TPS when idle!)
        com.basenexus.block.PrologueBulkheadDoorBlockEntity.tickActivePries(sl);

        // V23: post-detonation extreme crater heat (3 concentric rings, throttled 1x/sec = 20t!)
        if (data.getState() == PrologueSavedData.State.ESCAPED
                && data.isStructurePlaced()
                && !data.getCraterCenter().equals(BlockPos.ZERO)) {
            if (overworld.getGameTime() % 20L == 0L) {
                tickCraterHeat(sl, data, overworld.getGameTime());
            }
            if (overworld.getGameTime() % 40L == 0L) {
                tickCraterSmokePlume(sl, data);
            }
        }

        // V25: One-time A.R.I.A. milestone radio reactions (checked every 40t)
        if (overworld.getGameTime() % 40L == 0L) {
            tickMilestones(server, data);
        }

        if (!data.isActiveRun()) return;

        switch (data.getState()) {
            case GENERATING -> {
                generatingTicks++;
                if (generatingTicks % 4 == 0) {
                    PrologueMeltdownDirector.emitLobbySync(sl, data);
                }
                if (!data.hasPendingBuild() || generatingTicks >= GENERATING_MAX_TICKS) {
                    PrologueStructurePlacer.finalizePlacedBlockEntities(sl, data);
                    generatingTicks = 0;
                    if (data.isCoopMode() && !data.isLobbyCompleted()) {
                        data.setState(PrologueSavedData.State.LOBBY);
                        data.setLobbyTicks(0);
                        PrologueMeltdownDirector.emitLobbySync(sl, data);
                    } else {
                        startWakeupSequence(sl, data);
                    }
                }
            }
            case LOBBY -> {
                int lt = data.getLobbyTicks() + 1;
                data.setLobbyTicks(lt);
                if (lt % 20 == 0) {
                    if (!data.isStructurePlaced()) {
                        for (ServerPlayer sp : getOnlineParticipants(sl, data)) {
                            sp.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 45, 4, false, false));
                            sp.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 45, 10, false, false));
                        }
                    }
                    PrologueMeltdownDirector.emitLobbySync(sl, data);
                    if (data.isStructurePlaced()) {
                        tryAdvanceFromLobby(sl, data);
                    }
                }
            }
            case WAKEUP -> {
                int wt = data.getWakeupTicks() + 1;
                data.setWakeupTicks(wt);
                if (wt >= WAKEUP_DURATION_TICKS) {
                    data.setState(PrologueSavedData.State.BRIEFING);
                    data.setBriefingTicks(0);
                    for (ServerPlayer sp : getOnlineParticipants(sl, data)) {
                        sp.displayClientMessage(Component.translatable("message.basenexus.prologue.grab_locker"), false);
                        PrologueMeltdownDirector.emitWaypoint(sl, sp, "waypoint.basenexus.locker",
                                data.getLockerRoomPos(), 0x2EE6FF);
                    }
                    PrologueMeltdownDirector.emitLobbySync(sl, data);
                }
            }
            case BRIEFING -> {
                int bt = data.getBriefingTicks() + 1;
                data.setBriefingTicks(bt);
                if (bt >= BRIEFING_AUTO_TICKS) {
                    PrologueMeltdownDirector.startMeltdown(sl, data);
                }
            }
            case MELTDOWN -> {
                PrologueMeltdownDirector.tick(sl, data);
                if (data.isCasePickedUp() && overworld.getGameTime() % 40L == 0L) {
                    for (ServerPlayer sp : getOnlineParticipants(sl, data)) {
                        ensureSeedZeroCase(sp, data);
                    }
                }
            }
            default -> {}
        }
    }

    @SubscribeEvent
    public void onChunkLoad(ChunkEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel sl)) return;
        PrologueSavedData data = PrologueSavedData.get(sl);
        if (!sl.dimension().location().equals(data.getDimensionId())) return;
        long ck = ChunkPos.asLong(event.getChunk().getPos().x, event.getChunk().getPos().z);
        ResourceKey<net.minecraft.world.level.Level> dim = sl.dimension();
        // V25/V25.1: NEVER call Level.setBlock synchronously inside ChunkEvent.Load; keyed by dimension!
        if (data.hasPendingBuildInChunk(ck)) {
            DEFERRED_LOADED_BUILD_CHUNKS.computeIfAbsent(dim, k -> new java.util.HashSet<>()).add(ck);
        }
        if (data.hasPendingRuinInChunk(ck)) {
            DEFERRED_LOADED_RUIN_CHUNKS.computeIfAbsent(dim, k -> new java.util.HashSet<>()).add(ck);
        }
    }

    private static void drainDeferredChunks(ServerLevel sl, PrologueSavedData data) {
        ResourceKey<net.minecraft.world.level.Level> dim = sl.dimension();
        java.util.Set<Long> buildSet = DEFERRED_LOADED_BUILD_CHUNKS.get(dim);
        if (buildSet != null && !buildSet.isEmpty()) {
            int budget = PrologueStructurePlacer.BUILD_BLOCKS_PER_TICK;
            java.util.Iterator<Long> it = buildSet.iterator();
            while (it.hasNext() && budget > 0) {
                long ck = it.next();
                if (!data.hasPendingBuildInChunk(ck)) {
                    it.remove();
                    continue;
                }
                if (!sl.hasChunk(ChunkPos.getX(ck), ChunkPos.getZ(ck))) continue;
                int placed = data.drainBuildChunk(sl, ck, budget, PrologueStructurePlacer.BUILD_FLAGS);
                budget -= placed;
                if (!data.hasPendingBuildInChunk(ck)) {
                    it.remove();
                }
            }
            if (buildSet.isEmpty()) DEFERRED_LOADED_BUILD_CHUNKS.remove(dim);
            if (!data.hasPendingBuild()) {
                PrologueStructurePlacer.finalizePlacedBlockEntities(sl, data);
            }
        }
        java.util.Set<Long> ruinSet = DEFERRED_LOADED_RUIN_CHUNKS.get(dim);
        if (ruinSet != null && !ruinSet.isEmpty()) {
            int budget = PrologueStructurePlacer.RUIN_BLOCKS_PER_TICK;
            java.util.Iterator<Long> it = ruinSet.iterator();
            while (it.hasNext() && budget > 0) {
                long ck = it.next();
                if (!data.hasPendingRuinInChunk(ck)) {
                    it.remove();
                    continue;
                }
                if (!sl.hasChunk(ChunkPos.getX(ck), ChunkPos.getZ(ck))) continue;
                int placed = data.drainRuinChunk(sl, ck, budget, PrologueStructurePlacer.RUIN_FLAGS);
                budget -= placed;
                if (!data.hasPendingRuinInChunk(ck)) {
                    it.remove();
                }
            }
            if (ruinSet.isEmpty()) DEFERRED_LOADED_RUIN_CHUNKS.remove(dim);
        }
    }

    public static void triggerMilestoneRadio(ServerLevel sl, PrologueSavedData data, String key) {
        Component msg = Component.translatable("message.basenexus.aria.milestone." + key);
        for (ServerPlayer sp : sl.getServer().getPlayerList().getPlayers()) {
            sp.displayClientMessage(msg, false);
            sp.level().playSound(null, sp.blockPosition(), SoundEvents.BEACON_AMBIENT, SoundSource.VOICE, 0.5F, 1.35F);
        }
    }

    private static void tickMilestones(MinecraftServer server, PrologueSavedData data) {
        for (ServerPlayer sp : server.getPlayerList().getPlayers()) {
            if (!(sp.level() instanceof ServerLevel sl)) continue;
            // 1. Return to Site-01 Crater
            if (data.getState() == PrologueSavedData.State.ESCAPED
                    && !data.getCraterCenter().equals(BlockPos.ZERO)
                    && sl.dimension().location().equals(data.getDimensionId())
                    && sp.blockPosition().distSqr(data.getCraterCenter()) <= 36.0D * 36.0D) {
                if (data.markMilestoneReturnCrater()) {
                    triggerMilestoneRadio(sl, data, "crater_return");
                }
            }
            // 2. Enter Lost Cities dimension
            if ("lostcities:lostcity".equals(sl.dimension().location().toString())) {
                if (data.markMilestoneLostCities()) {
                    triggerMilestoneRadio(sl, data, "lost_cities");
                }
            }
            // 3. First player-owned T3+ Base Core online
            for (com.basenexus.block.BaseCoreBlockEntity core : com.basenexus.block.BaseCoreRegistry.getCores(sl)) {
                if (!core.isFacilityLocked() && !core.isBreachedRuin() && core.getTier() >= 3
                        && core.getBlockPos().distSqr(sp.blockPosition()) <= 48.0D * 48.0D) {
                    if (data.markMilestoneFirstT3()) {
                        triggerMilestoneRadio(sl, data, "first_t3");
                    }
                    break;
                }
            }
        }
    }

    // V22: All mid-play automatic straggler teleports removed! Players walk and explore freely.

    private static void tickCraterHeat(ServerLevel sl, PrologueSavedData data, long gameTime) {
        BlockPos crater = data.getCraterCenter();
        double cx = crater.getX() + 0.5D;
        double cy = crater.getY() + 1.0D;
        double cz = crater.getZ() + 0.5D;
        boolean doBurnTick = (gameTime % 60L == 0L); // fair 1.0F / 3s only inside < 8m core

        boolean anyoneClose = false;
        for (ServerPlayer sp : sl.players()) {
            if (sp.getY() < data.getSurfaceY() - 4.0D) continue;
            double dist = Math.hypot(sp.getX() - cx, sp.getZ() - cz);
            if (dist <= 42.0D) anyoneClose = true;
            if (dist > 34.0D || sp.isSpectator()) continue;

            if (dist <= 11.0D) {
                if (!sp.isCreative()) {
                    ColdSweatCompat.applyOverheatWave(sp, 0.72F);
                    if (doBurnTick && dist < 8.0D && !sp.fireImmune()) {
                        sp.hurt(sl.damageSources().hotFloor(), 1.0F);
                    }
                }
                PrologueMeltdownDirector.emitEffectPlayer(sl, sp, "heat_core", 28, 1.0F);
            } else if (dist <= 22.0D) {
                if (!sp.isCreative()) {
                    ColdSweatCompat.applyOverheatWave(sp, 0.45F);
                }
                PrologueMeltdownDirector.emitEffectPlayer(sl, sp, "heat_critical", 28, 0.95F);
            } else {
                if (!sp.isCreative()) {
                    ColdSweatCompat.applyOverheatWave(sp, 0.20F);
                }
                PrologueMeltdownDirector.emitEffectPlayer(sl, sp, "heat_caution", 28, 0.45F);
            }
        }
        if (anyoneClose && sl.isLoaded(crater)) {
            sl.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, cx, cy + 1.0D, cz, 4, 5.0D, 1.2D, 5.0D, 0.03D);
            sl.sendParticles(ParticleTypes.WHITE_ASH, cx, cy + 2.0D, cz, 8, 8.0D, 2.0D, 8.0D, 0.01D);
        }
    }

    /**
     * V25.1: Subtle long-distance smoldering crater plume beckoning escaped players back to Site-01.
     */
    private static void tickCraterSmokePlume(ServerLevel sl, PrologueSavedData data) {
        BlockPos crater = data.getCraterCenter();
        if (!sl.isLoaded(crater)) return;
        double cx = crater.getX() + 0.5D;
        double cy = Math.max(crater.getY(), data.getSurfaceY()) + 2.0D;
        double cz = crater.getZ() + 0.5D;
        for (ServerPlayer sp : sl.players()) {
            double dist = Math.hypot(sp.getX() - cx, sp.getZ() - cz);
            if (dist > 144.0D) continue;
            sl.sendParticles(sp, ParticleTypes.CAMPFIRE_SIGNAL_SMOKE, true,
                    cx, cy + 2.0D, cz, 3, 2.4D, 1.8D, 2.4D, 0.045D);
            sl.sendParticles(sp, ParticleTypes.LARGE_SMOKE, true,
                    cx, cy + 0.5D, cz, 3, 3.0D, 1.0D, 3.0D, 0.025D);
            sl.sendParticles(sp, ParticleTypes.FLAME, true,
                    cx, cy, cz, 2, 2.2D, 0.5D, 2.2D, 0.01D);
        }
    }

    /**
     * V23 Strict Site-01 chunk spawn whitelist (#196 #2):
     * Blocks unwhitelisted natural Mob spawns inside active Site-01 bounds (+4m margin)
     * WITHOUT touching bullets, items, XP orbs, lightning, drones, or loaded-from-disk entities!
     */
    private static boolean isBlockedSite01Spawn(ServerLevel sl, BlockPos pos, MobSpawnType spawnType, net.minecraft.world.entity.Entity entity) {
        if (!PrologueSavedData.isPrologueActive(sl)) return false;
        PrologueSavedData data = PrologueSavedData.get(sl);
        if (!data.hasBounds() || !sl.dimension().location().equals(data.getDimensionId())) return false;
        if (!data.getSectorBounds().inflate(4.0D).contains(pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D)) {
            return false;
        }
        if (spawnType == MobSpawnType.COMMAND || spawnType == MobSpawnType.SPAWN_EGG) {
            return false;
        }
        if (entity != null) {
            var tags = entity.getTags();
            if (tags.contains(EasyNpcCompat.BASENEXUS_NPC_TAG)
                    || tags.contains(EasyNpcCompat.AEGIS_GUARD_TAG)
                    || tags.contains(EasyNpcCompat.GUARD_NPC_TAG)
                    || tags.contains(SporeBridgeCompat.PROLOGUE_WAVE_TAG)) {
                return false;
            }
        }
        return true;
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public void onMobSpawnPositionCheck(MobSpawnEvent.PositionCheck event) {
        if (!(event.getLevel() instanceof ServerLevel sl)) return;
        BlockPos pos = BlockPos.containing(event.getX(), event.getY(), event.getZ());
        if (isBlockedSite01Spawn(sl, pos, event.getSpawnType(), event.getEntity())) {
            event.setResult(MobSpawnEvent.PositionCheck.Result.FAIL);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public void onFinalizeSpawn(FinalizeSpawnEvent event) {
        if (!(event.getLevel() instanceof ServerLevel sl)) return;
        BlockPos pos = BlockPos.containing(event.getX(), event.getY(), event.getZ());
        if (isBlockedSite01Spawn(sl, pos, event.getSpawnType(), event.getEntity())) {
            event.setSpawnCancelled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public void onLivingIncomingDamage(LivingIncomingDamageEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer sp) || !(sp.level() instanceof ServerLevel sl)) return;
        if (!PrologueSavedData.isPrologueActive(sl)) return;
        PrologueSavedData data = PrologueSavedData.get(sl);
        if (data.getState() == PrologueSavedData.State.LOBBY
                || data.getState() == PrologueSavedData.State.GENERATING) {
            event.setCanceled(true);
            return;
        }
        BlockPos decon = data.getDeconControllerPos();
        if (!decon.equals(BlockPos.ZERO) && sp.blockPosition().distSqr(decon) <= 6.25D) {
            // Zero damage of ANY kind (suffocation/inWall/magic/mob) inside the Site-01 Decon Chamber!
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getLevel() instanceof ServerLevel sl) || !(event.getEntity() instanceof ServerPlayer sp)) return;
        PrologueSavedData data = PrologueSavedData.get(sl);
        if (!data.isActiveRun()) return;

        BlockPos pos = event.getPos();
        ItemStack held = event.getItemStack();

        // 1. Seed-Zero Vault pedestal 2.5s pickup cinematic!
        if (pos.equals(data.getSeedZeroPedestalPos())
                || sl.getBlockState(pos).is(BaseNexusMod.SEED_ZERO_PEDESTAL_BLOCK.get())) {
            if (!data.isCasePickedUp()) {
                claimSeedZeroFromPedestal(sl, sp, pos);
            }
            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.CONSUME);
            return;
        }

        // 2. Thermal cutter cuts welded bolts with 0 durability cost
        if (data.getDeconWeldBoltPositions().contains(pos) && held.getItem() instanceof ThermalCutterItem) {
            if (tryCutWeldBolt(sl, sp, pos)) {
                event.setCanceled(true);
                event.setCancellationResult(InteractionResult.CONSUME);
            }
            return;
        }

        // 3. Decon airlock controller
        if (pos.equals(data.getDeconControllerPos())) {
            if (held.getItem() instanceof HackingDeviceItem) {
                if (!data.isDeconHacked()) {
                    data.setDeconHacked(true);
                    sl.playSound(null, pos, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 1.0F, 1.4F);
                    sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, pos.getX() + 0.5D, pos.getY() + 1.0D, pos.getZ() + 0.5D,
                            18, 0.4, 0.4, 0.4, 0.08);
                    sp.displayClientMessage(Component.translatable("message.basenexus.prologue.decon_hacked"), true);
                    if (data.getDeconBoltsCutCount() >= data.getDeconWeldBoltPositions().size()) {
                        PrologueMeltdownDirector.unlockDeconAirlock(sl, data);
                    }
                }
                event.setCanceled(true);
                event.setCancellationResult(InteractionResult.CONSUME);
            } else if (!data.isDeconUnlocked() && !data.isDeconBypassActive()) {
                data.setDeconBypassActive(true);
                sp.displayClientMessage(Component.translatable("message.basenexus.prologue.decon_bypass_start"), false);
                event.setCanceled(true);
                event.setCancellationResult(InteractionResult.CONSUME);
            }
        }
    }

    @SubscribeEvent
    public void onItemToss(ItemTossEvent event) {
        if (!(event.getPlayer() instanceof ServerPlayer sp) || !(sp.level() instanceof ServerLevel sl)) return;
        if (!PrologueSavedData.isPrologueActive(sl)) return;
        ItemStack stack = event.getEntity().getItem();
        if (stack.getItem() instanceof SeedZeroCaseItem) {
            event.setCanceled(true);
            sp.getInventory().add(stack.copy());
            sp.inventoryMenu.broadcastChanges();
            sp.displayClientMessage(Component.translatable("message.basenexus.seed_zero.soulbound"), true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onLivingDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer sp) || !(sp.level() instanceof ServerLevel sl)) return;
        if (!PrologueSavedData.isPrologueActive(sl)) return;
        List<ItemStack> saved = new ArrayList<>();
        Inventory inv = sp.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            saved.add(inv.getItem(i).copy());
        }
        DEATH_INV_SNAPSHOT.put(sp.getUUID(), saved);
    }

    @SubscribeEvent
    public void onLivingDrops(LivingDropsEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer sp) || !(sp.level() instanceof ServerLevel sl)) return;
        if (!PrologueSavedData.isPrologueActive(sl)) return;
        event.setCanceled(true);
    }

    @SubscribeEvent
    public void onPlayerClone(PlayerEvent.Clone event) {
        if (!event.isWasDeath() || !(event.getEntity() instanceof ServerPlayer newPlayer)) return;
        List<ItemStack> saved = DEATH_INV_SNAPSHOT.remove(newPlayer.getUUID());
        if (saved != null) {
            Inventory inv = newPlayer.getInventory();
            for (int i = 0; i < Math.min(inv.getContainerSize(), saved.size()); i++) {
                inv.setItem(i, saved.get(i));
            }
            newPlayer.inventoryMenu.broadcastChanges();
        }
    }

    @SubscribeEvent
    public void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer sp) || !(sp.level() instanceof ServerLevel sl)) return;
        PrologueSavedData data = PrologueSavedData.get(sl);
        if (!data.isActiveRun()) return;
        BlockPos cp = data.getCheckpointPos(data.getCheckpoint());
        sp.teleportTo(sl, cp.getX() + 0.5D, cp.getY(), cp.getZ() + 0.5D, -90.0F, 0.0F);
        sp.fallDistance = 0.0F;
        sp.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 60, 4, false, false));
        syncAvatarFlags(sl, sp, data);
        if (data.isCasePickedUp()) ensureSeedZeroCase(sp, data);
        sp.displayClientMessage(Component.translatable("message.basenexus.prologue.respawned"), true);
    }

    @SubscribeEvent
    public void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer sp) || !(sp.level() instanceof ServerLevel sl)) return;
        PrologueSavedData data = PrologueSavedData.get(sl);

        // First-join WorldStartChoiceScreen modal!
        if (data.isStartChoicePending()) {
            PrologueMeltdownDirector.emitWorldStartChoice(sl, sp);
            return;
        }

        PrologueMeltdownDirector.emitPdaDormant(sl, sp, PrologueSavedData.isPdaAiDormant(sl));
        if (data.getState() == PrologueSavedData.State.ESCAPED) {
            PrologueMeltdownDirector.emitCraterVaultSync(sl, sp, data);
            syncAvatarFlags(sl, sp, data);
            return;
        }
        if (!data.isActiveRun()) return;

        data.addParticipant(sp.getUUID());
        if (!data.hasPlayerCallsign(sp.getUUID())) {
            data.setPlayerCallsign(sp.getUUID(), sp.getGameProfile().getName());
        }
        if (data.getState() == PrologueSavedData.State.LOBBY && !data.isStructurePlaced()) {
            // V28.1: Pre-generation E4MC Co-op Lobby — hold friend safely in place and auto-open lobby!
            data.markReady(sp.getUUID(), false);
            sp.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 120, 4, false, false));
            sp.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 120, 10, false, false));
            PrologueMeltdownDirector.emitLobbySync(sl, data);
            PrologueMeltdownDirector.emitLobbySyncTo(sl, data, sp, true);
            PrologueMeltdownDirector.emitCraterVaultSync(sl, sp, data);
            return;
        }
        BlockPos cp = data.getCheckpointPos(data.getCheckpoint());
        sp.teleportTo(sl, cp.getX() + 0.5D, cp.getY(), cp.getZ() + 0.5D, -90.0F, 0.0F);
        sp.fallDistance = 0.0F;
        sp.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 60, 4, false, false));

        if (data.getState() != PrologueSavedData.State.LOBBY && !data.hasClaimedKit(sp.getUUID())) {
            TacticalLockerBlockEntity.grantRoleKit(sp, LockerRole.SOLO_OVERRIDE, data);
            data.markKitClaimed(sp.getUUID(), PrologueSavedData.Role.SOLO_OVERRIDE);
        } else if (data.getState() == PrologueSavedData.State.LOBBY) {
            data.setWearingCryoSuit(sp.getUUID(), true);
        }
        syncAvatarFlags(sl, sp, data);
        if (data.isCasePickedUp()) ensureSeedZeroCase(sp, data);
        PrologueMeltdownDirector.emitLobbySync(sl, data);
        PrologueMeltdownDirector.emitCraterVaultSync(sl, sp, data);
    }

    @SubscribeEvent
    public void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer sp) || !(sp.level() instanceof ServerLevel sl)) return;
        PrologueSavedData data = PrologueSavedData.get(sl);
        if (!data.isActiveRun()) return;

        int remaining = 0;
        for (ServerPlayer other : getOnlineParticipants(sl, data)) {
            if (!other.getUUID().equals(sp.getUUID())) remaining++;
        }
        if (remaining <= 1) {
            data.setPartnerDisconnected(true);
            data.setDeconBypassActive(true);
            for (ServerPlayer other : getOnlineParticipants(sl, data)) {
                if (!other.getUUID().equals(sp.getUUID())) {
                    other.displayClientMessage(Component.translatable("message.basenexus.prologue.partner_dc_bypass"), false);
                }
            }
        }
    }

    @SubscribeEvent
    public void onExplosionStart(ExplosionEvent.Start event) {
        if (!(event.getLevel() instanceof ServerLevel sl)) return;
        BlockPos expPos = BlockPos.containing(event.getExplosion().center());
        if (PrologueSavedData.isInsideActiveSector01(sl, expPos)) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onBlockBreak(BlockEvent.BreakEvent event) {
        if (!(event.getLevel() instanceof ServerLevel sl)) return;
        if (!(event.getPlayer() instanceof ServerPlayer sp) || sp.isCreative()) return;
        BlockPos pos = event.getPos();
        if (!PrologueSavedData.isInsideActiveSector01(sl, pos)) return;

        PrologueSavedData data = PrologueSavedData.get(sl);
        if (data.getDeconWeldBoltPositions().contains(pos)) {
            sp.displayClientMessage(Component.translatable("message.basenexus.prologue.use_thermal_cutter"), true);
            event.setCanceled(true);
            return;
        }
        if (pos.equals(data.getSeedZeroPedestalPos())) {
            event.setCanceled(true);
            return;
        }
        BlockState state = event.getState();
        if (state.is(Blocks.GLASS) || state.is(Blocks.LIGHT_BLUE_STAINED_GLASS) || state.is(Blocks.RED_STAINED_GLASS)
                || state.is(Blocks.IRON_BLOCK) || state.is(Blocks.WHITE_CONCRETE) || state.is(Blocks.GRAY_CONCRETE)
                || state.is(Blocks.DEEPSLATE_BRICKS) || state.is(Blocks.DEEPSLATE_TILES)
                || state.is(BaseNexusMod.SHIELD_GATE_BLOCK.get())
                || state.is(BaseNexusMod.PROLOGUE_BULKHEAD_DOOR_BLOCK.get())
                || state.is(BaseNexusMod.DECON_CHAMBER_BLOCK.get())
                || state.is(BaseNexusMod.CRYO_POD_BLOCK.get())
                || state.is(BaseNexusMod.TACTICAL_LOCKER_BLOCK.get())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onServerStopping(net.neoforged.neoforge.event.server.ServerStoppingEvent event) {
        com.basenexus.world.DropPodDirector.clearCooldowns();
    }
}
