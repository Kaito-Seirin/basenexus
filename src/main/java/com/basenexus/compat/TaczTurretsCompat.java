package com.basenexus.compat;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.BaseCoreBlockEntity;
import com.basenexus.block.SupplyDepotBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.phys.AABB;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.energy.IEnergyStorage;
import net.neoforged.neoforge.items.IItemHandler;

import javax.annotation.Nullable;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Verified soft-hook bridge to tacz_turrets 4.7.0 (com.entropy.tacz_turrets.turret.TurretEntity).
 * Zero hard dependency — cleanly degrades to no-op when tacz_turrets is not installed.
 */
public final class TaczTurretsCompat {
    private static boolean initialized = false;
    private static boolean available = false;

    private static Class<?> turretClass;
    private static Method mAlertTo;
    private static Method mHasGun;
    private static Method mHasInfiniteAmmo;
    private static Method mIsRightAmmo;
    private static Method mCanAcceptAmmo;
    private static Method mGetInventory;
    private static Method mOnInventoryChanged;
    private static Method mGetEnergyStorage;
    private static Method mHasRotation;
    private static Method mGetRotationSpeed;

    private TaczTurretsCompat() {}

    private static void ensureInit() {
        if (initialized) return;
        initialized = true;
        if (!ModList.get().isLoaded("tacz_turrets")) return;
        try {
            turretClass = Class.forName("com.entropy.tacz_turrets.turret.TurretEntity");
            mAlertTo = turretClass.getMethod("alertTo", LivingEntity.class);
            mHasGun = turretClass.getMethod("hasGun");
            mHasInfiniteAmmo = turretClass.getMethod("hasInfiniteAmmo");
            mIsRightAmmo = turretClass.getMethod("isRightAmmo", ItemStack.class);
            mCanAcceptAmmo = turretClass.getMethod("canAcceptAmmo", ItemStack.class);
            mGetInventory = turretClass.getMethod("getInventory");
            mOnInventoryChanged = turretClass.getMethod("onInventoryChanged");
            mGetEnergyStorage = turretClass.getMethod("getEnergyStorage");
            mHasRotation = turretClass.getMethod("hasRotation");
            mGetRotationSpeed = turretClass.getMethod("getRotationSpeed");
            available = true;
            BaseNexusMod.LOGGER.info("BaseNexus: Bound tacz_turrets TurretEntity API (alertTo, ammo refill, FE & RPM status)");
        } catch (Throwable t) {
            available = false;
            BaseNexusMod.LOGGER.warn("BaseNexus: tacz_turrets API unavailable: {}", t.toString());
        }
    }

    public static boolean isAvailable() {
        ensureInit();
        return available;
    }

    public static boolean isTurret(Entity e) {
        ensureInit();
        return available && turretClass.isInstance(e);
    }

    public static final String TAG_DESIGNATED_UNTIL = "basenexus_designated_until";

    public enum TurretPriorityMode {
        NEAREST,
        AERIAL_FIRST,
        SPORE_PRIORITY,
        DESIGNATED_ONLY;

        public static TurretPriorityMode fromIndex(int idx) {
            TurretPriorityMode[] vals = values();
            return vals[Math.floorMod(idx, vals.length)];
        }
    }

    public static void markLaserDesignated(LivingEntity target, ServerLevel sl, int durationTicks) {
        if (target == null || !target.isAlive()) return;
        target.getPersistentData().putLong(TAG_DESIGNATED_UNTIL, sl.getGameTime() + Math.max(20, durationTicks));
    }

    public static boolean isLaserDesignated(@Nullable LivingEntity entity) {
        if (entity == null || !entity.isAlive()) return false;
        return entity.getPersistentData().getLong(TAG_DESIGNATED_UNTIL) > entity.level().getGameTime();
    }

    public static boolean isAerialThreat(@Nullable LivingEntity entity) {
        if (entity == null) return false;
        return !entity.onGround()
                || entity.isNoGravity()
                || entity instanceof net.minecraft.world.entity.FlyingMob
                || entity.getDeltaMovement().y > 0.15D;
    }

    public static double getThreatPriorityScore(net.minecraft.world.entity.Mob threat, BlockPos origin) {
        return getThreatPriorityScore(threat, origin, TurretPriorityMode.SPORE_PRIORITY.ordinal());
    }

