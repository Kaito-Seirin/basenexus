package com.basenexus.prologue;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.BaseCoreBlockEntity;
import com.basenexus.block.SelfDestructSequence;
import com.basenexus.block.ShieldGateBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import javax.annotation.Nullable;
import java.util.List;
import java.util.function.Consumer;

/**
 * Dedicated Aegis-Nexus Site-01 7-minute (8400t, configurable 300-600s) Prologue Escape Director (V16.1).
 * COMPLETELY SEPARATE from SelfDestructSequence.java!
 *
 * Drives deterministic scripted beats + active EasyNPC/TaCZ guard combat ticks:
 *   1. Cryo-Ward 4.5s wakeup -> Locker Wing 2.2s fade-to-black -> Lab Seed-Zero Vault 2.5s pickup
 *   2. T-06:20 Observation Gallery skylight crack + ShieldGate slam behind squad
 *   3. T-04:10 Decon Airlock rolling light-wave + red strobes + glitch duel intercom
 *   4. T-01:45 Sealed Cargo Airlock Lift rumble -> warp to East Defense Surface Exit
 *   5. T-00:00 1.2s whiteout/tinnitus silence -> delayed shockwave + half-destroyed/half-infected ruin!
 *
 * ZERO client imports! All NPC/subtitle/waypoint/avatar/effect hooks are cleanly decoupled.
 */
public final class PrologueMeltdownDirector {
    public static final int DEFAULT_DURATION_TICKS = PrologueSavedData.DEFAULT_MELTDOWN_TICKS; // 8400t (420s)
    public static final int DECON_BYPASS_TICKS = 240;     // 12s manual bypass when solo/DC
    public static final int LIFT_RIDE_TICKS = 120;        // 6s sealed airlock rumble
    public static final int WHITEOUT_SILENCE_TICKS = 24;  // 1.2s ringing silence before shockwave

    // Subtitle / voice cue IDs (matched to #89 Colab T4 A.R.I.A. + V15.1 clips!)
    public static final String CUE_CRYO_WAKE = "aria_immunity_wake";
    public static final String CUE_LOCKER_DRESSED = "aria_locker_dressed";
    public static final String CUE_BREACH_ALERT = "aria_t5_breach";
    public static final String CUE_GLASS_BULKHEAD = "prologue_glass_bulkhead";
    public static final String CUE_DECON_GLITCH = "prologue_decon_glitch";
    public static final String CUE_LIFT_WARNING = "prologue_lift_warning";
    public static final String CUE_FINAL_10S = "prologue_final_10s";
    public static final String CUE_SEED_ZERO_PICKUP = "aria_seed_zero_pickup";
    public static final String CUE_ARIA_TRANSFER = "aria_core_t0_transfer";
    public static final String MUSIC_ESCAPE = "prologue_meltdown_escape";

    @FunctionalInterface
    public interface CueListener {
        void onCue(ServerLevel level, ServerPlayer target, String cueId, String speakerTag, int colorRgb, int durationMs);
    }

    @FunctionalInterface
    public interface CallsignCueListener {
        void onCallsignCue(ServerLevel level, ServerPlayer target, String cueId, String callsignKey, String displayName);
    }

    @FunctionalInterface
    public interface EffectListener {
        void onEffect(ServerLevel level, ServerPlayer target, String effectId, int durationTicks, float intensity);
    }

    @FunctionalInterface
    public interface LobbySyncListener {
        void onLobbySync(ServerLevel level, PrologueSavedData data, float genProgress);
    }

    @FunctionalInterface
    public interface CraterVaultSyncListener {
        void onCraterVaultSync(ServerLevel level, ServerPlayer target, BlockPos vaultPos);
    }

    @FunctionalInterface
    public interface WorldStartSyncListener {
        void onWorldStartSync(ServerLevel level, ServerPlayer target, String defaultCallsign);
    }

    @FunctionalInterface
    public interface WaypointSyncListener {
        void onWaypointSync(ServerLevel level, ServerPlayer target, String labelKey, @Nullable BlockPos pos, int colorRgb);
    }

    @FunctionalInterface
    public interface AvatarSyncListener {
        void onAvatarSync(ServerLevel level, ServerPlayer target, java.util.UUID subjectUuid, boolean wearingCryoSuit, boolean carryingBackCase);
    }

    @FunctionalInterface
    public interface PdaDormantSyncListener {
        void onPdaDormantSync(ServerLevel level, ServerPlayer target, boolean dormant);
    }

    @FunctionalInterface
    public interface NpcSpawnHook {
        boolean spawnPitGuard(ServerLevel level, BlockPos pos, float yaw, String label);
    }

    @Nullable private static CueListener cueListener;
    @Nullable private static CallsignCueListener callsignCueListener;
    @Nullable private static EffectListener effectListener;
    @Nullable private static LobbySyncListener lobbySyncListener;
    @Nullable private static CraterVaultSyncListener craterVaultSyncListener;
    @Nullable private static WorldStartSyncListener worldStartSyncListener;
    @Nullable private static WaypointSyncListener waypointSyncListener;
    @Nullable private static AvatarSyncListener avatarSyncListener;
    @Nullable private static PdaDormantSyncListener pdaDormantSyncListener;
    @Nullable private static NpcSpawnHook npcSpawnHook;
    @Nullable private static Consumer<ServerLevel> guardTickHook;
    private static boolean galleryOverlookVisited = false;

    private PrologueMeltdownDirector() {}

    public static void resetRuntimeState() {
        galleryOverlookVisited = false;
    }

    public static void setCueListener(@Nullable CueListener l) { cueListener = l; }
    public static void setCallsignCueListener(@Nullable CallsignCueListener l) { callsignCueListener = l; }
    public static void setEffectListener(@Nullable EffectListener l) { effectListener = l; }
    public static void setLobbySyncListener(@Nullable LobbySyncListener l) { lobbySyncListener = l; }
    public static void setCraterVaultSyncListener(@Nullable CraterVaultSyncListener l) { craterVaultSyncListener = l; }
    public static void setWorldStartSyncListener(@Nullable WorldStartSyncListener l) { worldStartSyncListener = l; }
    public static void setWaypointSyncListener(@Nullable WaypointSyncListener l) { waypointSyncListener = l; }
    public static void setAvatarSyncListener(@Nullable AvatarSyncListener l) { avatarSyncListener = l; }
    public static void setPdaDormantSyncListener(@Nullable PdaDormantSyncListener l) { pdaDormantSyncListener = l; }
    public static void setNpcSpawnHook(@Nullable NpcSpawnHook h) { npcSpawnHook = h; }
    public static void setGuardTickHook(@Nullable Consumer<ServerLevel> hook) { guardTickHook = hook; }

    public static void emitLobbySync(ServerLevel sl, PrologueSavedData data) {
        sendLobbySyncDirect(sl, data, null, false);
    }

    public static void emitLobbySyncTo(ServerLevel sl, PrologueSavedData data, ServerPlayer target, boolean forceAutoOpen) {
        sendLobbySyncDirect(sl, data, target, forceAutoOpen);
    }

    private static void sendLobbySyncDirect(ServerLevel sl, PrologueSavedData data,
                                            @Nullable ServerPlayer onlyTarget, boolean forceAutoOpen) {
        List<ServerPlayer> players = PrologueEvents.getOnlineParticipants(sl, data);
        List<com.basenexus.network.NexusPackets.PrologueLobbyPlayer> entries = new java.util.ArrayList<>(players.size());
        for (ServerPlayer p : players) {
            boolean isHost = p.hasPermissions(2)
                    || (data.getHostUuid() != null && data.getHostUuid().equals(p.getUUID()));
            String callsign = data.getPlayerCallsign(p.getUUID(), p.getGameProfile().getName());
            entries.add(new com.basenexus.network.NexusPackets.PrologueLobbyPlayer(
                    p.getUUID(), p.getGameProfile().getName(), callsign, data.isReady(p.getUUID()), isHost));
        }
        boolean defaultAutoOpen = data.getState() == PrologueSavedData.State.LOBBY && data.getLobbyTicks() <= 5;
        String stateName = data.getState().name();
        float progress = data.getBuildProgress();
        if (onlyTarget != null) {
            boolean isHost = onlyTarget.hasPermissions(2)
                    || (data.getHostUuid() != null && data.getHostUuid().equals(onlyTarget.getUUID()));
            net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(onlyTarget,
                    new com.basenexus.network.NexusPackets.PrologueLobbySyncPayload(
                            stateName, progress, entries, isHost, forceAutoOpen || defaultAutoOpen));
            return;
        }
        for (ServerPlayer p : players) {
            boolean isHost = p.hasPermissions(2)
                    || (data.getHostUuid() != null && data.getHostUuid().equals(p.getUUID()));
            net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(p,
                    new com.basenexus.network.NexusPackets.PrologueLobbySyncPayload(
                            stateName, progress, entries, isHost, defaultAutoOpen));
        }
    }

