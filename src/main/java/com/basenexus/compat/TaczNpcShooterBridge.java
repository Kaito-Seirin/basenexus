package com.basenexus.compat;

import com.basenexus.BaseNexusMod;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Pure-reflection server-side bridge to Timeless and Classics Zero ({@code tacz}).
 *
 * <p>Verified against {@code tacz-neoforge-1.21.1-1.2.0-hotfix2.jar} ({@code IGunOperator},
 * {@code ShootResult}, {@code ReloadState}, {@code FireMode}, {@code IGun}, {@code GunItemBuilder},
 * {@code TimelessAPI}). Zero compile-time TaCZ dependency and zero client imports.</p>
 *
 * <p>Lets Aegis-Nexus guards draw, aim, fire, bolt-cycle, and reload real TaCZ firearms
 * (with authentic muzzle flash, tracers, sound, and recoil) against Virex Spore waves.</p>
 */
public final class TaczNpcShooterBridge {
    public static final ResourceLocation MODERN_KINETIC_GUN_ID =
            ResourceLocation.fromNamespaceAndPath("tacz", "modern_kinetic_gun");

    private static final String NBT_INIT = "BaseNexusTaczInit";
    private static final String NBT_RELOAD_UNTIL = "BaseNexusTaczReloadUntil";
    private static final String NBT_RELOAD_STARTED_AT = "BaseNexusTaczReloadAt";
    private static final String NBT_SHOTS_FIRED = "BaseNexusTaczShots";
    private static final int DEFAULT_MAG_REFILL = 40;
    private static final int DEFAULT_DUMMY_RESERVE = 9999;
    private static final int GUARD_RELOAD_COOLDOWN_TICKS = 38;
    public static final double MAX_AIM_VERTICAL_DELTA = 3.0D;
    public static final double MAX_AIM_VERTICAL_DELTA_DOWN = 10.0D;
    public static final double MIN_AIM_HORIZ_DIST_SQ = 0.25D;
    public static final double MIN_AIM_HORIZ_DIST_SQ_TOWER = 4.0D;
    private static final float MAX_YAW_STEP_DEG = 28.0F;
    private static final float MAX_FIRE_YAW_ERR_DEG = 14.0F;

    public enum GuardLoadout {
        RIFLE,
        HEAVY_MG,
        SIDEARM
    }

    private static final String[] PREFERRED_RIFLES = {
            "tacz:m4a1", "tacz:ak47", "tacz:scar_h", "tacz:hk416d", "tacz:scar_l", "tacz:g36k", "tacz:m16a4"
    };
    private static final String[] PREFERRED_HEAVY_MGS = {
            "tacz:m249", "tacz:pkm", "tacz:fn_evolys", "tacz:rpk", "tacz:minigun"
    };
    private static final String[] PREFERRED_SIDEARMS = {
            "tacz:glock_17", "tacz:m9a4", "tacz:p320", "tacz:deagle", "tacz:m1911"
    };

    private static volatile boolean reflectionAttempted = false;
    @Nullable
    private static volatile Handles handles = null;
    @Nullable
    private static volatile List<ResourceLocation> cachedInstalledGuns = null;

    private TaczNpcShooterBridge() {}

    /** Cached reflection handles for TaCZ 1.2.x API classes. */
    private static final class Handles {
        final Method fromLivingEntity;
        final Method initialData;
        final Method draw;
        final Method bolt;
        final Method reload;
        final Method aim;
        final Method shoot;
        final Method getSynDrawCoolDown;
        final Method getSynShootCoolDown;
        final Method getSynIsBolting;
        final Method getSynReloadState;
        final Method reloadGetStateType;
        final Method reloadTypeIsReloading;

        final Method iGunGetOrNull;
        final Method iGunSetCurrentAmmo;
        final Method iGunGetCurrentAmmo;
        final Method iGunSetBulletInBarrel;
        final Method iGunSetDummyAmmo;
        final Method iGunSetMaxDummyAmmo;
        final Method iGunSetFireMode;
        @Nullable final Method iGunSetHeatAmount;
        @Nullable final Method iGunSetOverheatLocked;

        final Method builderCreate;
        final Method builderSetId;
        final Method builderSetFireMode;
        final Method builderSetAmmoCount;
        final Method builderSetAmmoInBarrel;
        final Method builderBuild;
        final Object fireModeAuto;
        final Object fireModeBurst;
        final Object fireModeSemi;