    public static double getThreatPriorityScore(net.minecraft.world.entity.Mob threat, BlockPos origin, int modeIdx) {
        TurretPriorityMode mode = TurretPriorityMode.fromIndex(modeIdx);
        boolean designated = isLaserDesignated(threat);
        boolean spore = ModIntegrations.isSporeEntity(threat);
        boolean aerial = isAerialThreat(threat);
        double distSq = threat.distanceToSqr(origin.getX() + 0.5D, origin.getY() + 0.5D, origin.getZ() + 0.5D);
        double distPenalty = Math.min(10_000.0D, distSq);

        if (mode == TurretPriorityMode.DESIGNATED_ONLY) {
            return designated ? (1_000_000.0D - distPenalty) : Double.NEGATIVE_INFINITY;
        }
        double score = designated ? 1_000_000.0D : 0.0D;
        switch (mode) {
            case NEAREST -> score += -distPenalty * 10.0D + threat.getMaxHealth() * 5.0D;
            case AERIAL_FIRST -> score += (aerial ? 600_000.0D : 0.0D) + (spore ? 100_000.0D : 0.0D) - distPenalty;
            case SPORE_PRIORITY -> {
                if (spore && aerial) score += 500_000.0D;
                else if (aerial) score += 250_000.0D;
                else if (spore) score += 50_000.0D;
                score += threat.getMaxHealth() * 100.0D - distPenalty;
            }
            default -> {}
        }
        return score;
    }

    @Nullable
    public static net.minecraft.world.entity.Mob selectPriorityThreat(List<? extends net.minecraft.world.entity.Mob> threats, BlockPos origin) {
        return selectPriorityThreat(threats, origin, TurretPriorityMode.SPORE_PRIORITY.ordinal());
    }

    @Nullable
    public static net.minecraft.world.entity.Mob selectPriorityThreat(List<? extends net.minecraft.world.entity.Mob> threats, BlockPos origin, int modeIdx) {
        net.minecraft.world.entity.Mob best = null;
        double bestScore = Double.NEGATIVE_INFINITY;
        for (net.minecraft.world.entity.Mob m : threats) {
            if (m == null || !m.isAlive()) continue;
            double s = getThreatPriorityScore(m, origin, modeIdx);
            if (s > bestScore && Double.isFinite(s)) {
                bestScore = s;
                best = m;
            }
        }
        return best;
    }

    /**
     * Summarizes friendly tacz_turrets within radius: [total, lowAmmo (<64), noFe (<=0 and no rotation)].
     */
    public static int[] summarizeTurrets(ServerLevel sl, BlockPos center, double radius, @Nullable BaseCoreBlockEntity core) {
        ensureInit();
        int[] stats = new int[]{0, 0, 0};
        if (!available) return stats;
        for (Entity e : sl.getEntitiesOfClass(Entity.class, new AABB(center).inflate(radius), turretClass::isInstance)) {
            if (!e.isAlive()) continue;
            if (core != null && !core.isEntityAlly(e)) continue;
            stats[0]++;
            try {
                boolean hasGun = Boolean.TRUE.equals(mHasGun.invoke(e));
                boolean infAmmo = Boolean.TRUE.equals(mHasInfiniteAmmo.invoke(e));
                if (hasGun && !infAmmo && countTurretAmmo(e) < 64) stats[1]++;
                Object esObj = mGetEnergyStorage.invoke(e);
                boolean rot = Boolean.TRUE.equals(mHasRotation.invoke(e));
                if (!rot && (!(esObj instanceof IEnergyStorage es) || es.getEnergyStored() <= 0)) stats[2]++;
            } catch (Throwable ignored) {}
        }
        return stats;
    }

    /**
     * Feeds a radar-detected or drone-designated priority threat directly into all friendly tacz_turrets inside the perimeter.
     * Expands alert range by +25% for laser-designated or aerial threats.
     */
    public static int alertFriendlyTurrets(ServerLevel sl, BlockPos center, double radius,
                                           @Nullable BaseCoreBlockEntity core, LivingEntity threat) {
        ensureInit();
        if (!available || threat == null || !threat.isAlive()) return 0;
        double effectiveRadius = (isLaserDesignated(threat) || isAerialThreat(threat)) ? radius * 1.25D : radius;
        int alerted = 0;
        for (Entity e : sl.getEntitiesOfClass(Entity.class, new AABB(center).inflate(effectiveRadius), turretClass::isInstance)) {
            if (!e.isAlive()) continue;
            if (core != null && !core.isEntityAlly(e)) continue;
            try {
                mAlertTo.invoke(e, threat);
                alerted++;
            } catch (Throwable ignored) {}
        }
        return alerted;
    }