    public static void emitCraterVaultSync(ServerLevel sl, ServerPlayer player, PrologueSavedData data) {
        BlockPos vault = data.getCraterVaultPos();
        if (craterVaultSyncListener != null && !vault.equals(BlockPos.ZERO)) {
            craterVaultSyncListener.onCraterVaultSync(sl, player, vault);
        }
    }

    public static void emitWorldStartChoice(ServerLevel sl, ServerPlayer player) {
        if (worldStartSyncListener != null) {
            worldStartSyncListener.onWorldStartSync(sl, player, player.getGameProfile().getName());
        }
    }

    public static void emitWaypoint(ServerLevel sl, ServerPlayer player, String labelKey, @Nullable BlockPos pos, int colorRgb) {
        if (waypointSyncListener != null) {
            waypointSyncListener.onWaypointSync(sl, player, labelKey, pos, colorRgb);
        }
    }

    public static void emitAvatarSync(ServerLevel sl, ServerPlayer target, java.util.UUID subjectUuid,
                                      boolean wearingCryoSuit, boolean carryingBackCase) {
        if (avatarSyncListener != null) {
            avatarSyncListener.onAvatarSync(sl, target, subjectUuid, wearingCryoSuit, carryingBackCase);
        }
    }

    public static void emitPdaDormant(ServerLevel sl, ServerPlayer target, boolean dormant) {
        if (pdaDormantSyncListener != null) {
            pdaDormantSyncListener.onPdaDormantSync(sl, target, dormant);
        }
    }

    public static void emitEffectPlayer(ServerLevel sl, ServerPlayer target, String effectId, int durationTicks, float intensity) {
        if (effectListener != null) {
            effectListener.onEffect(sl, target, effectId, durationTicks, intensity);
        }
    }

    public static void emitEffectAll(ServerLevel sl, PrologueSavedData data, String effectId, int durationTicks, float intensity) {
        for (ServerPlayer sp : PrologueEvents.getOnlineParticipants(sl, data)) {
            emitEffectPlayer(sl, sp, effectId, durationTicks, intensity);
        }
    }