        @Nullable final Method timelessGetCommonGunIndex;
        @Nullable final Method timelessGetAllCommonGunIndex;

        Handles(
                Method fromLivingEntity,
                Method initialData,
                Method draw,
                Method bolt,
                Method reload,
                Method aim,
                Method shoot,
                Method getSynDrawCoolDown,
                Method getSynShootCoolDown,
                Method getSynIsBolting,
                Method getSynReloadState,
                Method reloadGetStateType,
                Method reloadTypeIsReloading,
                Method iGunGetOrNull,
                Method iGunSetCurrentAmmo,
                Method iGunGetCurrentAmmo,
                Method iGunSetBulletInBarrel,
                Method iGunSetDummyAmmo,
                Method iGunSetMaxDummyAmmo,
                Method iGunSetFireMode,
                @Nullable Method iGunSetHeatAmount,
                @Nullable Method iGunSetOverheatLocked,
                Method builderCreate,
                Method builderSetId,
                Method builderSetFireMode,
                Method builderSetAmmoCount,
                Method builderSetAmmoInBarrel,
                Method builderBuild,
                Object fireModeAuto,
                Object fireModeBurst,
                Object fireModeSemi,
                @Nullable Method timelessGetCommonGunIndex,
                @Nullable Method timelessGetAllCommonGunIndex
        ) {
            this.fromLivingEntity = fromLivingEntity;
            this.initialData = initialData;
            this.draw = draw;
            this.bolt = bolt;
            this.reload = reload;
            this.aim = aim;
            this.shoot = shoot;
            this.getSynDrawCoolDown = getSynDrawCoolDown;
            this.getSynShootCoolDown = getSynShootCoolDown;
            this.getSynIsBolting = getSynIsBolting;
            this.getSynReloadState = getSynReloadState;
            this.reloadGetStateType = reloadGetStateType;
            this.reloadTypeIsReloading = reloadTypeIsReloading;
            this.iGunGetOrNull = iGunGetOrNull;
            this.iGunSetCurrentAmmo = iGunSetCurrentAmmo;
            this.iGunGetCurrentAmmo = iGunGetCurrentAmmo;
            this.iGunSetBulletInBarrel = iGunSetBulletInBarrel;
            this.iGunSetDummyAmmo = iGunSetDummyAmmo;
            this.iGunSetMaxDummyAmmo = iGunSetMaxDummyAmmo;
            this.iGunSetFireMode = iGunSetFireMode;
            this.iGunSetHeatAmount = iGunSetHeatAmount;
            this.iGunSetOverheatLocked = iGunSetOverheatLocked;
            this.builderCreate = builderCreate;
            this.builderSetId = builderSetId;
            this.builderSetFireMode = builderSetFireMode;
            this.builderSetAmmoCount = builderSetAmmoCount;
            this.builderSetAmmoInBarrel = builderSetAmmoInBarrel;
            this.builderBuild = builderBuild;
            this.fireModeAuto = fireModeAuto;
            this.fireModeBurst = fireModeBurst;
            this.fireModeSemi = fireModeSemi;
            this.timelessGetCommonGunIndex = timelessGetCommonGunIndex;
            this.timelessGetAllCommonGunIndex = timelessGetAllCommonGunIndex;
        }
    }

    public static boolean isAvailable() {
        if (!ModIntegrations.hasTaCZ()) return false;
        return resolveHandles() != null;
    }