    /**
     * Charges any tacz_turrets entity mounted on or immediately adjacent to pedestalPos.
     */
    public static int chargeTurretAt(ServerLevel sl, BlockPos pedestalPos, int maxFe) {
        ensureInit();
        if (!available || maxFe <= 0) return 0;
        AABB box = new AABB(pedestalPos).inflate(1.2D, 1.8D, 1.2D);
        int used = 0;
        for (Entity e : sl.getEntitiesOfClass(Entity.class, box, turretClass::isInstance)) {
            try {
                Object esObj = mGetEnergyStorage.invoke(e);
                if (esObj instanceof IEnergyStorage es && es.canReceive()) {
                    int acc = es.receiveEnergy(maxFe - used, false);
                    used += acc;
                    if (used >= maxFe) break;
                }
            } catch (Throwable ignored) {}
        }
        return used;
    }

    /**
     * Returns a compact telemetry status string for a mounted turret above pedestalPos, or empty string if none.
     */
    public static net.minecraft.network.chat.Component describeTurretAt(ServerLevel sl, BlockPos pedestalPos) {
        ensureInit();
        if (!available) return net.minecraft.network.chat.Component.empty();
        AABB box = new AABB(pedestalPos).inflate(1.2D, 1.8D, 1.2D);
        for (Entity e : sl.getEntitiesOfClass(Entity.class, box, turretClass::isInstance)) {
            try {
                boolean rot = Boolean.TRUE.equals(mHasRotation.invoke(e));
                float spd = ((Number) mGetRotationSpeed.invoke(e)).floatValue();
                int ammoTotal = countTurretAmmo(e);
                return rot ? net.minecraft.network.chat.Component.translatable("message.basenexus.turret.status_rot", Math.round(spd), ammoTotal) : net.minecraft.network.chat.Component.translatable("message.basenexus.turret.status_norot", ammoTotal);
            } catch (Throwable ignored) {}
        }
        return net.minecraft.network.chat.Component.empty();
    }

