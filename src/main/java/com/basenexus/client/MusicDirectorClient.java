package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.BaseCoreBlockEntity;
import com.basenexus.block.BaseCoreRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.AABB;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;

import javax.annotation.Nullable;
import java.util.List;

/**
 * V27 Adaptive OST Crossfade Director (Style B: dark orchestral-electronic sci-fi).
 * <ul>
 *   <li>Respects {@link SoundSource#MUSIC} live every tick ({@code 2.5s} fade-out -> {@code 2.0s} fade-in).</li>
 *   <li>Guards missing sound events via {@link SoundManager#getSoundEvent(ResourceLocation)} so the mod
 *       runs cleanly with zero crashes or spam even before optional OST {@code .ogg} packs are installed.</li>
 *   <li>Zero server-side imports, zero {@code BaseNexusMod.java} edits required.</li>
 * </ul>
 */
@EventBusSubscriber(modid = BaseNexusMod.MOD_ID, value = Dist.CLIENT)
public final class MusicDirectorClient {
    public static final ResourceLocation TRACK_BASE_AMBIENT =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "base_ambient_calm");
    public static final ResourceLocation TRACK_MELTDOWN =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "prologue_meltdown_escape");
    public static final ResourceLocation TRACK_DROP_POD =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "drop_pod_descent");
    public static final ResourceLocation TRACK_SIEGE =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "siege_overdrive");
    public static final ResourceLocation TRACK_CRATER =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "crater_aftermath");
    public static final ResourceLocation TRACK_SITE02 =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "site02_abyss");

    private static final float FADE_OUT_STEP = 1.0F / 50.0F; // 2.5s @ 20 TPS
    private static final float FADE_IN_STEP = 1.0F / 40.0F;  // 2.0s @ 20 TPS
    private static final float TARGET_GAIN = 0.55F;

    @Nullable
    private static ResourceLocation desiredTrack = null;
    @Nullable
    private static ResourceLocation activeTrack = null;
    @Nullable
    private static DynamicMusicSoundInstance activeInstance = null;
    private static float activeFade = 0.0F;
    private static int pollCooldown = 0;
    private static int sporeCheckCooldown = 0;
    private static int cachedSporeCount = 0;
    private static int site02OverrideTicks = 0;

    private MusicDirectorClient() {}

    /** Optional hook allowing client handlers/cinematics to pin {@code site02_abyss} briefly. */
    public static void setSite02OverrideTicks(int ticks) {
        site02OverrideTicks = Math.max(0, ticks);
    }

    @Nullable
    public static ResourceLocation getActiveTrack() {
        return activeTrack;
    }

    public static void stopImmediate() {
        Minecraft mc = Minecraft.getInstance();
        if (activeInstance != null) {
            activeInstance.markDone();
            if (mc != null) {
                mc.getSoundManager().stop(activeInstance);
            }
            activeInstance = null;
        }
        activeTrack = null;
        desiredTrack = null;
        activeFade = 0.0F;
        pollCooldown = 0;
        sporeCheckCooldown = 0;
        cachedSporeCount = 0;
        site02OverrideTicks = 0;
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        stopImmediate();
    }

    @SubscribeEvent
    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null || mc.level == null) {
            if (activeInstance != null) stopImmediate();
            return;
        }
        if (mc.isPaused()) return;

        if (site02OverrideTicks > 0) {
            site02OverrideTicks--;
        }

        if (pollCooldown <= 0) {
            pollCooldown = 10; // Lightweight 2 Hz evaluation
            desiredTrack = evaluateDesiredTrack(mc);
        } else {
            pollCooldown--;
        }

        if (activeInstance != null && activeInstance.isStopped()) {
            activeInstance = null;
            activeTrack = null;
            activeFade = 0.0F;
        }

        float musicVol = mc.options.getSoundSourceVolume(SoundSource.MUSIC);

        // Switching tracks or clearing music -> smooth 2.5s fade-out first
        if (activeInstance != null && !java.util.Objects.equals(activeTrack, desiredTrack)) {
            activeFade = Math.max(0.0F, activeFade - FADE_OUT_STEP);
            activeInstance.setDynamicVolume(activeFade * TARGET_GAIN);
            if (activeFade <= 0.001F) {
                activeInstance.markDone();
                mc.getSoundManager().stop(activeInstance);
                activeInstance = null;
                activeTrack = null;
                activeFade = 0.0F;
            }
            return;
        }

        // No active track -> start desired track ONLY if registered in SoundManager (safe before OST drop!)
        if (activeInstance == null && desiredTrack != null && musicVol > 0.005F) {
            SoundManager sm = mc.getSoundManager();
            if (sm.getSoundEvent(desiredTrack) != null) {
                SoundEvent soundEvent = SoundEvent.createVariableRangeEvent(desiredTrack);
                activeInstance = new DynamicMusicSoundInstance(soundEvent);
                activeTrack = desiredTrack;
                activeFade = 0.02F;
                activeInstance.setDynamicVolume(activeFade * TARGET_GAIN);
                sm.play(activeInstance);
            }
            return;
        }

        // Maintain active track with smooth 2.0s fade-in (SoundEngine applies SoundSource.MUSIC once!)
        if (activeInstance != null) {
            activeFade = Math.min(1.0F, activeFade + FADE_IN_STEP);
            activeInstance.setDynamicVolume(activeFade * TARGET_GAIN);
        }
    }

    @Nullable
    private static ResourceLocation evaluateDesiredTrack(Minecraft mc) {
        if (mc.player == null || mc.level == null) return null;

        // 1. Highest priority: active Drop-Pod descent cinema
        if (DropPodCinematicClient.isActive()) {
            return TRACK_DROP_POD;
        }

        double px = mc.player.getX();
        double py = mc.player.getY();
        double pz = mc.player.getZ();

        boolean meltdownNear = false;
        boolean siegeNear = false;
        boolean craterNear = false;
        boolean friendlyBaseNear = false;

        List<BaseCoreBlockEntity> cores = BaseCoreRegistry.getCores(mc.level);
        for (BaseCoreBlockEntity core : cores) {
            double dSq = core.getBlockPos().distToCenterSqr(px, py, pz);
            if (core.isBreachedRuin()) {
                if (dSq <= 96.0D * 96.0D) {
                    craterNear = true;
                }
                continue;
            }
            if (core.getSelfDestruct().isActive() && dSq <= 220.0D * 220.0D) {
                meltdownNear = true;
                continue;
            }
            if (core.isFacilityLocked() && core.isShieldActive() && dSq <= 220.0D * 220.0D) {
                meltdownNear = true;
                continue;
            }
            if (core.isInoperable()) continue;

            if ((core.isSiegeMode() || core.isOverdriveSiege()) && dSq <= 160.0D * 160.0D) {
                siegeNear = true;
            }
            double baseR = Math.max(48.0D, core.getShieldRadius() + 24.0D);
            if (dSq <= baseR * baseR) {
                friendlyBaseNear = true;
            }
        }

        // 2. Site-01 or player-base meltdown escape
        if (meltdownNear) {
            return TRACK_MELTDOWN;
        }

        // 3. Siege mode OR live Spore horde pressure (>= 5 nearby spore entities within 64m)
        if (sporeCheckCooldown <= 0) {
            sporeCheckCooldown = 2; // Every 20t (pollCooldown=10t)
            AABB box = mc.player.getBoundingBox().inflate(64.0D, 32.0D, 64.0D);
            cachedSporeCount = mc.level.getEntitiesOfClass(
                    LivingEntity.class,
                    box,
                    e -> e.isAlive() && "spore".equals(BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).getNamespace())
            ).size();
        } else {
            sporeCheckCooldown--;
        }
        if (siegeNear || cachedSporeCount >= 5) {
            return TRACK_SIEGE;
        }

        // 4. Breached Site-01 crater aftermath
        if (craterNear) {
            return TRACK_CRATER;
        }

        // 5. Lost Cities quarantine dimension or explicit Site-02 zone override
        String dimPath = mc.level.dimension().location().toString();
        if (site02OverrideTicks > 0 || "lostcities:lostcity".equals(dimPath)) {
            return TRACK_SITE02;
        }

        // 6. Calm ambience inside/near an active friendly BaseCore
        if (friendlyBaseNear) {
            return TRACK_BASE_AMBIENT;
        }

        return null;
    }

    private static final class DynamicMusicSoundInstance extends AbstractTickableSoundInstance {
        private boolean done = false;

        DynamicMusicSoundInstance(SoundEvent soundEvent) {
            super(soundEvent, SoundSource.MUSIC, RandomSource.create());
            this.looping = true;
            this.delay = 0;
            this.relative = true;
            this.attenuation = Attenuation.NONE;
            this.volume = 0.01F;
            this.pitch = 1.0F;
        }

        void setDynamicVolume(float vol) {
            this.volume = Mth.clamp(vol, 0.0F, 1.0F);
        }

        void markDone() {
            this.done = true;
        }

        @Override
        public void tick() {
            if (this.done) {
                this.stop();
            }
        }
    }
}