    @Nullable
    private static Handles resolveHandles() {
        Handles h = handles;
        if (h != null) return h;
        if (reflectionAttempted) return null;
        synchronized (TaczNpcShooterBridge.class) {
            if (reflectionAttempted) return handles;
            reflectionAttempted = true;
            try {
                Class<?> opCls = Class.forName("com.tacz.guns.api.entity.IGunOperator");
                Class<?> reloadStateCls = Class.forName("com.tacz.guns.api.entity.ReloadState");
                Class<?> reloadTypeCls = Class.forName("com.tacz.guns.api.entity.ReloadState$StateType");
                Class<?> iGunCls = Class.forName("com.tacz.guns.api.item.IGun");
                Class<?> fireModeCls = Class.forName("com.tacz.guns.api.item.gun.FireMode");
                Class<?> builderCls = Class.forName("com.tacz.guns.api.item.builder.GunItemBuilder");

                Method iGunSetHeat = findOptionalMethod(iGunCls, "setHeatAmount", ItemStack.class, float.class);
                Method iGunSetOverheatLock = findOptionalMethod(iGunCls, "setOverheatLocked", ItemStack.class, boolean.class);

                Method getCommonGunIndex = null;
                Method getAllCommonGunIndex = null;
                try {
                    Class<?> timelessCls = Class.forName("com.tacz.guns.api.TimelessAPI");
                    getCommonGunIndex = findOptionalMethod(timelessCls, "getCommonGunIndex", ResourceLocation.class);
                    getAllCommonGunIndex = findOptionalMethod(timelessCls, "getAllCommonGunIndex");
                } catch (Throwable ignored) {
                }

                @SuppressWarnings({"unchecked", "rawtypes"})
                Object auto = Enum.valueOf((Class<Enum>) fireModeCls, "AUTO");
                @SuppressWarnings({"unchecked", "rawtypes"})
                Object burst = Enum.valueOf((Class<Enum>) fireModeCls, "BURST");
                @SuppressWarnings({"unchecked", "rawtypes"})
                Object semi = Enum.valueOf((Class<Enum>) fireModeCls, "SEMI");

                Handles built = new Handles(
                        opCls.getMethod("fromLivingEntity", LivingEntity.class),
                        opCls.getMethod("initialData"),
                        opCls.getMethod("draw", Supplier.class),
                        opCls.getMethod("bolt"),
                        opCls.getMethod("reload"),
                        opCls.getMethod("aim", boolean.class),
                        opCls.getMethod("shoot", Supplier.class, Supplier.class),
                        opCls.getMethod("getSynDrawCoolDown"),
                        opCls.getMethod("getSynShootCoolDown"),
                        opCls.getMethod("getSynIsBolting"),
                        opCls.getMethod("getSynReloadState"),
                        reloadStateCls.getMethod("getStateType"),
                        reloadTypeCls.getMethod("isReloading"),
                        iGunCls.getMethod("getIGunOrNull", ItemStack.class),
                        iGunCls.getMethod("setCurrentAmmoCount", ItemStack.class, int.class),
                        iGunCls.getMethod("getCurrentAmmoCount", ItemStack.class),
                        iGunCls.getMethod("setBulletInBarrel", ItemStack.class, boolean.class),
                        iGunCls.getMethod("setDummyAmmoAmount", ItemStack.class, int.class),
                        iGunCls.getMethod("setMaxDummyAmmoAmount", ItemStack.class, int.class),
                        iGunCls.getMethod("setFireMode", ItemStack.class, fireModeCls),
                        iGunSetHeat,
                        iGunSetOverheatLock,
                        builderCls.getMethod("create"),
                        builderCls.getMethod("setId", ResourceLocation.class),
                        builderCls.getMethod("setFireMode", fireModeCls),
                        builderCls.getMethod("setAmmoCount", int.class),
                        builderCls.getMethod("setAmmoInBarrel", boolean.class),
                        builderCls.getMethod("build"),
                        auto,
                        burst,
                        semi,
                        getCommonGunIndex,
                        getAllCommonGunIndex
                );
                handles = built;
                BaseNexusMod.LOGGER.info("TaczNpcShooterBridge: TaCZ IGunOperator reflection bridge initialized.");
                return built;
            } catch (Throwable t) {
                BaseNexusMod.LOGGER.warn("TaczNpcShooterBridge: TaCZ API reflection unavailable ({})", t.toString());
                return null;
            }
        }
    }

