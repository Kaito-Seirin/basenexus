package com.basenexus.client.anim;

import com.basenexus.BaseNexusMod;
import com.basenexus.client.CinematicActionCameraClient;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.neoforged.fml.ModList;

import javax.annotation.Nullable;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * Reflection-guarded bridge to {@code playeranimator} 2.0.x (plus Bendable Cuboids / MoreRotation bends
 * encoded natively in {@code assets/basenexus/player_animation/*.json}).
 *
 * <p>Zero compile-time dependency on {@code dev.kosmx.playerAnim.*}. If {@code playeranimator} is absent
 * or an incompatible version is installed, every method degrades cleanly to a safe no-op.
 *
 * <p>Includes {@link #handleSyncPacket(UUID, String, boolean, int)} so S2C packets can play/stop
 * articulated animations on co-op partners seamlessly.
 */
public final class NexusPlayerAnimController {
    public static final ResourceLocation LAYER_ID =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "nexus_player_anim");

    public static final String ANIM_CRYO_WAKEUP = "cryo_wakeup";
    public static final String ANIM_THERMAL_CUTTER_USE = "thermal_cutter_use";
    public static final String ANIM_HACKING_DEVICE_USE = "hacking_device_use";
    public static final String ANIM_LIQUIDATION_CODE_USE = "liquidation_code_use";
    public static final String ANIM_NEXUS_PDA_HOLD = "nexus_pda_hold";
    public static final String ANIM_OSCILLOSCOPE_SWEEP = "oscilloscope_sweep";
    public static final String ANIM_POCKET_AEGIS_DEPLOY = "pocket_aegis_deploy";
    public static final String ANIM_SEED_ZERO_PICKUP = "seed_zero_pickup";
    public static final String ANIM_SEED_ZERO_DRAW = "seed_zero_draw";
    public static final String ANIM_SEED_ZERO_DEPLOY = "seed_zero_deploy";
    public static final String ANIM_TACTICAL_TABLE_OPERATE = "tactical_table_operate";
    public static final String ANIM_HELMET_EQUIP = "helmet_equip";
    public static final String ANIM_BULKHEAD_PRY = "bulkhead_pry";
    public static final String ANIM_DROP_POD_LAND = "drop_pod_land";

    public static final List<String> ALL_ANIMS = List.of(
            ANIM_CRYO_WAKEUP,
            ANIM_THERMAL_CUTTER_USE,
            ANIM_HACKING_DEVICE_USE,
            ANIM_LIQUIDATION_CODE_USE,
            ANIM_NEXUS_PDA_HOLD,
            ANIM_OSCILLOSCOPE_SWEEP,
            ANIM_POCKET_AEGIS_DEPLOY,
            ANIM_SEED_ZERO_PICKUP,
            ANIM_SEED_ZERO_DRAW,
            ANIM_SEED_ZERO_DEPLOY,
            ANIM_TACTICAL_TABLE_OPERATE,
            ANIM_HELMET_EQUIP,
            ANIM_BULKHEAD_PRY,
            ANIM_DROP_POD_LAND
    );

    /** Minimum protected cutscene playback durations (ms) so idle/loop/tool ticks never cut them short. */
    private static final Map<String, Long> PROTECTED_CUTSCENE_MS = Map.of(
            ANIM_CRYO_WAKEUP, 6000L,
            ANIM_SEED_ZERO_PICKUP, 3500L,
            ANIM_SEED_ZERO_DEPLOY, 4000L,
            ANIM_HELMET_EQUIP, 2400L,
            ANIM_BULKHEAD_PRY, 2400L,
            ANIM_DROP_POD_LAND, 1800L
    );

    /** V28 Hybrid mode: quick 1st-person actions show animated player arms/hands via THIRD_PERSON_MODEL. */
    private static final Set<String> FIRST_PERSON_VISIBLE_ANIMS = Set.of(
            ANIM_BULKHEAD_PRY,
            ANIM_HELMET_EQUIP,
            ANIM_THERMAL_CUTTER_USE,
            ANIM_HACKING_DEVICE_USE,
            ANIM_NEXUS_PDA_HOLD,
            ANIM_LIQUIDATION_CODE_USE,
            ANIM_OSCILLOSCOPE_SWEEP
    );

    private static final int LAYER_PRIORITY = 1000;
    private static final Map<AbstractClientPlayer, Object> PLAYER_LAYERS = new WeakHashMap<>();
    private static final Map<UUID, String> ACTIVE_CUTSCENE_ID = new java.util.concurrent.ConcurrentHashMap<>();
    private static final Map<UUID, Long> ACTIVE_CUTSCENE_UNTIL_MS = new java.util.concurrent.ConcurrentHashMap<>();

    private static boolean initialized = false;
    private static boolean available = false;

    // Reflected handles (populated only when ModList reports "playeranimator" loaded)
    private static Class<?> modifierLayerClass;
    private static Constructor<?> modifierLayerCtor;
    private static Method setAnimationMethod;
    private static Method replaceWithFadeMethod;
    private static Method getAnimationMethod;
    private static Method registryGetAnimMethod;
    private static Method accessGetDataMethod;
    private static Method assocDataSetMethod;
    private static Method assocDataGetMethod;
    private static Method codecsDeserializeMethod;
    private static Constructor<?> keyframePlayerCtor;
    private static Method keyframeSetFirstPersonModeMethod;
    private static Method keyframeSetFirstPersonConfigMethod;
    private static Constructor<?> firstPersonConfigCtor;
    private static Object fpModeNone;
    private static Object fpModeThirdPerson;
    private static Method fadeStandardMethod;
    private static Object easeInOutSine;
    private static Class<?> keyframeAnimClass;

    private NexusPlayerAnimController() {}

    /**
     * Soft-initializes the {@code playeranimator} layer factory. Call once during {@code FMLClientSetupEvent}.
     */
    public static synchronized void init() {
        if (initialized) return;
        initialized = true;

        if (!ModList.get().isLoaded("playeranimator")) {
            BaseNexusMod.LOGGER.info("[BaseNexus] playeranimator not loaded; articulated player animations disabled (safe fallback).");
            return;
        }

        try {
            Class<?> factoryIface = Class.forName("dev.kosmx.playerAnim.minecraftApi.PlayerAnimationFactory");
            Class<?> holderClass = Class.forName("dev.kosmx.playerAnim.minecraftApi.PlayerAnimationFactory$FactoryHolder");
            Class<?> accessClass = Class.forName("dev.kosmx.playerAnim.minecraftApi.PlayerAnimationAccess");
            Class<?> assocClass = Class.forName("dev.kosmx.playerAnim.minecraftApi.PlayerAnimationAccess$PlayerAssociatedAnimationData");
            Class<?> registryClass = Class.forName("dev.kosmx.playerAnim.minecraftApi.PlayerAnimationRegistry");
            Class<?> iAnimClass = Class.forName("dev.kosmx.playerAnim.api.layered.IAnimation");
            Class<?> iActualAnimClass = Class.forName("dev.kosmx.playerAnim.api.layered.IActualAnimation");
            Class<?> keyframePlayerClass = Class.forName("dev.kosmx.playerAnim.api.layered.KeyframeAnimationPlayer");
            Class<?> fadeClass = Class.forName("dev.kosmx.playerAnim.api.layered.modifier.AbstractFadeModifier");
            Class<?> easeClass = Class.forName("dev.kosmx.playerAnim.core.util.Ease");
            Class<?> fpModeClass = Class.forName("dev.kosmx.playerAnim.api.firstPerson.FirstPersonMode");
            Class<?> fpConfigClass = Class.forName("dev.kosmx.playerAnim.api.firstPerson.FirstPersonConfiguration");
            Class<?> codecsClass = Class.forName("dev.kosmx.playerAnim.minecraftApi.codec.AnimationCodecs");

            keyframeAnimClass = Class.forName("dev.kosmx.playerAnim.core.data.KeyframeAnimation");
            modifierLayerClass = Class.forName("dev.kosmx.playerAnim.api.layered.ModifierLayer");
            modifierLayerCtor = modifierLayerClass.getConstructor();
            setAnimationMethod = modifierLayerClass.getMethod("setAnimation", iAnimClass);
            replaceWithFadeMethod = modifierLayerClass.getMethod("replaceAnimationWithFade", fadeClass, iAnimClass);
            getAnimationMethod = modifierLayerClass.getMethod("getAnimation");

            registryGetAnimMethod = registryClass.getMethod("getAnimation", ResourceLocation.class);
            accessGetDataMethod = accessClass.getMethod("getPlayerAssociatedData", AbstractClientPlayer.class);
            assocDataSetMethod = assocClass.getMethod("set", ResourceLocation.class, iAnimClass);
            assocDataGetMethod = assocClass.getMethod("get", ResourceLocation.class);
            codecsDeserializeMethod = codecsClass.getMethod("deserialize", String.class, InputStream.class);

            keyframePlayerCtor = keyframePlayerClass.getConstructor(keyframeAnimClass);
            keyframeSetFirstPersonModeMethod = keyframePlayerClass.getMethod("setFirstPersonMode", fpModeClass);
            keyframeSetFirstPersonConfigMethod = keyframePlayerClass.getMethod("setFirstPersonConfiguration", fpConfigClass);
            firstPersonConfigCtor = fpConfigClass.getConstructor(boolean.class, boolean.class, boolean.class, boolean.class);
            fpModeNone = Enum.valueOf(fpModeClass.asSubclass(Enum.class), "NONE");
            fpModeThirdPerson = Enum.valueOf(fpModeClass.asSubclass(Enum.class), "THIRD_PERSON_MODEL");

            fadeStandardMethod = fadeClass.getMethod("standardFadeIn", int.class, easeClass);
            easeInOutSine = Enum.valueOf(easeClass.asSubclass(Enum.class), "INOUTSINE");

            Field holderField = factoryIface.getField("ANIMATION_DATA_FACTORY");
            Object holder = holderField.get(null);
            Method registerFactory = holderClass.getMethod("registerFactory", ResourceLocation.class, int.class, factoryIface);

            Object factoryProxy = Proxy.newProxyInstance(
                    factoryIface.getClassLoader(),
                    new Class<?>[]{factoryIface},
                    (proxy, method, args) -> {
                        if ("invoke".equals(method.getName()) && args != null && args.length == 1
                                && args[0] instanceof AbstractClientPlayer player) {
                            return createOrAttachLayer(player);
                        }
                        if ("toString".equals(method.getName())) return "BaseNexusPlayerAnimFactory";
                        if ("hashCode".equals(method.getName())) return System.identityHashCode(proxy);
                        if ("equals".equals(method.getName())) return proxy == (args != null && args.length > 0 ? args[0] : null);
                        return null;
                    }
            );
            // Sanity check iActualAnimClass loaded
            if (iActualAnimClass == null) throw new IllegalStateException("Missing IActualAnimation");

            registerFactory.invoke(holder, LAYER_ID, LAYER_PRIORITY, factoryProxy);
            available = true;
            BaseNexusMod.LOGGER.info("[BaseNexus] Hooked playeranimator 2.x layer {} (Bendable Cuboids JSON ready).", LAYER_ID);
        } catch (Throwable t) {
            available = false;
            BaseNexusMod.LOGGER.warn("[BaseNexus] Failed to initialize playeranimator bridge (disabling safely): {}", t.toString());
        }
    }

    public static boolean isAvailable() {
        return available;
    }

    private static Object createOrAttachLayer(AbstractClientPlayer player) {
        try {
            Object layer = modifierLayerCtor.newInstance();
            synchronized (PLAYER_LAYERS) {
                PLAYER_LAYERS.put(player, layer);
            }
            try {
                Object assoc = accessGetDataMethod.invoke(null, player);
                if (assoc != null) {
                    assocDataSetMethod.invoke(assoc, LAYER_ID, layer);
                }
            } catch (Throwable ignored) {}
            return layer;
        } catch (Throwable t) {
            return null;
        }
    }

    public static boolean playLocal(String animId) {
        return playLocal(animId, 6, false);
    }

    public static boolean playLocal(String animId, int fadeTicks) {
        return playLocal(animId, fadeTicks, false);
    }

    public static boolean playLocal(String animId, int fadeTicks, boolean firstPersonModel) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null) return false;
        return playForPlayer(mc.player, animId, fadeTicks, firstPersonModel);
    }

    public static boolean stopLocal(int fadeTicks) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null) return false;
        return stopForPlayer(mc.player, fadeTicks, false);
    }

    public static boolean stopLocalForce(int fadeTicks) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.player == null) return false;
        return stopForPlayer(mc.player, fadeTicks, true);
    }

    public static boolean isCutsceneAnimPlaying(UUID playerUuid) {
        if (playerUuid == null) return false;
        Long until = ACTIVE_CUTSCENE_UNTIL_MS.get(playerUuid);
        if (until == null) return false;
        if (System.currentTimeMillis() >= until) {
            ACTIVE_CUTSCENE_UNTIL_MS.remove(playerUuid);
            ACTIVE_CUTSCENE_ID.remove(playerUuid);
            return false;
        }
        return true;
    }

    /**
     * S2C sync hook: call when a {@code PlayerAnimSyncPayload} arrives from the server so co-op partners
     * play or stop articulated animations in sync.
     */
    public static void handleSyncPacket(UUID playerUuid, String animId, boolean stop, int fadeTicks) {
        if (!available || playerUuid == null) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.level == null) return;
        Player p = mc.level.getPlayerByUUID(playerUuid);
        if (!(p instanceof AbstractClientPlayer clientPlayer)) return;
        if (stop || animId == null || animId.isBlank()) {
            stopForPlayer(clientPlayer, Math.max(0, fadeTicks), false);
        } else {
            playForPlayer(clientPlayer, animId, Math.max(0, fadeTicks), false);
        }
    }

    public static boolean playForPlayer(AbstractClientPlayer player, String animId, int fadeTicks, boolean firstPersonModel) {
        if (!available || player == null || animId == null || animId.isBlank()) return false;
        String cleanId = animId.trim();
        UUID uuid = player.getUUID();
        boolean incomingCutscene = PROTECTED_CUTSCENE_MS.containsKey(cleanId);

        // V22: Protect active one-shot cutscene animations from premature interruption or accidental restarts.
        if (isCutsceneAnimPlaying(uuid)) {
            if (!incomingCutscene) {
                return false;
            }
            String active = ACTIVE_CUTSCENE_ID.get(uuid);
            if (cleanId.equals(active)) {
                return false;
            }
        }

        Object layer = resolveLayer(player);
        if (layer == null) return false;

        Object keyframeAnim = resolveAnimation(cleanId);
        if (keyframeAnim == null) return false;

        try {
            Object animPlayer = keyframePlayerCtor.newInstance(keyframeAnim);
            // V28 Hybrid mode: show articulated arms/hands in 1st-person for quick interactive actions.
            boolean useFpModel = firstPersonModel || FIRST_PERSON_VISIBLE_ANIMS.contains(cleanId);
            keyframeSetFirstPersonModeMethod.invoke(animPlayer, useFpModel ? fpModeThirdPerson : fpModeNone);
            Object fpConfig = firstPersonConfigCtor.newInstance(true, true, true, true);
            keyframeSetFirstPersonConfigMethod.invoke(animPlayer, fpConfig);

            if (fadeTicks > 0) {
                Object fade = fadeStandardMethod.invoke(null, fadeTicks, easeInOutSine);
                replaceWithFadeMethod.invoke(layer, fade, animPlayer);
            } else {
                setAnimationMethod.invoke(layer, animPlayer);
            }
            if (incomingCutscene) {
                ACTIVE_CUTSCENE_ID.put(uuid, cleanId);
                ACTIVE_CUTSCENE_UNTIL_MS.put(uuid, System.currentTimeMillis() + PROTECTED_CUTSCENE_MS.get(cleanId));
            }
            Minecraft mc = Minecraft.getInstance();
            if (mc != null && player == mc.player) {
                CinematicActionCameraClient.startForAnim(cleanId);
            }
            return true;
        } catch (Throwable t) {
            BaseNexusMod.LOGGER.debug("[BaseNexus] Failed playing player anim '{}': {}", cleanId, t.toString());
            return false;
        }
    }

    public static boolean stopForPlayer(AbstractClientPlayer player, int fadeTicks) {
        return stopForPlayer(player, fadeTicks, false);
    }

    public static boolean stopForPlayer(AbstractClientPlayer player, int fadeTicks, boolean force) {
        if (!available || player == null) return false;
        UUID uuid = player.getUUID();
        if (!force && isCutsceneAnimPlaying(uuid)) {
            return false;
        }
        String prevCutscene = ACTIVE_CUTSCENE_ID.remove(uuid);
        ACTIVE_CUTSCENE_UNTIL_MS.remove(uuid);
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && player == mc.player) {
            CinematicActionCameraClient.stopForAnim(prevCutscene);
        }
        Object layer = resolveLayer(player);
        if (layer == null) return false;
        try {
            if (getAnimationMethod.invoke(layer) == null) return false;
            if (fadeTicks > 0) {
                Object fade = fadeStandardMethod.invoke(null, fadeTicks, easeInOutSine);
                replaceWithFadeMethod.invoke(layer, fade, null);
            } else {
                setAnimationMethod.invoke(layer, (Object) null);
            }
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    @Nullable
    private static Object resolveLayer(AbstractClientPlayer player) {
        Object layer;
        synchronized (PLAYER_LAYERS) {
            layer = PLAYER_LAYERS.get(player);
        }
        if (layer != null) return layer;
        try {
            Object assoc = accessGetDataMethod.invoke(null, player);
            if (assoc != null) {
                Object existing = assocDataGetMethod.invoke(assoc, LAYER_ID);
                if (existing != null && modifierLayerClass.isInstance(existing)) {
                    synchronized (PLAYER_LAYERS) {
                        PLAYER_LAYERS.put(player, existing);
                    }
                    return existing;
                }
            }
        } catch (Throwable ignored) {}
        return null;
    }

    @Nullable
    private static Object resolveAnimation(String animId) {
        ResourceLocation rl = animId.contains(":")
                ? ResourceLocation.tryParse(animId)
                : ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, animId);
        if (rl == null) return null;

        // 1. Primary path: PlayerAnimationRegistry (loads player_animations/ and legacy player_animation/).
        try {
            Object playable = registryGetAnimMethod.invoke(null, rl);
            if (playable != null && keyframeAnimClass.isInstance(playable)) {
                return playable;
            }
        } catch (Throwable ignored) {}

        // 2. Fallback path: parse assets/<ns>/player_animation/<path>.json directly via AnimationCodecs.
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getResourceManager() == null) return null;
        String[] folders = {"player_animation", "player_animations"};
        String[] formats = {"json", "gecko_legacy"};
        for (String folder : folders) {
            ResourceLocation fileLoc = ResourceLocation.fromNamespaceAndPath(rl.getNamespace(), folder + "/" + rl.getPath() + ".json");
            var res = mc.getResourceManager().getResource(fileLoc);
            if (res.isPresent()) {
                for (String fmt : formats) {
                    try (InputStream is = res.get().open()) {
                        Object parsed = codecsDeserializeMethod.invoke(null, fmt, is);
                        if (parsed instanceof Collection<?> col && !col.isEmpty()) {
                            Object first = col.iterator().next();
                            if (keyframeAnimClass.isInstance(first)) {
                                return first;
                            }
                        }
                    } catch (Throwable t) {
                        BaseNexusMod.LOGGER.debug("[BaseNexus] Fallback decode ({}) failed for {}: {}", fmt, fileLoc, t.toString());
                    }
                }
            }
        }
        return null;
    }
}
