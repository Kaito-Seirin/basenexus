package com.basenexus.compat;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.BaseCoreBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.AABB;
import net.neoforged.fml.ModList;

import javax.annotation.Nullable;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public final class ModIntegrations {
    private ModIntegrations() {}

    public static boolean hasGeckoLib() { return ModList.get().isLoaded("geckolib"); }
    public static boolean hasPlayerAnimator() { return ModList.get().isLoaded("playeranimator"); }
    public static boolean hasCreate() { return ModList.get().isLoaded("create"); }
    public static boolean hasCreateAddition() { return ModList.get().isLoaded("createaddition"); }
    public static boolean hasTaCZ() { return ModList.get().isLoaded("tacz"); }
    public static boolean hasCreateBigCannons() { return ModList.get().isLoaded("createbigcannons"); }
    public static boolean hasCreateDefensive() { return ModList.get().isLoaded("createdefensive"); }
    public static boolean hasSpore() { return ModList.get().isLoaded("spore") || ModList.get().isLoaded("sporewithin"); }
    public static boolean hasHordes() { return ModList.get().isLoaded("hordes") || ModList.get().isLoaded("thehordes"); }
    public static boolean hasEnhancedAI() { return ModList.get().isLoaded("enhancedai"); }
    public static boolean hasDefenseTurrets() { return ModList.get().isLoaded("defenseturrets") || ModList.get().isLoaded("turrets") || ModList.get().isLoaded("tacz_turrets"); }
    public static boolean hasColdSweat() { return ModList.get().isLoaded("cold_sweat"); }
    public static boolean hasFTBTeams() { return ModList.get().isLoaded("ftbteams"); }
    public static boolean hasJade() { return ModList.get().isLoaded("jade"); }
    public static boolean hasCarryOn() { return ModList.get().isLoaded("carryon"); }

    public static boolean isSporeEntity(@Nullable Entity e) {
        if (e == null) return false;
        ResourceLocation id = BuiltInRegistries.ENTITY_TYPE.getKey(e.getType());
        if (id == null) return false;
        String ns = id.getNamespace();
        return ns.equals("spore") || ns.equals("sporewithin");
    }

    public static boolean isHordeEntity(@Nullable Entity e) {
        if (e == null) return false;
        ResourceLocation id = BuiltInRegistries.ENTITY_TYPE.getKey(e.getType());
        if (id == null) return false;
        String ns = id.getNamespace();
        return ns.equals("hordes") || ns.equals("thehordes");
    }

    public static boolean isHostileThreat(@Nullable Entity e) {
        return e instanceof Enemy || isSporeEntity(e) || isHordeEntity(e);
    }

    public static boolean isTurretEntity(@Nullable Entity e) {
        if (e == null) return false;
        ResourceLocation id = BuiltInRegistries.ENTITY_TYPE.getKey(e.getType());
        if (id == null) return false;
        String ns = id.getNamespace();
        String path = id.getPath().toLowerCase();
        return ns.equals("defenseturrets") || ns.equals("turrets") || ns.equals("tacz_turrets") || path.contains("turret");
    }

    public static boolean isFriendlyTurret(@Nullable Entity owner, BaseCoreBlockEntity core) {
        if (owner == null || !isTurretEntity(owner)) return false;
        if (owner instanceof OwnableEntity ownable && ownable.getOwnerUUID() != null) {
            return core.isOwnerOrAlly(ownable.getOwnerUUID());
        }
        // Turret placed inside the protected dome is considered friendly
        return owner.position().distanceTo(core.getBlockPos().getCenter()) <= core.getShieldRadius() + 1.0D;
    }

    public static boolean isBioInfectionEffect(MobEffect effect) {
        ResourceLocation id = BuiltInRegistries.MOB_EFFECT.getKey(effect);
        if (id == null) return false;
        String ns = id.getNamespace();
        String path = id.getPath().toLowerCase();
        if (ns.equals("spore") || ns.equals("sporewithin") || ns.equals("hordes") || ns.equals("thehordes")) {
            return true;
        }
        return path.contains("mycelium") || path.contains("spore")
                || path.contains("infected") || path.contains("infection")
                || path.contains("horde") || path.contains("corrosion");
    }

    public static boolean isMadnessEffect(MobEffect effect) {
        ResourceLocation id = BuiltInRegistries.MOB_EFFECT.getKey(effect);
        if (id == null) return false;
        String ns = id.getNamespace();
        String path = id.getPath().toLowerCase();
        if ((ns.equals("spore") || ns.equals("sporewithin")) && (path.contains("madness") || path.contains("insanity") || path.contains("hivemind"))) {
            return true;
        }
        return path.contains("madness") && (ns.equals("spore") || ns.equals("sporewithin"));
    }

    /**
     * Soft reflection hook for FTB Teams: returns true if both UUIDs are equal
     * or belong to the same FTB Team. Safe when FTB Teams is absent.
     */
    public static boolean areTeammates(ServerLevel level, UUID a, UUID b) {
        if (a == null || b == null) return false;
        if (a.equals(b)) return true;
        if (!hasFTBTeams()) return false;
        try {
            Class<?> apiCls = Class.forName("dev.ftb.mods.ftbteams.api.FTBTeamsAPI");
            Object api = apiCls.getMethod("api").invoke(null);
            Object mgr = api.getClass().getMethod("getManager").invoke(api);
            Method getTeam = mgr.getClass().getMethod("getTeamForPlayerID", UUID.class);
            Optional<?> teamA = (Optional<?>) getTeam.invoke(mgr, a);
            Optional<?> teamB = (Optional<?>) getTeam.invoke(mgr, b);
            if (teamA.isPresent() && teamB.isPresent()) {
                return teamA.get().equals(teamB.get());
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    /**
     * Soft-hook to synchronize Core owner & allies with nearby Defense Turrets whitelist.
     */
    public static void syncTurretWhitelist(ServerLevel level, BlockPos center, double radius,
                                           @Nullable UUID owner, Set<UUID> allies) {
        if (!hasDefenseTurrets()) return;
        Set<UUID> trusted = new HashSet<>(allies);
        if (owner != null) trusted.add(owner);
        if (trusted.isEmpty()) return;

        AABB box = new AABB(center).inflate(radius);
        for (LivingEntity le : level.getEntitiesOfClass(LivingEntity.class, box)) {
            if (!isTurretEntity(le)) continue;
            // Try common reflection methods on Defense Turrets entities
            for (UUID uid : trusted) {
                String playerName = level.getServer().getProfileCache() != null
                        ? level.getServer().getProfileCache().get(uid).map(gp -> gp.getName()).orElse(uid.toString())
                        : uid.toString();
                for (String mName : new String[]{"addTrustedPlayer", "addToWhitelist", "addAlly", "trustPlayer"}) {
                    try {
                        Method m = le.getClass().getMethod(mName, UUID.class);
                        m.invoke(le, uid);
                    } catch (Throwable ignored) {}
                    try {
                        Method m = le.getClass().getMethod(mName, String.class);
                        m.invoke(le, playerName);
                    } catch (Throwable ignored) {}
                }
            }
            // Fallback: update persistentData whitelist tag if present
            try {
                CompoundTag pdata = le.getPersistentData();
                ListTag wl = new ListTag();
                for (UUID uid : trusted) wl.add(StringTag.valueOf(uid.toString()));
                pdata.put("BaseNexusTrusted", wl);
            } catch (Throwable ignored) {}
        }

        // Also check nearby BlockEntities that might be turrets
        int r = (int) Math.min(36, Math.ceil(radius));
        BlockPos min = center.offset(-r, -8, -r);
        BlockPos max = center.offset(r, 12, r);
        for (BlockPos bp : BlockPos.betweenClosed(min, max)) {
            if (!level.isLoaded(bp)) continue;
            BlockEntity be = level.getBlockEntity(bp);
            if (be == null) continue;
            String clsName = be.getClass().getName().toLowerCase();
            if (!clsName.contains("turret")) continue;
            for (UUID uid : trusted) {
                for (String mName : new String[]{"addTrustedPlayer", "addToWhitelist", "addAlly"}) {
                    try {
                        Method m = be.getClass().getMethod(mName, UUID.class);
                        m.invoke(be, uid);
                        be.setChanged();
                    } catch (Throwable ignored) {}
                }
            }
        }
    }

    public static void logDetected() {
        BaseNexusMod.LOGGER.info(
                "Base Nexus integrations -> GeckoLib={}, Create={}, CreateAddition={}, TaCZ={}, CBC={}, CreateDefensive={}, Spore={}, Hordes={}, EnhancedAI={}, DefenseTurrets={}, ColdSweat={}, FTBTeams={}, CarryOn={}",
                hasGeckoLib(), hasCreate(), hasCreateAddition(), hasTaCZ(), hasCreateBigCannons(),
                hasCreateDefensive(), hasSpore(), hasHordes(), hasEnhancedAI(), hasDefenseTurrets(),
                hasColdSweat(), hasFTBTeams(), hasCarryOn()
        );
    }
}