    /**
     * Discovers actually installed TaCZ gun IDs (preferred Aegis-Nexus weapons first, then any
     * additional rifle/MG entries exposed by {@code TimelessAPI.getAllCommonGunIndex()}).
     */
    public static List<ResourceLocation> discoverInstalledGuns() {
        if (!isAvailable()) return List.of();
        List<ResourceLocation> cached = cachedInstalledGuns;
        if (cached != null && !cached.isEmpty()) return cached;

        Handles h = resolveHandles();
        if (h == null) return List.of();

        Set<ResourceLocation> found = new LinkedHashSet<>();
        for (String[] pool : new String[][]{PREFERRED_RIFLES, PREFERRED_HEAVY_MGS, PREFERRED_SIDEARMS}) {
            for (String raw : pool) {
                ResourceLocation id = ResourceLocation.tryParse(raw);
                if (id != null && isGunRegistered(h, id)) {
                    found.add(id);
                }
            }
        }

        // Also pick up any extra guns from gun packs registered in TimelessAPI (e.g. miniguns/MGs).
        if (h.timelessGetAllCommonGunIndex != null) {
            try {
                Object setObj = h.timelessGetAllCommonGunIndex.invoke(null);
                if (setObj instanceof Iterable<?> entries) {
                    for (Object entry : entries) {
                        if (entry instanceof java.util.Map.Entry<?, ?> me && me.getKey() instanceof ResourceLocation id) {
                            found.add(id);
                            if (found.size() >= 64) break;
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
        }

        List<ResourceLocation> result = Collections.unmodifiableList(new ArrayList<>(found));
        if (!result.isEmpty()) {
            cachedInstalledGuns = result;
        }
        return result;
    }

    /** Picks the best installed TaCZ gun ID for a given Aegis-Nexus guard loadout. */
    @Nullable
    public static ResourceLocation getPreferredGunId(GuardLoadout loadout) {
        if (!isAvailable()) return null;
        Handles h = resolveHandles();
        if (h == null) return null;

        String[] primary = switch (loadout) {
            case HEAVY_MG -> PREFERRED_HEAVY_MGS;
            case SIDEARM -> PREFERRED_SIDEARMS;
            case RIFLE -> PREFERRED_RIFLES;
        };
        for (String raw : primary) {
            ResourceLocation id = ResourceLocation.tryParse(raw);
            if (id != null && isGunRegistered(h, id)) return id;
        }
        // Fallback to any installed gun.
        List<ResourceLocation> all = discoverInstalledGuns();
        return all.isEmpty() ? null : all.get(0);
    }

    /**
     * Creates a fully loaded {@code tacz:modern_kinetic_gun} {@link ItemStack} set to AUTO fire
     * mode with chambered round and dummy reserve ammo. Returns {@link ItemStack#EMPTY} if TaCZ is absent.
     */
    public static ItemStack createGunStack(@Nullable ResourceLocation gunId) {
        if (!isAvailable()) return ItemStack.EMPTY;
        Handles h = resolveHandles();
        if (h == null) return ItemStack.EMPTY;

        ResourceLocation chosen = gunId;
        if (chosen == null || !isGunRegistered(h, chosen)) {
            chosen = getPreferredGunId(GuardLoadout.RIFLE);
        }
        if (chosen == null) return ItemStack.EMPTY;

        try {
            Object builder = h.builderCreate.invoke(null);
            h.builderSetId.invoke(builder, chosen);
            h.builderSetFireMode.invoke(builder, h.fireModeAuto);
            h.builderSetAmmoCount.invoke(builder, DEFAULT_MAG_REFILL);
            h.builderSetAmmoInBarrel.invoke(builder, true);
            Object stackObj = h.builderBuild.invoke(builder);
            if (stackObj instanceof ItemStack stack && !stack.isEmpty()) {
                refillAndConfigureStack(h, stack, DEFAULT_MAG_REFILL);
                return stack;
            }
        } catch (Throwable t) {
            BaseNexusMod.LOGGER.debug("TaczNpcShooterBridge: GunItemBuilder failed for {}: {}", chosen, t.toString());
        }

        // Defensive fallback via direct item lookup + IGun accessor.
        try {
            Optional<Item> opt = BuiltInRegistries.ITEM.getOptional(MODERN_KINETIC_GUN_ID);
            if (opt.isEmpty()) return ItemStack.EMPTY;
            ItemStack fallback = new ItemStack(opt.get());
            Object iGun = h.iGunGetOrNull.invoke(null, fallback);
            if (iGun == null) return ItemStack.EMPTY;
            Method setId = findOptionalMethod(iGun.getClass(), "setGunId", ItemStack.class, ResourceLocation.class);
            if (setId == null) return ItemStack.EMPTY;
            setId.invoke(iGun, fallback, chosen);
            refillAndConfigureStack(h, fallback, DEFAULT_MAG_REFILL);
            return fallback;
        } catch (Throwable ignored) {
            return ItemStack.EMPTY;
        }
    }

    /** Equips {@code guard} with a real loaded TaCZ firearm for {@code loadout}. Returns {@code true} if equipped. */
    public static boolean equipGuardWithGun(Mob guard, GuardLoadout loadout) {
        return equipGuardWithGun(guard, getPreferredGunId(loadout));
    }

    /** Equips {@code guard} with the specified TaCZ gun ID (or best installed rifle). */
    public static boolean equipGuardWithGun(Mob guard, @Nullable ResourceLocation gunId) {
        if (guard == null || !isAvailable()) return false;
        ItemStack gun = createGunStack(gunId);
        if (gun.isEmpty()) return false;
        guard.setItemSlot(EquipmentSlot.MAINHAND, gun);
        guard.setDropChance(EquipmentSlot.MAINHAND, 0.0F);
        guard.getPersistentData().remove(NBT_INIT);
        guard.getPersistentData().remove(NBT_RELOAD_UNTIL);
        return true;
    }

    /** Returns {@code true} if {@code entity} currently holds a valid TaCZ gun in mainhand. */
    public static boolean isHoldingTaczGun(@Nullable LivingEntity entity) {
        if (entity == null || !isAvailable()) return false;
        ItemStack main = entity.getMainHandItem();
        if (main.isEmpty()) return false;
        Handles h = resolveHandles();
        if (h == null) return false;
        try {
            return h.iGunGetOrNull.invoke(null, main) != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Clears per-guard TaCZ initialization markers so the next tick re-draws cleanly. */
    public static void resetGuardState(Mob guard) {
        if (guard == null) return;
        CompoundTag pdata = guard.getPersistentData();
        pdata.remove(NBT_INIT);
        pdata.remove(NBT_RELOAD_UNTIL);
        pdata.remove(NBT_RELOAD_STARTED_AT);
    }

    /** Returns {@code true} if {@code guard} initiated a TaCZ magazine reload on {@code gameTime}. */
    public static boolean didJustStartReload(@Nullable Mob guard, long gameTime) {
        if (guard == null) return false;
        CompoundTag pdata = guard.getPersistentData();
        return pdata.contains(NBT_RELOAD_STARTED_AT) && pdata.getLong(NBT_RELOAD_STARTED_AT) == gameTime;
    }

    /**
     * Checks geometric stability before locking aim/firing to prevent spinning NPCs
     * ({@code atan2(0,0)} flips when a target stands directly above/below a guard):
     * - Level / upward: {@code |dy| <= 3.0m} and {@code horizSq >= 0.25} (0.5m horizontal).
     * - Elevated watchtower firing DOWN: {@code target.Y < guard.Y && drop <= 10.0m && horizSq >= 4.0}
     *   (2.0m horizontal) so tower guards shoot Spore mobs below without spinning flips.
     */
    public static boolean isStableAimGeometry(@Nullable Mob guard, @Nullable LivingEntity target) {
        if (guard == null || target == null || !target.isAlive() || target.isRemoved()) return false;
        if (!guard.hasLineOfSight(target)) return false;
        double drop = guard.getY() - target.getY(); // positive when target is below guard
        double dx = target.getX() - guard.getX();
        double dz = target.getZ() - guard.getZ();
        double horizSq = dx * dx + dz * dz;
        if (drop > MAX_AIM_VERTICAL_DELTA) {
            return drop <= MAX_AIM_VERTICAL_DELTA_DOWN && horizSq >= MIN_AIM_HORIZ_DIST_SQ_TOWER;
        }
        return Math.abs(drop) <= MAX_AIM_VERTICAL_DELTA && horizSq >= MIN_AIM_HORIZ_DIST_SQ;
    }

    /**
     * Drives the server-side TaCZ shooter state machine for an Aegis-Nexus guard mob.
     * Aim, draw, shoot, bolt-cycle, overheat-recovery, and reload are handled via {@code IGunOperator}.
     *
     * @return {@code true} if the guard is operating a TaCZ gun (even while drawing/reloading/on cooldown)
     */
    public static boolean tickArmedGuard(ServerLevel level, Mob guard, @Nullable LivingEntity target) {
        if (level == null || guard == null || !guard.isAlive() || guard.isRemoved()) return false;
        if (!isAvailable()) return false;

        Handles h = resolveHandles();
        if (h == null) return false;

        ItemStack mainHand = guard.getMainHandItem();
        if (mainHand.isEmpty()) return false;

        try {
            Object iGun = h.iGunGetOrNull.invoke(null, mainHand);
            if (iGun == null) return false;

            Object operator = h.fromLivingEntity.invoke(null, guard);
            if (operator == null) return false;

            CompoundTag pdata = guard.getPersistentData();
            long now = level.getGameTime();

            // 1. First-time setup & draw weapon on this mob instance.
            if (!pdata.getBoolean(NBT_INIT)) {
                pdata.putBoolean(NBT_INIT, true);
                h.initialData.invoke(operator);
                Supplier<ItemStack> gunSup = guard::getMainHandItem;
                h.draw.invoke(operator, gunSup);
                return true;
            }

            // 2. Gate aim/shoot strictly on LOS, vertical band (<=3m up / <=10m down), and horizontal anti-spin margin.
            if (!isStableAimGeometry(guard, target)) {
                h.aim.invoke(operator, false);
                return true;
            }

            // 3. Aim toward target torso/upper chest with smooth yaw tracking (prevents spinning-like-a-top flips).
            Vec3 eye = guard.getEyePosition();
            Vec3 aimPoint = new Vec3(target.getX(), target.getY() + target.getBbHeight() * 0.65D, target.getZ());
            double dx = aimPoint.x - eye.x;
            double dy = aimPoint.y - eye.y;
            double dz = aimPoint.z - eye.z;
            double horizSq = dx * dx + dz * dz;
            if (horizSq < MIN_AIM_HORIZ_DIST_SQ) {
                h.aim.invoke(operator, false);
                return true;
            }
            double horiz = Math.sqrt(horizSq);
            float targetYaw = (float) (Mth.atan2(dz, dx) * (180.0D / Math.PI)) - 90.0F;
            float targetPitch = Mth.clamp((float) (-(Mth.atan2(dy, horiz) * (180.0D / Math.PI))), -75.0F, 75.0F);
            float smoothYaw = Mth.approachDegrees(guard.getYRot(), targetYaw, MAX_YAW_STEP_DEG);
            float yawErr = Math.abs(Mth.degreesDifference(smoothYaw, targetYaw));

            guard.setYRot(smoothYaw);
            guard.setYHeadRot(smoothYaw);
            guard.yBodyRot = smoothYaw;
            guard.setXRot(targetPitch);
            guard.getLookControl().setLookAt(aimPoint.x, aimPoint.y, aimPoint.z, 30.0F, 30.0F);
            h.aim.invoke(operator, true);

            // Wait until barrel swings onto target before pulling trigger.
            if (yawErr > MAX_FIRE_YAW_ERR_DEG) return true;

            // 4. Respect ongoing reload, draw, bolt, or shoot cooldowns.
            long reloadUntil = pdata.getLong(NBT_RELOAD_UNTIL);
            if (now < reloadUntil) return true;

            Object reloadState = h.getSynReloadState.invoke(operator);
            if (reloadState != null) {
                Object stateType = h.reloadGetStateType.invoke(reloadState);
                if (stateType != null && Boolean.TRUE.equals(h.reloadTypeIsReloading.invoke(stateType))) {
                    return true;
                }
            }
            if (Boolean.TRUE.equals(h.getSynIsBolting.invoke(operator))) return true;
            long drawCd = toLong(h.getSynDrawCoolDown.invoke(operator));
            if (drawCd > 0L) return true;
            long shootCd = toLong(h.getSynShootCoolDown.invoke(operator));
            if (shootCd > 0L) return true;

            // Keep gun topped up if reload timer just completed.
            int magAmmo = toInt(h.iGunGetCurrentAmmo.invoke(iGun, mainHand));
            if (magAmmo <= 0 && reloadUntil > 0L && now >= reloadUntil) {
                refillAndConfigureStack(h, mainHand, DEFAULT_MAG_REFILL);
                pdata.remove(NBT_RELOAD_UNTIL);
            }

            // 5. Pull trigger! Add subtle humanlike micro-spread so bursts feel cinematic.
            float spreadYaw = smoothYaw + (level.random.nextFloat() - 0.5F) * 3.0F;
            float spreadPitch = Mth.clamp(targetPitch + (level.random.nextFloat() - 0.5F) * 2.2F, -75.0F, 75.0F);
            final Supplier<Float> pitchSup = () -> spreadPitch;
            final Supplier<Float> yawSup = () -> spreadYaw;

            Object resultObj = h.shoot.invoke(operator, pitchSup, yawSup);
            String resultName = (resultObj instanceof Enum<?> en) ? en.name() : String.valueOf(resultObj);

            switch (resultName) {
                case "SUCCESS" -> {
                    int shots = pdata.getInt(NBT_SHOTS_FIRED) + 1;
                    pdata.putInt(NBT_SHOTS_FIRED, shots);
                    if (shots % 28 == 0 && h.iGunSetHeatAmount != null) {
                        h.iGunSetHeatAmount.invoke(iGun, mainHand, 0.0F);
                    }
                }
                case "NOT_DRAW" -> {
                    Supplier<ItemStack> gunSup = guard::getMainHandItem;
                    h.draw.invoke(operator, gunSup);
                }
                case "NEED_BOLT" -> h.bolt.invoke(operator);
                case "NO_AMMO" -> {
                    refillAndConfigureStack(h, mainHand, DEFAULT_MAG_REFILL);
                    pdata.putLong(NBT_RELOAD_UNTIL, now + GUARD_RELOAD_COOLDOWN_TICKS);
                    pdata.putLong(NBT_RELOAD_STARTED_AT, now);
                    try {
                        h.reload.invoke(operator);
                    } catch (Throwable ignored) {
                    }
                }
                case "OVERHEATED" -> {
                    if (h.iGunSetOverheatLocked != null) {
                        h.iGunSetOverheatLocked.invoke(iGun, mainHand, false);
                    }
                    if (h.iGunSetHeatAmount != null) {
                        h.iGunSetHeatAmount.invoke(iGun, mainHand, 0.0F);
                    }
                }
                default -> {
                    // COOL_DOWN, IS_RELOADING, IS_DRAWING, IS_BOLTING, etc.
                }
            }
            return true;
        } catch (Throwable t) {
            BaseNexusMod.LOGGER.debug("TaczNpcShooterBridge: tickArmedGuard error on {}: {}", guard.getName().getString(), t.toString());
            return false;
        }
    }

    private static void refillAndConfigureStack(Handles h, ItemStack stack, int magCount) {
        try {
            Object iGun = h.iGunGetOrNull.invoke(null, stack);
            if (iGun == null) return;
            h.iGunSetCurrentAmmo.invoke(iGun, stack, magCount);
            h.iGunSetBulletInBarrel.invoke(iGun, stack, true);
            h.iGunSetMaxDummyAmmo.invoke(iGun, stack, DEFAULT_DUMMY_RESERVE);
            h.iGunSetDummyAmmo.invoke(iGun, stack, DEFAULT_DUMMY_RESERVE);
            h.iGunSetFireMode.invoke(iGun, stack, h.fireModeAuto);
            if (h.iGunSetOverheatLocked != null) h.iGunSetOverheatLocked.invoke(iGun, stack, false);
            if (h.iGunSetHeatAmount != null) h.iGunSetHeatAmount.invoke(iGun, stack, 0.0F);
        } catch (Throwable ignored) {
        }
    }

    private static boolean isGunRegistered(Handles h, ResourceLocation gunId) {
        if (h.timelessGetCommonGunIndex == null) {
            // If TimelessAPI helper isn't present, allow known built-in tacz IDs.
            return "tacz".equals(gunId.getNamespace());
        }
        try {
            Object opt = h.timelessGetCommonGunIndex.invoke(null, gunId);
            return opt instanceof Optional<?> o && o.isPresent();
        } catch (Throwable ignored) {
            return false;
        }
    }

    @Nullable
    private static Method findOptionalMethod(Class<?> cls, String name, Class<?>... params) {
        try {
            return cls.getMethod(name, params);
        } catch (NoSuchMethodException ignored) {
            return null;
        }
    }

    private static long toLong(@Nullable Object o) {
        return o instanceof Number n ? n.longValue() : 0L;
    }

    private static int toInt(@Nullable Object o) {
        return o instanceof Number n ? n.intValue() : 0;
    }
}