    public static void emitSfx(ServerLevel sl, @Nullable ServerPlayer player, String soundPath, BlockPos pos) {
        SoundEvent se = BuiltInRegistries.SOUND_EVENT
                .getOptional(ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, soundPath))
                .orElse(null);
        if (se != null) {
            sl.playSound(null, pos, se, SoundSource.BLOCKS, 1.0F, 1.0F);
        }
    }

    public static void emitCuePlayer(ServerLevel sl, ServerPlayer sp, String cueId, String speakerTag, int colorRgb, int durationMs) {
        if (cueListener != null) {
            cueListener.onCue(sl, sp, cueId, speakerTag, colorRgb, durationMs);
        } else {
            BuiltInRegistries.SOUND_EVENT
                    .getOptional(ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, cueId))
                    .ifPresent(se -> sl.playSound(null, sp.blockPosition(), se, SoundSource.VOICE, 1.0F, 1.0F));
            sp.displayClientMessage(Component.translatable("subtitle.basenexus.prologue." + cueId), false);
        }
    }

    public static void emitCallsignCueAll(ServerLevel sl, PrologueSavedData data, String cueId, String speakerTag, int colorRgb, int durationMs) {
        List<ServerPlayer> players = PrologueEvents.getOnlineParticipants(sl, data);
        if (players.isEmpty()) return;
        if (players.size() == 1) {
            ServerPlayer sp = players.get(0);
            String key = data.getPlayerCallsign(sp.getUUID(), sp.getGameProfile().getName());
            String name = formatCallsignDisplay(key, sp.getGameProfile().getName());
            if (callsignCueListener != null) {
                callsignCueListener.onCallsignCue(sl, sp, cueId, key, name);
            } else {
                emitCuePlayer(sl, sp, cueId, speakerTag, colorRgb, durationMs);
            }
            return;
        }
        String squadKey = data.resolveSquadCallsignKey(players);
        String squadName = formatCallsignDisplay(squadKey, "Specialists");
        for (ServerPlayer sp : players) {
            if (callsignCueListener != null) {
                callsignCueListener.onCallsignCue(sl, sp, cueId, squadKey, squadName);
            } else {
                emitCuePlayer(sl, sp, cueId, speakerTag, colorRgb, durationMs);
            }
        }
    }

    public static void emitCueAll(ServerLevel sl, PrologueSavedData data, String cueId, String speakerTag, int colorRgb, int durationMs) {
        for (ServerPlayer sp : PrologueEvents.getOnlineParticipants(sl, data)) {
            emitCuePlayer(sl, sp, cueId, speakerTag, colorRgb, durationMs);
        }
    }

    public static void emitAriaTransfer(ServerLevel sl, ServerPlayer sp, PrologueSavedData data) {
        emitPdaDormant(sl, sp, false);
        String key = data.getPlayerCallsign(sp.getUUID(), sp.getGameProfile().getName());
        String name = formatCallsignDisplay(key, sp.getGameProfile().getName());
        if (callsignCueListener != null) {
            callsignCueListener.onCallsignCue(sl, sp, CUE_ARIA_TRANSFER, key, name);
        } else {
            emitCuePlayer(sl, sp, CUE_ARIA_TRANSFER, "FACILITY", 0x2EE6FF, 12200);
        }
        sp.displayClientMessage(Component.translatable("message.basenexus.aria.transferred"), false);
    }

    private static String formatCallsignDisplay(String callsignKey, String fallback) {
        return switch (callsignKey == null ? "" : callsignKey) {
            case "kaito" -> "Kaito";
            case "nikita" -> "Nikita";
            case "kaito_nikita" -> "Kaito & Nikita";
            case "specialists" -> "Specialists";
            default -> (fallback == null || fallback.isBlank()) ? "Specialist" : fallback;
        };
    }

    public static void spawnCourtyardGuards(ServerLevel sl, PrologueSavedData data) {
        // V23: Strict tiered gating — never spawn surface battle while squad is still on B2!
        if (data.getSurfaceStage() < 2 || data.isSurfaceBattleSpawned()) return;
        BlockPos corePos = resolvePrologueT5Pos(data);
        int aliveCount = countLiveAegisGuards(sl, corePos, 56.0D);
        int needed = Math.max(0, 14 - aliveCount);
        if (needed > 0 && sl.isLoaded(corePos)) {
            int spawned = com.basenexus.compat.EasyNpcCompat.spawnCourtyardDefensePerimeter(sl, corePos, needed).size();
            data.setSurfaceGuardsSpawnedCount(aliveCount + Math.max(0, spawned));
        }
        data.setSurfaceBattleSpawned(true);
        if (npcSpawnHook == null) return;
        List<BlockPos> guards = data.getEastGuardSpawnPoints();
        for (int i = 0; i < guards.size(); i++) {
            BlockPos gp = guards.get(i);
            if (!sl.isLoaded(gp)) continue;
            // Only fill Checkpoint Alpha / interior spots via hook (surface perimeter handled above)
            if (gp.getY() >= data.getSurfaceY() - 2) continue;
            net.minecraft.world.phys.AABB occBox = new net.minecraft.world.phys.AABB(gp).inflate(2.6D, 2.0D, 2.6D);
            boolean occupied = !sl.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class, occBox,
                    e -> e.isAlive() && isTaggedAegisGuard(e)).isEmpty();
            if (occupied) continue;
            npcSpawnHook.spawnPitGuard(sl, gp, 90.0F, "Aegis Sec-" + (i + 1));
        }
    }

    private static boolean isTaggedAegisGuard(net.minecraft.world.entity.LivingEntity e) {
        var tags = e.getTags();
        return tags.contains(com.basenexus.compat.EasyNpcCompat.AEGIS_GUARD_TAG)
                || tags.contains(com.basenexus.compat.EasyNpcCompat.GUARD_NPC_TAG)
                || tags.contains(com.basenexus.compat.EasyNpcCompat.BASENEXUS_NPC_TAG);
    }

    private static int countLiveAegisGuards(ServerLevel sl, BlockPos center, double radius) {
        net.minecraft.world.phys.AABB box = new net.minecraft.world.phys.AABB(center).inflate(radius, 12.0D, radius);
        return sl.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class, box,
                e -> e.isAlive() && !e.isRemoved() && isTaggedAegisGuard(e)).size();
    }

    /**
     * V22: Immediately unlocks ALL Site-01 escape bulkheads when Seed-Zero is picked up,
     * with clear green sparks, chime, and chat feedback.
     */
    public static void unlockEscapeBulkheads(ServerLevel sl, PrologueSavedData data) {
        BlockPos[] gates = new BlockPos[]{
                data.getGalleryGatePos(),
                data.getDeconGatePos(),
                data.getSurfaceGatePos()
        };
        boolean unlockedAny = false;
        for (BlockPos gp : gates) {
            if (gp == null || gp.equals(BlockPos.ZERO) || !sl.isLoaded(gp)) continue;
            if (sl.getBlockEntity(gp) instanceof com.basenexus.block.PrologueBulkheadDoorBlockEntity bh) {
                if (bh.isLocked()) {
                    bh.unlockWithFeedback();
                    unlockedAny = true;
                }
            } else if (sl.getBlockEntity(gp) instanceof ShieldGateBlockEntity gate) {
                gate.setAutoModeRemote(false);
                gate.setOpenRemote(true);
                unlockedAny = true;
            }
        }
        if (unlockedAny) {
            for (ServerPlayer sp : PrologueEvents.getOnlineParticipants(sl, data)) {
                sp.displayClientMessage(Component.translatable("message.basenexus.bulkhead.unlocked"), false);
            }
        }
    }

    public static void startMeltdown(ServerLevel sl, PrologueSavedData data) {
        if (data.getState() == PrologueSavedData.State.MELTDOWN) return;
        PrologueStructurePlacer.finalizePlacedBlockEntities(sl, data);
        galleryOverlookVisited = false;
        data.setState(PrologueSavedData.State.MELTDOWN);
        data.setMeltdownTicksRemaining(data.getMeltdownDurationTicks());
        data.setBreachAlertSent(true);

        // V23: surface stays eerily SILENT (surfaceStage = 0) while players are still on B2!
        activatePrologueT5Dome(sl, data);
        emitCallsignCueAll(sl, data, CUE_BREACH_ALERT, "ALLIED", 0x2EE6FF, 13300);
        // V27: MusicDirectorClient now handles seamless looping prologue_meltdown_escape OST
        emitEffectAll(sl, data, "meltdown_alarm", 60, 0.7F);
        flipStrobesRed(sl, data, true);
        // Point players cleanly to the next objective (Seed-Zero Case if not yet picked up, else Exit!)
        for (ServerPlayer sp : PrologueEvents.getOnlineParticipants(sl, data)) {
            if (!data.isCasePickedUp()) {
                emitWaypoint(sl, sp, "waypoint.basenexus.seed_zero_case", data.getSeedZeroPedestalPos(), 0xFFB020);
            } else if (!data.isGalleryTriggered()) {
                emitWaypoint(sl, sp, "waypoint.basenexus.gallery",
                        data.getCheckpointPos(PrologueSavedData.Checkpoint.GALLERY), 0xFFB020);
            } else {
                emitWaypoint(sl, sp, "waypoint.basenexus.exit", data.getDeconControllerPos(), 0x28E08B);
            }
        }
        emitLobbySync(sl, data);
    }

    private static void emitSfxMusicAll(ServerLevel sl, PrologueSavedData data, String musicId) {
        SoundEvent se = BuiltInRegistries.SOUND_EVENT
                .getOptional(ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, musicId))
                .orElse(null);
        for (ServerPlayer sp : PrologueEvents.getOnlineParticipants(sl, data)) {
            if (se != null) {
                sl.playSound(null, sp.blockPosition(), se, SoundSource.MUSIC, 0.65F, 1.0F);
            } else {
                sl.playSound(null, sp.blockPosition(), SoundEvents.WITHER_SPAWN, SoundSource.BLOCKS, 0.65F, 0.55F);
            }
        }
    }

    public static void tick(ServerLevel sl, PrologueSavedData data) {
        if (data.getState() != PrologueSavedData.State.MELTDOWN) return;

        // Tick live Aegis-Nexus guards firing TaCZ weapons at Virex Spore waves!
        if (guardTickHook != null) {
            guardTickHook.accept(sl);
        }

        // Delayed 1.2s whiteout/tinnitus silence -> supersonic shockwave + half-destroyed/half-infected ruin!
        if (data.isDetonationTriggered()) {
            int delay = data.getWhiteoutDelayTicks();
            if (delay > 0) {
                data.setWhiteoutDelayTicks(delay - 1);
                return;
            }
            if (!data.isCraterShellStarted()) {
                fireDelayedShockwaveAndCrater(sl, data);
            }
            return;
        }

        int rem = data.getMeltdownTicksRemaining() - 1;
        data.setMeltdownTicksRemaining(rem);

        List<ServerPlayer> players = PrologueEvents.getOnlineParticipants(sl, data);
        int dur = Math.max(1, data.getMeltdownDurationTicks());
        int tGallery = scaledTick(dur, 380); // default T-06:20
        int tDecon   = scaledTick(dur, 250); // default T-04:10
        int tLift    = scaledTick(dur, 105); // default T-01:45
        int tWarn90  = scaledTick(dur, 90);  // default T-01:30

        if (rem % 20 == 0) {
            flipStrobesRed(sl, data, (rem / 20) % 2 == 0);
            int sec = Math.max(0, rem / 20);
            Component timerMsg = Component.translatable("hud.basenexus.prologue.timer",
                    String.format("%02d:%02d", sec / 60, sec % 60));
            for (ServerPlayer sp : players) {
                sp.displayClientMessage(timerMsg, true);
            }
        }

        // V23 Tiered surface pacing (0=SILENT -> 1=GALLERY_TEASE -> 2=FULL_BATTLE, monotonic!)
        int curStage = data.getSurfaceStage();
        if (curStage == 0 && rem % 120 == 0) {
            for (ServerPlayer sp : players) {
                sl.playSound(null, sp.blockPosition(), SoundEvents.WARDEN_HEARTBEAT, SoundSource.AMBIENT, 0.35F, 0.45F);
            }
        }
        boolean anyOnSurface = players.stream().anyMatch(p -> p.getY() >= data.getSurfaceY() - 3.0D);
        if (anyOnSurface && curStage < 2) {
            data.advanceSurfaceStage(2);
            spawnCourtyardGuards(sl, data);
        }

        // Beat 1 — Observation Gallery skylight crack + ShieldGate slam (advances surfaceStage -> 1!)
        BlockPos galleryPos = data.getCheckpointPos(PrologueSavedData.Checkpoint.GALLERY);
        int galZ = data.getGalleryGatePos().getZ();
        boolean playerAtGallery = players.stream().anyMatch(p ->
                p.blockPosition().distSqr(galleryPos) <= 100.0D);
        boolean playerInGallery = playerAtGallery || players.stream().anyMatch(p ->
                p.getY() < data.getSurfaceY() - 3 && p.getZ() <= galZ + 2);
        if (!data.isGalleryTriggered() && (rem <= tGallery || playerInGallery)) {
            triggerGalleryShow(sl, data);
        }
        if (data.isGalleryTriggered()) {
            tickGalleryShow(sl, data, players);
        }

        // Beat 2 — Decon Airlock rolling light-wave + glitch duel
        int deconX = data.getDeconControllerPos().getX();
        boolean playerInDecon = players.stream().anyMatch(p ->
                p.getY() < data.getSurfaceY() - 3 && p.getX() >= deconX - 4);
        if (!galleryOverlookVisited && data.isCasePickedUp() && !data.isDeconTriggered()
                && (playerAtGallery || playerInDecon)) {
            galleryOverlookVisited = true;
            for (ServerPlayer sp : players) {
                emitWaypoint(sl, sp, "waypoint.basenexus.exit", data.getDeconControllerPos(), 0x28E08B);
            }
        }
        if (!data.isDeconTriggered() && (rem <= tDecon || playerInDecon)) {
            triggerDeconBeat(sl, data);
        }
        if (data.isDeconTriggered()) {
            tickDeconBeat(sl, data, players);
        }

        // Beat 3 — Sealed Cargo Airlock Lift -> ONLY triggered when player physically enters Lift chamber!
        int liftX = data.getLiftBottomAnchor().getX();
        int liftZ = data.getLiftBottomAnchor().getZ();
        boolean playerInLift = players.stream().anyMatch(p ->
                p.getY() < data.getSurfaceY() - 3
                        && Math.abs(p.getX() - (liftX + 0.5D)) <= 5.5D
                        && Math.abs(p.getZ() - (liftZ + 0.5D)) <= 5.5D);
        if (!data.isLiftTriggered() && playerInLift) {
            triggerLiftBeat(sl, data);
        }
        if (!data.isLiftWarningSent() && rem <= tWarn90) {
            data.setLiftWarningSent(true);
            shatterPrologueT5Dome(sl, data);
            emitCueAll(sl, data, CUE_LIFT_WARNING, "ALLIED", 0x2EE6FF, 8900);
        }
        // Active visible cyan T5 dome + gradual Spore tendril breach (T-05:00 -> T-01:30)!
        if (rem > tWarn90) {
            tickPrologueDomeAndTendrils(sl, data, rem, dur, tWarn90);
        }
        if (data.isLiftTriggered() && !data.isLiftWarped()) {
            tickLiftSequence(sl, data, players);
        }

        // Beat 4 — East Surface Exit Lockdown + accelerate timer so nobody waits awkwardly
        if (data.isLiftWarped() && !data.isSurfaceLocked()) {
            BlockPos sg = data.getSurfaceGatePos();
            boolean anyOutside = players.stream().anyMatch(p -> p.getX() >= sg.getX() + 1 && p.getY() >= sg.getY() - 2);
            if (anyOutside || rem <= 100) {
                lockSurfaceAndGrantCore(sl, data, players);
                if (rem > 300) {
                    data.setMeltdownTicksRemaining(300);
                    rem = 300;
                }
            }
        }

        if (!data.isFinal10sSent() && rem <= 200) {
            data.setFinal10sSent(true);
            emitCueAll(sl, data, CUE_FINAL_10S, "PROTOMIND", 0xFF3B4E, 8600);
            emitEffectAll(sl, data, "camera_shake", 70, 0.85F);
            BlockPos crater = data.getCraterCenter();
            if (sl.isLoaded(crater)) {
                sl.playSound(null, crater, SoundEvents.GLASS_BREAK, SoundSource.HOSTILE, 3.0F, 0.48F);
                sl.playSound(null, crater, SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.HOSTILE, 2.8F, 0.52F);
                spawnMeltdownLightning(sl, crater.getX() + 0.5D, crater.getY() + 2.0D, crater.getZ() + 0.5D);
                spawnMeltdownRing(sl, crater.getX() + 0.5D, crater.getY() + 2.0D, crater.getZ() + 0.5D, 18.0D, 24, 0.18D);
            }
        }

        // Mirror escalating Infected/Virex meltdown VFX during final T-90s..T-00s!
        if (rem > 0 && rem <= tWarn90) {
            tickFinalMeltdownVfx(sl, data, players, rem, tWarn90);
        }

        if (rem <= 0) {
            data.setDetonationTriggered(true);
            data.setWhiteoutDelayTicks(WHITEOUT_SILENCE_TICKS);
            emitEffectAll(sl, data, "whiteout_tinnitus", WHITEOUT_SILENCE_TICKS + 10, 1.0F);
            for (ServerPlayer sp : players) {
                sp.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, WHITEOUT_SILENCE_TICKS + 6, 0, false, false));
            }
        }
    }

    public static void skipToNextBeat(ServerLevel sl, PrologueSavedData data) {
        if (!data.isGalleryTriggered()) {
            triggerGalleryShow(sl, data);
        } else if (!data.isDeconTriggered()) {
            triggerDeconBeat(sl, data);
        } else if (!data.isDeconUnlocked()) {
            unlockDeconAirlock(sl, data);
        } else if (!data.isLiftWarped()) {
            triggerLiftBeat(sl, data);
            warpPlayersToSurface(sl, data, PrologueEvents.getOnlineParticipants(sl, data));
        } else if (!data.isDetonationTriggered()) {
            data.setMeltdownTicksRemaining(20);
        }
    }

    private static void triggerGalleryShow(ServerLevel sl, PrologueSavedData data) {
        data.setGalleryTriggered(true);
        data.setGalleryBeatTimer(0);
        data.advanceCheckpoint(PrologueSavedData.Checkpoint.GALLERY);
        // V23: Stage 1 GALLERY_TEASE (flares + distant volleys + preview Spore wave <= 6!)
        data.advanceSurfaceStage(1);
        BlockPos core = resolvePrologueT5Pos(data);
        if (sl.isLoaded(core)) {
            sl.playSound(null, core, SoundEvents.FIREWORK_ROCKET_LAUNCH, SoundSource.HOSTILE, 2.2F, 0.72F);
            sl.sendParticles(ParticleTypes.END_ROD, core.getX() - 10.0D, core.getY() + 12.0D, core.getZ() + 0.5D, 24, 3.0D, 3.0D, 3.0D, 0.14D);
            sl.sendParticles(ParticleTypes.FLAME, core.getX() - 14.0D, core.getY() + 10.0D, core.getZ() + 4.0D, 18, 2.5D, 2.0D, 2.5D, 0.10D);
        }
        emitCueAll(sl, data, CUE_GLASS_BULKHEAD, "ALLIED_TO_PROTOMIND", 0xFF3B4E, 9800);
        BlockPos galleryPos = data.getCheckpointPos(PrologueSavedData.Checkpoint.GALLERY);
        List<ServerPlayer> participants = PrologueEvents.getOnlineParticipants(sl, data);
        boolean anyAtGallery = participants.stream().anyMatch(p ->
                p.blockPosition().distSqr(galleryPos) <= 100.0D);
        if (anyAtGallery || data.isDeconTriggered()) {
            galleryOverlookVisited = true;
            for (ServerPlayer sp : participants) {
                emitWaypoint(sl, sp, "waypoint.basenexus.exit", data.getDeconControllerPos(), 0x28E08B);
            }
        } else if (data.isCasePickedUp()) {
            for (ServerPlayer sp : participants) {
                emitWaypoint(sl, sp, "waypoint.basenexus.gallery", galleryPos, 0xFFB020);
            }
        }
    }

    private static void tickGalleryShow(ServerLevel sl, PrologueSavedData data, List<ServerPlayer> players) {
        int t = data.getGalleryBeatTimer() + 1;
        data.setGalleryBeatTimer(t);

        if (t >= 240 && !data.isGalleryGlassCracked()) {
            data.setGalleryGlassCracked(true);
            for (BlockPos gp : data.getGalleryGlassPositions()) {
                if (sl.isLoaded(gp)) {
                    Block crack = ((gp.getX() + gp.getZ()) % 2 == 0)
                            ? Blocks.RED_STAINED_GLASS
                            : Blocks.IRON_BARS;
                    sl.setBlock(gp, crack.defaultBlockState(), Block.UPDATE_CLIENTS);
                }
            }
            sl.playSound(null, data.getGalleryGatePos(), SoundEvents.GLASS_BREAK, SoundSource.BLOCKS, 1.8F, 0.55F);
            emitEffectAll(sl, data, "camera_shake", 25, 0.65F);
        }

        if (t >= 260 && !data.isGalleryGateSlammed()) {
            data.setGalleryGateSlammed(true);
            BlockPos gg = data.getGalleryGatePos();
            if (sl.isLoaded(gg)) {
                if (sl.getBlockEntity(gg) instanceof com.basenexus.block.PrologueBulkheadDoorBlockEntity bh) {
                    // V22: NEVER re-lock escape bulkhead after Seed-Zero pickup!
                    if (data.isCasePickedUp()) {
                        bh.setLocked(false);
                    } else {
                        bh.setOpenRemote(false);
                    }
                } else if (sl.getBlockEntity(gg) instanceof ShieldGateBlockEntity gate && !data.isCasePickedUp()) {
                    gate.setOpenRemote(false);
                }
            }
            sl.playSound(null, gg, SoundEvents.IRON_DOOR_CLOSE, SoundSource.BLOCKS, 1.5F, 0.6F);
        }
    }

    private static void triggerDeconBeat(ServerLevel sl, PrologueSavedData data) {
        data.setDeconTriggered(true);
        data.setDeconLightWaveTicks(0);
        data.advanceCheckpoint(PrologueSavedData.Checkpoint.DECON);
        emitCueAll(sl, data, CUE_DECON_GLITCH, "GLITCH_DUEL", 0xFF3B4E, 11800);
        flipStrobesRed(sl, data, true);

        if (data.isPartnerDisconnected() || PrologueEvents.getOnlineParticipants(sl, data).size() <= 1) {
            data.setDeconBypassActive(true);
        }
    }

    private static void tickDeconBeat(ServerLevel sl, PrologueSavedData data, List<ServerPlayer> players) {
        int wave = data.getDeconLightWaveTicks();
        if (wave <= 45) {
            List<BlockPos> lamps = data.getDeconCeilingLampPositions();
            int idx = wave / 8;
            if (wave % 8 == 0 && idx < lamps.size()) {
                BlockPos lp = lamps.get(lamps.size() - 1 - idx);
                if (sl.isLoaded(lp)) {
                    sl.setBlock(lp, Blocks.RED_STAINED_GLASS.defaultBlockState(), Block.UPDATE_CLIENTS);
                    sl.playSound(null, lp, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.9F, 0.45F);
                }
            }
            data.setDeconLightWaveTicks(wave + 1);
        }

        if (data.isDeconUnlocked()) return;

        boolean boltsReady = data.getDeconBoltsCutCount() >= Math.max(1, data.getDeconWeldBoltPositions().size());
        if (boltsReady && data.isDeconHacked()) {
            unlockDeconAirlock(sl, data);
            return;
        }

        if (data.isDeconBypassActive()) {
            int bt = data.getDeconBypassTicks() + 1;
            data.setDeconBypassTicks(bt);
            if (bt % 20 == 0 && bt < DECON_BYPASS_TICKS) {
                int leftSec = (DECON_BYPASS_TICKS - bt) / 20;
                Component msg = Component.translatable("message.basenexus.prologue.decon_bypass_progress", leftSec);
                for (ServerPlayer sp : players) {
                    sp.displayClientMessage(msg, true);
                }
            }
            if (bt >= DECON_BYPASS_TICKS) {
                unlockDeconAirlock(sl, data);
            }
        }
    }

    public static void unlockDeconAirlock(ServerLevel sl, PrologueSavedData data) {
        if (data.isDeconUnlocked()) return;
        data.setDeconUnlocked(true);
        BlockPos dg = data.getDeconGatePos();
        if (sl.isLoaded(dg)) {
            if (sl.getBlockEntity(dg) instanceof com.basenexus.block.PrologueBulkheadDoorBlockEntity bh) {
                bh.setLocked(false);
                bh.setOpen(true);
                bh.unlockWithFeedback();
            } else if (sl.getBlockEntity(dg) instanceof ShieldGateBlockEntity gate) {
                gate.setOpenRemote(true);
            }
        }
        sl.playSound(null, dg, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 1.3F, 1.2F);
        for (ServerPlayer sp : PrologueEvents.getOnlineParticipants(sl, data)) {
            sp.displayClientMessage(Component.translatable("message.basenexus.prologue.decon_unlocked"), false);
            emitWaypoint(sl, sp, "waypoint.basenexus.exit", data.getLiftBottomAnchor(), 0x28E08B);
        }
    }

    private static void triggerLiftBeat(ServerLevel sl, PrologueSavedData data) {
        data.setLiftTriggered(true);
        data.setLiftSequenceTicks(0);
        data.advanceCheckpoint(PrologueSavedData.Checkpoint.LIFT);
        // V23: Entering Lift triggers Stage 2 FULL_BATTLE reveal on the surface!
        data.advanceSurfaceStage(2);
        spawnCourtyardGuards(sl, data);

        if (!data.isLiftWarningSent()) {
            data.setLiftWarningSent(true);
            emitCueAll(sl, data, CUE_LIFT_WARNING, "ALLIED", 0x2EE6FF, 8900);
        }

        // Seal lift entry doorway cleanly (along Z axis for east-facing lift)
        BlockPos barrier = data.getLiftEntryBarrierAnchor();
        for (int dz = -1; dz <= 1; dz++) {
            for (int dy = 0; dy <= 2; dy++) {
                BlockPos bp = barrier.offset(0, dy, dz);
                if (sl.isLoaded(bp)) {
                    sl.setBlock(bp, Blocks.IRON_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
                }
            }
        }
        sl.playSound(null, barrier, SoundEvents.IRON_DOOR_CLOSE, SoundSource.BLOCKS, 1.6F, 0.55F);
    }

    private static void tickLiftSequence(ServerLevel sl, PrologueSavedData data, List<ServerPlayer> players) {
        int t = data.getLiftSequenceTicks() + 1;
        data.setLiftSequenceTicks(t);

        BlockPos bot = data.getLiftBottomAnchor();
        if (t % 12 == 0) {
            sl.playSound(null, bot, SoundEvents.WARDEN_HEARTBEAT, SoundSource.BLOCKS, 1.4F, 0.85F + (t / (float) LIFT_RIDE_TICKS) * 0.45F);
            emitEffectAll(sl, data, "camera_shake", 16, 0.35F + (t / (float) LIFT_RIDE_TICKS) * 0.5F);
            sl.sendParticles(ParticleTypes.PORTAL, bot.getX() + 0.5D, bot.getY() + 0.4D, bot.getZ() + 0.5D,
                    12, 1.4, 1.6, 1.4, 0.08);
        }
        if (t == 80) {
            BlockPos hatch = data.getLiftHatchPos();
            sl.playSound(null, hatch, SoundEvents.ZOMBIE_BREAK_WOODEN_DOOR, SoundSource.BLOCKS, 1.4F, 0.65F);
            sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, hatch.getX() + 0.5D, hatch.getY() - 0.3D, hatch.getZ() + 0.5D,
                    24, 1.0, 0.25, 1.0, 0.14);
        }
        if (t >= LIFT_RIDE_TICKS) {
            warpPlayersToSurface(sl, data, players);
        }
    }

    private static void warpPlayersToSurface(ServerLevel sl, PrologueSavedData data, List<ServerPlayer> players) {
        if (data.isLiftWarped()) return;
        data.setLiftWarped(true);
        data.advanceCheckpoint(PrologueSavedData.Checkpoint.SURFACE);

        BlockPos bot = data.getLiftBottomAnchor();
        BlockPos top = data.getLiftTopAnchor();
        for (int i = 0; i < players.size(); i++) {
            ServerPlayer sp = players.get(i);
            // V22: only transition players physically standing inside the sealed Cargo Lift chamber!
            boolean insideLift = sp.getY() < data.getSurfaceY() - 3
                    && Math.abs(sp.getX() - (bot.getX() + 0.5D)) <= 7.5D
                    && Math.abs(sp.getZ() - (bot.getZ() + 0.5D)) <= 7.5D;
            if (!insideLift) continue;
            double oz = (i % 2 == 0 ? -0.6D : 0.6D) * (players.size() > 1 ? 1.0D : 0.0D);
            sp.teleportTo(sl, top.getX() + 0.5D, top.getY(), top.getZ() + 0.5D + oz, -90.0F, 0.0F);
            sp.fallDistance = 0.0F;
            sp.addEffect(new MobEffectInstance(MobEffects.DAMAGE_RESISTANCE, 60, 4, false, false));
            sp.displayClientMessage(Component.translatable("message.basenexus.prologue.surface_reached"), false);
            emitWaypoint(sl, sp, "waypoint.basenexus.exit", data.getSurfaceGatePos(), 0x28E08B);
        }
        sl.playSound(null, top, SoundEvents.IRON_DOOR_OPEN, SoundSource.BLOCKS, 1.2F, 0.85F);
    }

    private static void lockSurfaceAndGrantCore(ServerLevel sl, PrologueSavedData data, List<ServerPlayer> players) {
        data.setSurfaceLocked(true);
        BlockPos sg = data.getSurfaceGatePos();
        if (sl.isLoaded(sg)) {
            if (sl.getBlockEntity(sg) instanceof com.basenexus.block.PrologueBulkheadDoorBlockEntity bh) {
                bh.setOpenRemote(false);
            } else if (sl.getBlockEntity(sg) instanceof ShieldGateBlockEntity gate) {
                gate.setOpenRemote(false);
            }
        }
        sl.playSound(null, sg, SoundEvents.IRON_DOOR_CLOSE, SoundSource.BLOCKS, 1.6F, 0.6F);
        for (ServerPlayer sp : players) {
            emitWaypoint(sl, sp, "", null, 0);
        }
    }

    private static void fireDelayedShockwaveAndCrater(ServerLevel sl, PrologueSavedData data) {
        BlockPos crater = data.getCraterCenter();
        double cx = crater.getX() + 0.5D;
        double cy = crater.getY() + 2.0D;
        double cz = crater.getZ() + 0.5D;
        List<ServerPlayer> players = PrologueEvents.getOnlineParticipants(sl, data);

        SoundEvent boom = BuiltInRegistries.SOUND_EVENT
                .getOptional(ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "shockwave_boom"))
                .orElse(SoundEvents.GENERIC_EXPLODE.value());
        sl.playSound(null, crater, boom, SoundSource.BLOCKS, 4.0F, 0.52F);
        sl.playSound(null, crater, SoundEvents.ENDER_DRAGON_DEATH, SoundSource.HOSTILE, 3.8F, 0.48F);
        sl.playSound(null, crater, SoundEvents.WITHER_DEATH, SoundSource.HOSTILE, 3.4F, 0.58F);
        sl.playSound(null, crater, SoundEvents.WARDEN_SONIC_BOOM, SoundSource.HOSTILE, 3.2F, 0.55F);
        emitEffectAll(sl, data, "shockwave_shake", 75, 1.0F);

        if (sl.isLoaded(crater)) {
            sl.sendParticles(ParticleTypes.SONIC_BOOM, cx, cy, cz, 28, 8.0D, 4.5D, 8.0D, 0.0D);
            sl.sendParticles(ParticleTypes.EXPLOSION_EMITTER, cx, cy, cz, 30, 9.0D, 4.0D, 9.0D, 0.0D);
            sl.sendParticles(ParticleTypes.DRAGON_BREATH, cx, cy, cz, 120, 9.0D, 5.0D, 9.0D, 0.28D);
            sl.sendParticles(ParticleTypes.CRIMSON_SPORE, cx, cy, cz, 140, 10.5D, 5.5D, 10.5D, 0.24D);
            sl.sendParticles(ParticleTypes.PORTAL, cx, cy, cz, 100, 8.5D, 4.5D, 8.5D, 0.40D);
            sl.sendParticles(ParticleTypes.FLAME, cx, cy, cz, 110, 9.0D, 4.0D, 9.0D, 0.28D);
            sl.sendParticles(ParticleTypes.CAMPFIRE_SIGNAL_SMOKE, cx, cy + 4.0D, cz, 45, 7.0D, 5.0D, 7.0D, 0.08D);
            spawnMeltdownColumn(sl, cx, cy, cz, 64, 4);
            spawnMeltdownRing(sl, cx, cy, cz, 14.0D, 28, 0.20D);
            spawnMeltdownRing(sl, cx, cy + 1.5D, cz, 26.0D, 36, 0.26D);
            spawnMeltdownRing(sl, cx, cy + 3.0D, cz, 38.0D, 44, 0.30D);
            spawnMeltdownLightning(sl, cx, cy, cz);
            for (int li = 0; li < 10; li++) {
                double ang = (Math.PI * 2.0D * li) / 10.0D;
                spawnMeltdownLightning(sl, cx + Math.cos(ang) * (14.0D + (li % 2) * 10.0D), cy,
                        cz + Math.sin(ang) * (14.0D + (li % 2) * 10.0D));
            }
        }

        for (int i = 0; i < 36; i++) {
            double ang = (Math.PI * 2.0D * i) / 36.0D;
            double rx = cx + Math.cos(ang) * 16.0D;
            double rz = cz + Math.sin(ang) * 16.0D;
            if (!sl.isLoaded(BlockPos.containing(rx, cy, rz))) continue;
            sl.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, rx, cy, rz, 3, 0.6, 0.8, 0.6, 0.04);
            sl.sendParticles(ParticleTypes.CLOUD, rx, cy - 0.5D, rz, 2, 0.8, 0.4, 0.8, 0.08);
        }

        // V28: IMMEDIATELY destroy T5 core + clear 5x5x5 module frames + zero dome/FE!
        BlockPos corePos = resolvePrologueT5Pos(data);
        if (sl.isLoaded(corePos) && sl.getBlockEntity(corePos) instanceof BaseCoreBlockEntity t5) {
            t5.forceDestroyedRuin();
        }
        if (sl.isLoaded(corePos)) {
            BlockState air = Blocks.AIR.defaultBlockState();
            BlockState slag = BaseNexusMod.VITRIFIED_CRATER_SLAG_BLOCK.get().defaultBlockState();
            for (int dx = -2; dx <= 2; dx++) {
                for (int dy = 0; dy <= 4; dy++) {
                    for (int dz = -2; dz <= 2; dz++) {
                        if (dx == 0 && dy == 0 && dz == 0) continue;
                        BlockPos fp = corePos.offset(dx, dy, dz);
                        if (!sl.isLoaded(fp)) continue;
                        BlockState cur = sl.getBlockState(fp);
                        if (cur.is(BaseNexusMod.NEXUS_DUMMY_BLOCK.get())) {
                            if (sl.getBlockEntity(fp) != null) sl.removeBlockEntity(fp);
                            BlockState repl = (dy == 0 && (Math.abs(dx) + Math.abs(dz)) <= 2) ? slag : air;
                            sl.setBlock(fp, repl, Block.UPDATE_CLIENTS);
                        }
                    }
                }
            }
        }
        // Convert live surface defenders into static lootable fallen_soldier_block corpses!
        if (sl.isLoaded(corePos)) {
            List<com.basenexus.compat.EasyNpcCompat.FallenGuardSpot> fallenSpots =
                    com.basenexus.compat.EasyNpcCompat.convertSurfaceGuardsToFallen(sl, corePos, 10);
            for (com.basenexus.compat.EasyNpcCompat.FallenGuardSpot spot : fallenSpots) {
                if (!sl.isLoaded(spot.pos())) continue;
                com.basenexus.block.FallenSoldierBlock.SoldierVariant variant = switch (spot.role()) {
                    case "breacher" -> com.basenexus.block.FallenSoldierBlock.SoldierVariant.BREACHER;
                    case "officer" -> com.basenexus.block.FallenSoldierBlock.SoldierVariant.OFFICER;
                    default -> com.basenexus.block.FallenSoldierBlock.SoldierVariant.RIFLEMAN;
                };
                net.minecraft.core.Direction face = net.minecraft.core.Direction.Plane.HORIZONTAL.getRandomDirection(sl.random);
                sl.setBlock(spot.pos(), BaseNexusMod.FALLEN_SOLDIER_BLOCK.get().defaultBlockState()
                        .setValue(com.basenexus.block.FallenSoldierBlock.FACING, face)
                        .setValue(com.basenexus.block.FallenSoldierBlock.VARIANT, variant)
                        .setValue(com.basenexus.block.FallenSoldierBlock.LOOTED, false), Block.UPDATE_CLIENTS);
            }
            // V28.1 P1 #5: Only discard Aegis guards, Spore/Hordes/Enemy mobs, and untamed wild animals —
            // strictly spare Players, Villagers, NexusDrones, ArkTurrets, and tamed pets!
            net.minecraft.world.phys.AABB wipeBox = new net.minecraft.world.phys.AABB(corePos).inflate(70.0D, 48.0D, 70.0D);
            double rSq = 70.0D * 70.0D;
            List<net.minecraft.world.entity.LivingEntity> survivors = sl.getEntitiesOfClass(
                    net.minecraft.world.entity.LivingEntity.class, wipeBox,
                    e -> {
                        if (e.isRemoved() || e.blockPosition().distSqr(corePos) > rSq) return false;
                        if (e instanceof net.minecraft.world.entity.player.Player) return false;
                        if (e instanceof net.minecraft.world.entity.npc.Villager) return false;
                        if (e instanceof com.basenexus.entity.NexusDroneEntity) return false;
                        if (e instanceof com.basenexus.entity.ArkTurretEntity) return false;
                        if (e instanceof net.minecraft.world.entity.TamableAnimal ta && ta.isTame()) return false;
                        return com.basenexus.compat.EasyNpcCompat.isAegisGuard(e)
                                || com.basenexus.compat.ModIntegrations.isSporeEntity(e)
                                || com.basenexus.compat.ModIntegrations.isHordeEntity(e)
                                || e instanceof net.minecraft.world.entity.monster.Enemy
                                || e instanceof net.minecraft.world.entity.animal.Animal;
                    });
            for (net.minecraft.world.entity.LivingEntity entity : survivors) {
                entity.discard();
            }
        }

        // Start chunk-keyed half-destroyed / half-infected complex ruin!
        PrologueStructurePlacer.startCraterShell(sl, data);

        // Mark intact Site-01 interior bulkheads as UNPOWERED_JAMMED for return pry-open!
        for (BlockPos bp : new BlockPos[]{data.getGalleryGatePos(), data.getDeconGatePos(), data.getSurfaceGatePos()}) {
            if (bp != null && !bp.equals(BlockPos.ZERO) && sl.isLoaded(bp)
                    && sl.getBlockEntity(bp) instanceof com.basenexus.block.PrologueBulkheadDoorBlockEntity bh) {
                bh.setUnpoweredJammed(true);
            }
        }

        data.setState(PrologueSavedData.State.ESCAPED);
        for (ServerPlayer sp : players) {
            PrologueEvents.restoreStashedInventory(sp);
            emitCraterVaultSync(sl, sp, data);
            emitWaypoint(sl, sp, "", null, 0);
            sp.displayClientMessage(Component.translatable("message.basenexus.prologue.escaped"), false);
        }
        emitLobbySync(sl, data);
    }

    private static void tickFinalMeltdownVfx(ServerLevel sl, PrologueSavedData data, List<ServerPlayer> players,
                                             int rem, int tWarn90) {
        int span = Math.max(1, tWarn90);
        float prog = Math.min(1.0F, Math.max(0.0F, 1.0F - (rem / (float) span)));
        int stage = (rem <= 200 ? 4 : (rem <= 600 ? 3 : (rem <= 1200 ? 2 : 1)));
        int beatPeriod = (rem <= 200 ? 6 : (rem <= 600 ? 10 : (rem <= 1200 ? 16 : 20)));
        if (rem % beatPeriod != 0) return;

        BlockPos crater = data.getCraterCenter();
        double cx = crater.getX() + 0.5D;
        double cy = crater.getY() + 2.0D;
        double cz = crater.getZ() + 0.5D;
        boolean craterLoaded = sl.isLoaded(crater);

        if (craterLoaded) {
            spawnMeltdownColumn(sl, cx, cy, cz, 22 + stage * 6, stage >= 3 ? 2 : 1);
            spawnMeltdownRing(sl, cx, cy, cz, 6.0D + stage * 2.5D, 12 + stage * 4, 0.08D + stage * 0.03D);
            sl.sendParticles(ParticleTypes.FLAME, cx, cy, cz, 6 + stage * 5, 2.5D, 2.5D, 2.5D, 0.08D);
            sl.sendParticles(ParticleTypes.LARGE_SMOKE, cx, cy + 2.0D, cz, 5 + stage * 4, 3.0D, 2.8D, 3.0D, 0.05D);
            if (stage >= 3 && (rem % (beatPeriod * 3) == 0)) {
                double rx = (sl.random.nextDouble() - 0.5D) * 28.0D;
                double rz = (sl.random.nextDouble() - 0.5D) * 28.0D;
                BlockPos arcPos = BlockPos.containing(cx + rx, cy, cz + rz);
                if (sl.isLoaded(arcPos)) {
                    spawnMeltdownLightning(sl, cx + rx, cy, cz + rz);
                    sl.sendParticles(ParticleTypes.EXPLOSION, cx + rx, cy + 1.0D, cz + rz, 1, 0.5D, 0.5D, 0.5D, 0.0D);
                }
            }
        }

        // Tremors & bass rumble heard/felt by escaping players even when moving toward East exit!
        float hbVol = 1.0F + prog * 1.4F;
        float hbPitch = 0.58F + prog * 0.72F;
        for (ServerPlayer sp : players) {
            sl.playSound(null, sp.blockPosition(), SoundEvents.WARDEN_HEARTBEAT, SoundSource.HOSTILE, hbVol, hbPitch);
            if (stage >= 2 && (rem % (beatPeriod * 2) == 0)) {
                sl.playSound(null, sp.blockPosition(), SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.HOSTILE, 1.3F + prog * 0.8F, 0.50F + prog * 0.35F);
            }
        }
        if (stage >= 2 || (rem % 40 == 0)) {
            emitEffectAll(sl, data, "camera_shake", 14 + stage * 4, 0.22F + prog * 0.68F);
        }
        if (rem == 600) {
            for (ServerPlayer sp : players) {
                sl.playSound(null, sp.blockPosition(), SoundEvents.WARDEN_SONIC_BOOM, SoundSource.HOSTILE, 2.2F, 0.56F);
            }
            emitEffectAll(sl, data, "camera_shake", 50, 0.68F);
        }
    }

    private static void spawnMeltdownLightning(ServerLevel sl, double x, double y, double z) {
        LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(sl);
        if (bolt != null) {
            bolt.moveTo(x, y, z);
            bolt.setVisualOnly(true);
            sl.addFreshEntity(bolt);
        }
    }

    private static void spawnMeltdownRing(ServerLevel sl, double cx, double cy, double cz, double radius, int points, double speed) {
        for (int i = 0; i < points; i++) {
            double ang = (Math.PI * 2.0D * i) / points;
            double rx = cx + Math.cos(ang) * radius;
            double rz = cz + Math.sin(ang) * radius;
            sl.sendParticles(ParticleTypes.CRIMSON_SPORE, rx, cy + 0.5D, rz, 2, 0.4D, 0.4D, 0.4D, speed);
            sl.sendParticles(ParticleTypes.DRAGON_BREATH, rx, cy + 0.8D, rz, 1, 0.3D, 0.3D, 0.3D, speed * 0.7D);
            if ((i & 1) == 0) {
                sl.sendParticles(ParticleTypes.PORTAL, rx, cy + 0.6D, rz, 2, 0.35D, 0.5D, 0.35D, speed * 1.4D);
            }
        }
    }

    private static void spawnMeltdownColumn(ServerLevel sl, double cx, double cy, double cz, int height, int density) {
        for (int dy = 2; dy <= height; dy += 4) {
            double y = cy + dy;
            sl.sendParticles(ParticleTypes.DRAGON_BREATH, cx, y, cz, density * 2, 1.0D, 1.0D, 1.0D, 0.05D);
            sl.sendParticles(ParticleTypes.CRIMSON_SPORE, cx, y, cz, density * 2, 1.2D, 1.2D, 1.2D, 0.07D);
            sl.sendParticles(ParticleTypes.PORTAL, cx, y, cz, density, 0.8D, 1.0D, 0.8D, 0.16D);
        }
    }

    private static BlockPos resolvePrologueT5Pos(PrologueSavedData data) {
        BlockPos p = data.getCoreT5Pos();
        return (p != null && !p.equals(BlockPos.ZERO)) ? p : data.getCraterCenter();
    }

    private static void activatePrologueT5Dome(ServerLevel sl, PrologueSavedData data) {
        BlockPos corePos = resolvePrologueT5Pos(data);
        if (!sl.isLoaded(corePos)) return;
        if (sl.getBlockEntity(corePos) instanceof BaseCoreBlockEntity t5) {
            t5.setPrologueShieldState(true, 1.0F, 0x00E5FF);
        }
    }

    private static void tickPrologueDomeAndTendrils(ServerLevel sl, PrologueSavedData data,
                                                    int rem, int dur, int tWarn90) {
        BlockPos corePos = resolvePrologueT5Pos(data);
        if (!sl.isLoaded(corePos)) return;

        int tTendrilStart = scaledTick(dur, 300); // T-05:00
        int tWarningTint  = scaledTick(dur, 120); // T-02:00
        double cx = corePos.getX() + 0.5D;
        double cy = corePos.getY() + 2.0D;
        double cz = corePos.getZ() + 0.5D;
        double domeR = 26.0D;

        if (sl.getBlockEntity(corePos) instanceof BaseCoreBlockEntity t5) {
            domeR = Math.min(34.0D, Math.max(18.0D, t5.getShieldRadius() * 0.65D));
            if (rem % 20 == 0) {
                float frac = 1.0F;
                if (rem <= tTendrilStart) {
                    float span = Math.max(1.0F, (float) (tTendrilStart - tWarn90));
                    float prog = Math.min(1.0F, Math.max(0.0F, (tTendrilStart - rem) / span));
                    frac = 1.0F - 0.80F * prog; // degrade 1.0 -> 0.20 before T-01:30 shatter
                }
                int color = (rem <= tWarningTint) ? 0xB832FF : 0x00E5FF;
                t5.setPrologueShieldState(true, frac, color);
                // Cyan perimeter shimmer particles along visible courtyard dome
                for (int i = 0; i < 16; i++) {
                    double ang = (Math.PI * 2.0D * i) / 16.0D + (rem * 0.01D);
                    double sx = cx + Math.cos(ang) * domeR;
                    double sz = cz + Math.sin(ang) * domeR;
                    if (sl.isLoaded(BlockPos.containing(sx, cy, sz))) {
                        sl.sendParticles(ParticleTypes.END_ROD, sx, cy + 1.5D, sz, 1, 0.2D, 0.6D, 0.2D, 0.02D);
                    }
                }
            }
        }

        // Mid-countdown (T-05:00 -> T-01:30): crimson Spore tendrils climb from West Breach toward dome!
        if (rem <= tTendrilStart && rem % 15 == 0) {
            float span = Math.max(1.0F, (float) (tTendrilStart - tWarn90));
            float prog = Math.min(1.0F, Math.max(0.0F, (tTendrilStart - rem) / span));
            int tendrils = 2 + Math.round(prog * 3.0F);
            for (int ti = 0; ti < tendrils; ti++) {
                double spreadZ = (ti - (tendrils - 1) * 0.5D) * 5.5D;
                double impactX = cx - domeR * Math.cos(spreadZ / Math.max(1.0D, domeR));
                double impactZ = cz + spreadZ;
                double impactY = cy + 1.5D + prog * 9.0D;
                // Climbing tendril path from West Breach ground inward to dome rim
                for (int s = 0; s <= 4; s++) {
                    double u = s / 4.0D;
                    double tx = (impactX - 10.0D * (1.0D - u));
                    double ty = (cy - 1.0D) + (impactY - (cy - 1.0D)) * u;
                    double tz = impactZ + Math.sin(u * Math.PI + ti) * 1.1D;
                    if (!sl.isLoaded(BlockPos.containing(tx, ty, tz))) continue;
                    sl.sendParticles(ParticleTypes.CRIMSON_SPORE, tx, ty, tz, 3, 0.35D, 0.35D, 0.35D, 0.03D);
                    if (s >= 2) {
                        sl.sendParticles(ParticleTypes.MYCELIUM, tx, ty, tz, 2, 0.3D, 0.3D, 0.3D, 0.01D);
                    }
                    if (s == 4) {
                        sl.sendParticles(ParticleTypes.DRAGON_BREATH, tx, ty, tz, 3, 0.3D, 0.3D, 0.3D, 0.05D);
                        sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, tx, ty, tz, 8, 0.5D, 0.7D, 0.5D, 0.16D);
                        sl.sendParticles(ParticleTypes.FLAME, tx, ty, tz, 3, 0.35D, 0.35D, 0.35D, 0.05D);
                    }
                }
            }
            if (rem % 45 == 0) {
                BlockPos rimPos = BlockPos.containing(cx - domeR, cy + 2.0D, cz);
                if (sl.isLoaded(rimPos)) {
                    sl.playSound(null, rimPos, SoundEvents.SHIELD_BLOCK, SoundSource.HOSTILE, 1.4F, 0.62F + prog * 0.35F);
                }
            }
        }
    }

    private static void shatterPrologueT5Dome(ServerLevel sl, PrologueSavedData data) {
        BlockPos corePos = resolvePrologueT5Pos(data);
        double cx = corePos.getX() + 0.5D;
        double cy = corePos.getY() + 2.0D;
        double cz = corePos.getZ() + 0.5D;
        float radius = 26.0F;
        if (sl.isLoaded(corePos) && sl.getBlockEntity(corePos) instanceof BaseCoreBlockEntity t5) {
            radius = Math.min(48.0F, Math.max(18.0F, (float) t5.getShieldRadius()));
            t5.setPrologueShieldState(false, 0.0F, 0xFF1E42);
        }
        SelfDestructSequence.broadcastShieldBreach(sl, corePos, radius, 0x00E5FF, true);
        emitEffectAll(sl, data, "camera_shake", 55, 0.78F);

        if (sl.isLoaded(corePos)) {
            sl.playSound(null, corePos, SoundEvents.GLASS_BREAK, SoundSource.HOSTILE, 3.0F, 0.50F);
            sl.playSound(null, corePos, BaseNexusMod.SHIELD_DISABLE_SOUND.get(), SoundSource.HOSTILE, 2.8F, 0.60F);
            sl.playSound(null, corePos, SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.HOSTILE, 3.0F, 0.52F);
            spawnMeltdownLightning(sl, cx, cy, cz);
            spawnMeltdownLightning(sl, cx - Math.min(22.0D, radius * 0.7D), cy, cz);
            spawnMeltdownRing(sl, cx, cy, cz, Math.min(24.0D, radius * 0.75D), 28, 0.20D);
            sl.sendParticles(ParticleTypes.EXPLOSION_EMITTER, cx - Math.min(18.0D, radius * 0.6D), cy + 2.0D, cz, 3, 1.5D, 1.5D, 1.5D, 0.0D);
        }
    }

    private static void flipStrobesRed(ServerLevel sl, PrologueSavedData data, boolean redOn) {
        BlockState state = redOn ? Blocks.RED_STAINED_GLASS.defaultBlockState() : Blocks.SEA_LANTERN.defaultBlockState();
        for (BlockPos sp : data.getStrobePositions()) {
            if (sl.isLoaded(sp)) {
                BlockState cur = sl.getBlockState(sp);
                if (cur.is(Blocks.SEA_LANTERN) || cur.is(Blocks.RED_STAINED_GLASS) || cur.is(Blocks.GRAY_CONCRETE)) {
                    sl.setBlock(sp, state, Block.UPDATE_CLIENTS);
                }
            }
        }
    }

    private static int scaledTick(int totalTicks, int defaultSecondsRemaining) {
        double ratio = defaultSecondsRemaining / 420.0D;
        return (int) Math.round(totalTicks * ratio);
    }
}