    public static int countTurretAmmo(Entity turret) {
        ensureInit();
        if (!available || !turretClass.isInstance(turret)) return 0;
        try {
            Object invObj = mGetInventory.invoke(turret);
            if (!(invObj instanceof IItemHandler handler)) return 0;
            int total = 0;
            for (int i = 2; i < handler.getSlots(); i++) {
                ItemStack st = handler.getStackInSlot(i);
                if (!st.isEmpty()) total += st.getCount();
            }
            return total;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    /**
     * Finds a friendly turret within radius that has a gun, does not have infinite ammo, and has < 64 rounds.
     */
    @Nullable
    public static Entity findLowAmmoTurret(ServerLevel sl, BlockPos center, double radius, @Nullable BaseCoreBlockEntity core) {
        ensureInit();
        if (!available) return null;
        Entity lowest = null;
        int lowestAmmo = 64;
        for (Entity e : sl.getEntitiesOfClass(Entity.class, new AABB(center).inflate(radius), turretClass::isInstance)) {
            if (!e.isAlive()) continue;
            if (core != null && !core.isEntityAlly(e)) continue;
            try {
                if (!Boolean.TRUE.equals(mHasGun.invoke(e))) continue;
                if (Boolean.TRUE.equals(mHasInfiniteAmmo.invoke(e))) continue;
                int ammo = countTurretAmmo(e);
                if (ammo < lowestAmmo) {
                    lowestAmmo = ammo;
                    lowest = e;
                }
            } catch (Throwable ignored) {}
        }
        return lowest;
    }

    /**
     * Pulls up to maxRounds compatible ammo from linked SupplyDepot IItemHandlers and loads directly into TurretEntity.
     */
    public static int refillTurretFromHandlers(Entity turret, List<IItemHandler> handlers, int maxRounds) {
        ensureInit();
        if (!available || !turretClass.isInstance(turret) || handlers.isEmpty() || maxRounds <= 0) return 0;
        try {
            if (!Boolean.TRUE.equals(mHasGun.invoke(turret)) || Boolean.TRUE.equals(mHasInfiniteAmmo.invoke(turret))) {
                return 0;
            }
            Object invObj = mGetInventory.invoke(turret);
            if (!(invObj instanceof IItemHandler turretInv)) return 0;

            int moved = 0;
            for (IItemHandler src : handlers) {
                for (int s = 0; s < src.getSlots() && moved < maxRounds; s++) {
                    ItemStack peek = src.getStackInSlot(s);
                    if (peek.isEmpty()) continue;
                    if (!Boolean.TRUE.equals(mIsRightAmmo.invoke(turret, peek))) continue;
                    if (!Boolean.TRUE.equals(mCanAcceptAmmo.invoke(turret, peek))) continue;

                    int want = Math.min(maxRounds - moved, peek.getCount());
                    ItemStack extracted = src.extractItem(s, want, false);
                    if (extracted.isEmpty()) continue;

                    ItemStack rem = extracted;
                    for (int ts = 2; ts < turretInv.getSlots() && !rem.isEmpty(); ts++) {
                        rem = turretInv.insertItem(ts, rem, false);
                    }
                    int actuallyLoaded = extracted.getCount() - rem.getCount();
                    moved += actuallyLoaded;
                    // Return leftover if turret slots filled up
                    if (!rem.isEmpty()) {
                        for (int rs = 0; rs < src.getSlots() && !rem.isEmpty(); rs++) {
                            rem = src.insertItem(rs, rem, false);
                        }
                    }
                }
            }
            if (moved > 0) {
                mOnInventoryChanged.invoke(turret);
            }
            return moved;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    // === RTS Turret & TaCZ Gun Catalog + Drone Placement Helpers ===

    public record GunEntry(ResourceLocation itemId, String gunId, String displayName) {}

    public static List<ResourceLocation> getAllTurretTypeIds() {
        List<ResourceLocation> out = new ArrayList<>();
        for (ResourceLocation id : BuiltInRegistries.ENTITY_TYPE.keySet()) {
            if ("tacz_turrets".equals(id.getNamespace())) {
                out.add(id);
            }
        }
        if (out.isEmpty()) {
            for (ResourceLocation id : BuiltInRegistries.ITEM.keySet()) {
                if ("tacz_turrets".equals(id.getNamespace()) && id.getPath().contains("turret")) {
                    out.add(id);
                }
            }
        }
        return out;
    }

    public static boolean isTurretItem(ItemStack stack) {
        if (stack.isEmpty()) return false;
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return "tacz_turrets".equals(id.getNamespace()) && id.getPath().contains("turret");
    }

    public static boolean isTaczGun(ItemStack stack) {
        if (stack.isEmpty()) return false;
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (!"tacz".equals(id.getNamespace())) return false;
        if (id.getPath().contains("gun")) return true;
        try {
            Class<?> iGunCls = Class.forName("com.tacz.guns.api.item.IGun");
            Method m = iGunCls.getMethod("getIGunOrNull", ItemStack.class);
            return m.invoke(null, stack) != null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static String getGunId(ItemStack stack) {
        CustomData cd = stack.get(DataComponents.CUSTOM_DATA);
        if (cd != null) {
            CompoundTag tag = cd.copyTag();
            if (tag.contains("GunId")) {
                return tag.getString("GunId");
            }
        }
        return "";
    }

    public static ItemStack buildGunStack(ResourceLocation itemId, String gunId) {
        if (gunId != null && !gunId.isEmpty()) {
            try {
                ResourceLocation gunRl = ResourceLocation.tryParse(gunId);
                if (gunRl != null) {
                    Class<?> builderCls = Class.forName("com.tacz.guns.api.item.builder.GunItemBuilder");
                    Object builder = builderCls.getMethod("create").invoke(null);
                    builder = builderCls.getMethod("setId", ResourceLocation.class).invoke(builder, gunRl);
                    Object built = builderCls.getMethod("build").invoke(builder);
                    if (built instanceof ItemStack st && !st.isEmpty()) {
                        return st;
                    }
                }
            } catch (Throwable ignored) {}
        }
        Item item = BuiltInRegistries.ITEM.getOptional(itemId).orElse(null);
        if (item == null) {
            item = BuiltInRegistries.ITEM.getOptional(ResourceLocation.fromNamespaceAndPath("tacz", "modern_kinetic_gun")).orElse(null);
        }
        if (item == null) return ItemStack.EMPTY;
        ItemStack stack = new ItemStack(item);
        if (gunId != null && !gunId.isEmpty()) {
            CompoundTag tag = new CompoundTag();
            tag.putString("GunId", gunId);
            stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        }
        return stack;
    }

    public static List<GunEntry> getAllCreativeGuns() {
        Map<String, GunEntry> dedup = new LinkedHashMap<>();
        if (ModList.get().isLoaded("tacz")) {
            try {
                Class<?> apiCls = Class.forName("com.tacz.guns.api.TimelessAPI");
                Object setObj = apiCls.getMethod("getAllCommonGunIndex").invoke(null);
                if (setObj instanceof Set<?> entries) {
                    ResourceLocation defaultGunItem = ResourceLocation.fromNamespaceAndPath("tacz", "modern_kinetic_gun");
                    for (Object obj : entries) {
                        if (obj instanceof Map.Entry<?, ?> entry && entry.getKey() instanceof ResourceLocation gunRl) {
                            String gid = gunRl.toString();
                            ItemStack st = buildGunStack(defaultGunItem, gid);
                            String name = st.isEmpty() ? gunRl.getPath() : st.getHoverName().getString();
                            ResourceLocation itemId = st.isEmpty() ? defaultGunItem : BuiltInRegistries.ITEM.getKey(st.getItem());
                            dedup.putIfAbsent(itemId + "|" + gid, new GunEntry(itemId, gid, name));
                        }
                    }
                }
            } catch (Throwable ignored) {}
        }
        if (dedup.isEmpty()) {
            for (ResourceLocation id : BuiltInRegistries.ITEM.keySet()) {
                if ("tacz".equals(id.getNamespace()) && id.getPath().contains("gun")) {
                    Item item = BuiltInRegistries.ITEM.get(id);
                    String name = new ItemStack(item).getHoverName().getString();
                    dedup.putIfAbsent(id.toString(), new GunEntry(id, "", name));
                }
            }
        }
        return new ArrayList<>(dedup.values());
    }

    public static boolean matchesGun(ItemStack stack, ResourceLocation itemId, String gunId) {
        if (!isTaczGun(stack)) return false;
        ResourceLocation stackItemId = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (!stackItemId.equals(itemId)) return false;
        if (gunId == null || gunId.isEmpty()) return true;
        return gunId.equals(getGunId(stack));
    }

    @Nullable
    public static Item findMatchingTurretItem(ResourceLocation turretId) {
        Optional<Item> direct = BuiltInRegistries.ITEM.getOptional(turretId);
        if (direct.isPresent()) return direct.get();
        String path = turretId.getPath();
        for (ResourceLocation id : BuiltInRegistries.ITEM.keySet()) {
            if ("tacz_turrets".equals(id.getNamespace()) && id.getPath().contains(path)) {
                return BuiltInRegistries.ITEM.get(id);
            }
        }
        for (ResourceLocation id : BuiltInRegistries.ITEM.keySet()) {
            if ("tacz_turrets".equals(id.getNamespace()) && id.getPath().contains("turret")) {
                return BuiltInRegistries.ITEM.get(id);
            }
        }
        return null;
    }

    public static boolean spawnAndEquipTurret(ServerLevel sl, BlockPos pos, ResourceLocation turretId,
                                              ItemStack gunStack, @Nullable UUID ownerId,
                                              @Nullable BaseCoreBlockEntity core) {
        ensureInit();
        EntityType<?> et = BuiltInRegistries.ENTITY_TYPE.getOptional(turretId).orElse(null);
        if (et == null) {
            for (ResourceLocation id : BuiltInRegistries.ENTITY_TYPE.keySet()) {
                if ("tacz_turrets".equals(id.getNamespace())) {
                    et = BuiltInRegistries.ENTITY_TYPE.get(id);
                    break;
                }
            }
        }
        if (et == null) return false;
        Entity entity = et.create(sl);
        if (entity == null) return false;

        entity.moveTo(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D, 0.0F, 0.0F);
        if (ownerId != null) {
            for (String mName : new String[]{"setOwnerUUID", "setOwner", "addTrustedPlayer", "trustPlayer"}) {
                try {
                    Method m = entity.getClass().getMethod(mName, UUID.class);
                    m.invoke(entity, ownerId);
                    break;
                } catch (Throwable ignored) {}
            }
        }
        if (!sl.addFreshEntity(entity)) return false;

        if (available && turretClass.isInstance(entity) && !gunStack.isEmpty()) {
            try {
                Object invObj = mGetInventory.invoke(entity);
                if (invObj instanceof IItemHandler turretInv) {
                    ItemStack rem = turretInv.insertItem(0, gunStack.copyWithCount(1), false);
                    if (!rem.isEmpty() && turretInv.getSlots() > 1) {
                        turretInv.insertItem(1, rem, false);
                    }
                    mOnInventoryChanged.invoke(entity);
                }
                if (core != null) {
                    double r = Math.max(32.0D, core.getShieldRadius() + 16.0D);
                    List<IItemHandler> handlers = new ArrayList<>();
                    for (SupplyDepotBlockEntity depot : SupplyDepotBlockEntity.findDepotsNear(sl, core.getBlockPos(), r)) {
                        handlers.addAll(depot.collectHandlers(sl));
                    }
                    if (!handlers.isEmpty()) {
                        refillTurretFromHandlers(entity, handlers, 64);
                    }
                }
            } catch (Throwable ignored) {}
        }
        return true;
    }
}
