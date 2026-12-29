package com.basenexus.compat;

import com.basenexus.BaseNexusMod;
import com.basenexus.prologue.PrologueSavedData;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.FastColor;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.target.NearestAttackableTargetGoal;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.Pillager;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerProfession;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.Merchant;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Soft compatibility helpers for Easy NPC ({@code easy_npc}) and active Aegis-Nexus combat guards.
 *
 * <p>Spawns active combat Aegis-Nexus Security Guards (black/white/lime tactical aesthetic matching
 * {@code s2022786}) armed with real TaCZ firearms via {@link TaczNpcShooterBridge} when TaCZ is
 * installed. If {@code easy_npc} is absent, falls back to an active ranged combat {@link Pillager}
 * re-aligned strictly to Aegis-Nexus ({@value #AEGIS_GUARD_TAG}) so it never targets players,
 * never joins raids, never burns in daylight, and actively shoots Virex Spore waves!</p>
 *
 * <p>Registered explicitly via {@code NeoForge.EVENT_BUS.register(EasyNpcCompat.class)}.</p>
 * <p>Server-side only. Zero client imports.</p>
 */
public final class EasyNpcCompat {
    public static final String MOD_ID = "easy_npc";
    public static final String TACZ_ADDON_ID = "easynpc_tacz";
    public static final String ZEROCONTACT_MOD_ID = "zerocontact";

    public static final String BASENEXUS_NPC_TAG = "basenexus_npc";
    public static final String SCIENTIST_NPC_TAG = "basenexus_scientist_npc";
    public static final String GUARD_NPC_TAG = "basenexus_guard_npc";
    public static final String AEGIS_GUARD_TAG = "BaseNexusAegisGuard";
    public static final String OUTPOST_TRADER_TAG = "basenexus_outpost_trader";
    public static final String GUARD_ROLE_TAG_PREFIX = "basenexus_guard_role_";

    /** Offline-safe bundled 64x64 RGBA tactical skins (applied via EasyNPC SkinType.RESOURCE_LOCATION). */
    public static final ResourceLocation SKIN_AEGIS_RIFLEMAN =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/entity/aegis_rifleman.png");
    public static final ResourceLocation SKIN_AEGIS_BREACHER =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/entity/aegis_breacher.png");
    public static final ResourceLocation SKIN_AEGIS_OFFICER_MEDIC =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/entity/aegis_officer_medic.png");
    public static final ResourceLocation SKIN_AEGIS_SCIENTIST =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/entity/aegis_scientist.png");
    public static final ResourceLocation SKIN_AEGIS_RADIOTECH =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/entity/aegis_radiotech.png");
    public static final ResourceLocation SKIN_AEGIS_SCAVENGER =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/entity/aegis_scavenger.png");

    public static final String LORE_QUARTERMASTER_TAG = "basenexus_lore_quartermaster";
    public static final String LORE_SCIENTIST_TAG = "basenexus_lore_scientist";
    public static final String LORE_RADIO_TECH_TAG = "basenexus_lore_radiotech";
    public static final String LORE_SCAVENGER_TAG = "basenexus_lore_scavenger";
    private static final double LORE_NPC_DEDUPE_RADIUS = 24.0D;

    /** V24 named Lore NPC archetypes placed lazily inside world POIs. */
    public enum LoreNpcRole {
        QUARTERMASTER(LORE_QUARTERMASTER_TAG, "quartermaster", "Quartermaster", "humanoid", SKIN_AEGIS_BREACHER, "SECURITY_01"),
        SCIENTIST(LORE_SCIENTIST_TAG, "scientist", "Dr. Lin", "humanoid_slim", SKIN_AEGIS_SCIENTIST, null),
        RADIO_TECH(LORE_RADIO_TECH_TAG, "radiotech", "Tech K. Sato", "humanoid", SKIN_AEGIS_RADIOTECH, "SECURITY_01"),
        SCAVENGER(LORE_SCAVENGER_TAG, "scavenger", "Broker Vex", "humanoid", SKIN_AEGIS_SCAVENGER, "SECURITY_01");

        public final String tag;
        public final String keySegment;
        public final String defaultName;
        public final String easyNpcEntityPath;
        public final ResourceLocation skinTexture;
        @Nullable public final String fallbackVariant;

        LoreNpcRole(String tag, String keySegment, String defaultName, String easyNpcEntityPath,
                    ResourceLocation skinTexture, @Nullable String fallbackVariant) {
            this.tag = tag;
            this.keySegment = keySegment;
            this.defaultName = defaultName;
            this.easyNpcEntityPath = easyNpcEntityPath;
            this.skinTexture = skinTexture;
            this.fallbackVariant = fallbackVariant;
        }
    }

    public static final String SQUAD_TAG_PREFIX = "basenexus_squad_";
    public static final String CALLSIGN_TAG_PREFIX = "basenexus_callsign_";
    public static final String SQUAD_ECHO_7 = "ECHO-7";       // Site-01 surface perimeter
    public static final String SQUAD_WARDEN_2 = "WARDEN-2";   // Site-01 core ring / interior
    public static final String SQUAD_VALKYRIE_4 = "VALKYRIE-4"; // abandoned_field_post
    public static final String SQUAD_SPEAR_9 = "SPEAR-9";     // lostcity_checkpoint

    private static final String[] ROSTER_ECHO_7 = {
            "K. Sato", "D. Mercer", "T. Novak", "H. Lin", "R. Torres", "J. Park", "A. Vance", "M. Orlov"
    };
    private static final String[] ROSTER_WARDEN_2 = {
            "M. Volkov", "E. Brandt", "S. Kim", "C. Hayes", "G. Chen", "D. Brooks"
    };
    private static final String[] ROSTER_VALKYRIE_4 = {
            "N. Reyes", "O. Kovac", "L. Cho", "P. Grant"
    };
    private static final String[] ROSTER_SPEAR_9 = {
            "V. Sorokin", "I. Morales", "B. Kane", "F. Hale"
    };

    /** Snapshot returned when converting live surface guards into static fallen_soldier_block corpses. */
    public record FallenGuardSpot(BlockPos pos, String role, String squadId, String callsign) {
        public FallenGuardSpot(BlockPos pos, String role) {
            this(pos, role, SQUAD_ECHO_7, "Aegis-00");
        }
    }

    private static final Set<String> LOGGED_REFLECTION_ERRORS = ConcurrentHashMap.newKeySet();

    private static final double GUARD_TARGET_SCAN_RADIUS = 44.0D;
    private static final double GUARD_MAX_VERT_DELTA = 3.0D;
    private static final double GUARD_MAX_VERT_DELTA_DOWN = 10.0D;
    private static final double GUARD_MIN_HORIZ_SQ = 0.25D;
    private static final double GUARD_MIN_HORIZ_SQ_TOWER = 4.0D;
    private static final double MIN_GUARD_SEPARATION = 2.6D;
    private static final double MIN_GUARD_SEPARATION_SQ = MIN_GUARD_SEPARATION * MIN_GUARD_SEPARATION;
    private static final double SURFACE_LAYER_TOLERANCE = 3.0D;
    private static final int SPORE_SURFACE_NUDGE_INTERVAL = 20;
    private static final double SPORE_SURFACE_CORE_SCAN_RADIUS = 88.0D;
    private static final double SPORE_SURFACE_GUARD_AGGRO_RADIUS = 22.0D;
    private static final long MISSING_GUARD_PRUNE_TICKS = 1200L; // 60s unloaded TTL
    private static final int GUARD_RETARGET_INTERVAL_TICKS = 20;
    private static final double GUARD_MAX_HEALTH = 50.0D;
    private static final long MIN_RADIO_CALLOUT_GAP_TICKS = 220L;
    private static final long SECTOR_CLEAR_DEBOUNCE_TICKS = 80L;

    private static final String NBT_NEXT_RETARGET = "BaseNexusNextRetarget";

    /** Verified ZeroContact 1.21.1 tactical helmets (no Curios required). */
    private static final String[] ZEROCONTACT_HELMETS = {
            "zerocontact:helmet_6b47_ratnik_emr",
            "zerocontact:helmet_bastion_black",
            "zerocontact:helmet_airframe"
    };

    /** Verified ZeroContact 1.21.1 standalone armor vests / plate carriers (no Curios required). */
    private static final String[] ZEROCONTACT_VESTS = {
            "zerocontact:armor_6b43",
            "zerocontact:armor_6b23_2",
            "zerocontact:armor_thor_black",
            "zerocontact:armor_defender_2"
    };

    private static final String KEY_CONTACT = "message.basenexus.guard.callout.contact";
    private static final String KEY_SUPPRESSING = "message.basenexus.guard.callout.suppressing";
    private static final String KEY_BREACH_WEST = "message.basenexus.guard.callout.breach_west";
    private static final String KEY_HOLD_LINE = "message.basenexus.guard.callout.hold_line";
    private static final String KEY_RELOAD = "message.basenexus.guard.callout.reload";
    private static final String KEY_SECTOR_CLEAR = "message.basenexus.guard.callout.sector_clear";

    private static final String[] AMBIENT_COMBAT_KEYS = {
            KEY_SUPPRESSING, KEY_BREACH_WEST, KEY_HOLD_LINE
    };

    /** Aegis-Nexus Site Security Guard palette: matte black, crisp white, lime visor accent. */
    private static final int COLOR_SECURITY_BLACK = FastColor.ARGB32.color(255, 26, 29, 34);
    private static final int COLOR_SECURITY_WHITE = FastColor.ARGB32.color(255, 232, 236, 239);
    private static final int COLOR_SECURITY_LIME = FastColor.ARGB32.color(255, 107, 255, 43);
    private static final int COLOR_SCIENTIST_SLATE = FastColor.ARGB32.color(255, 210, 224, 234);

    @FunctionalInterface
    public interface RadioCalloutListener {
        void onCallout(ServerLevel level, Mob guard, String langKey);
    }

    private static final Map<ServerLevel, Set<UUID>> TRACKED_GUARDS =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<ServerLevel, Map<UUID, Long>> MISSING_GUARD_SINCE =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<ServerLevel, Long> LAST_TICK_TIME =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<ServerLevel, Long> LAST_CALLOUT_TIME =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<ServerLevel, Boolean> LEVEL_WAS_ENGAGED =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<ServerLevel, Long> LAST_ENGAGED_TIME =
            Collections.synchronizedMap(new WeakHashMap<>());

    @Nullable
    private static volatile RadioCalloutListener radioCalloutListener = null;

    private EasyNpcCompat() {}

    public static void setRadioCalloutListener(@Nullable RadioCalloutListener listener) {
        radioCalloutListener = listener;
    }

    public static boolean hasEasyNpc() {
        return ModList.get().isLoaded(MOD_ID);
    }

    public static boolean hasEasyNpcTacz() {
        return ModList.get().isLoaded(TACZ_ADDON_ID);
    }

    public static boolean hasZeroContact() {
        return ModList.get().isLoaded(ZEROCONTACT_MOD_ID);
    }

    /** Returns {@code true} if {@code entity} is an active Aegis-Nexus combat guard. */
    public static boolean isAegisGuard(@Nullable Entity entity) {
        if (entity == null) return false;
        Set<String> tags = entity.getTags();
        return tags.contains(AEGIS_GUARD_TAG) || tags.contains(GUARD_NPC_TAG);
    }

    /** Returns {@code true} if {@code entity} is a valid hostile combat target for Aegis-Nexus guards. */
    public static boolean isValidGuardTarget(@Nullable LivingEntity candidate) {
        if (candidate == null || !candidate.isAlive() || candidate.isRemoved()) return false;
        if (candidate instanceof Player) return false;
        if (isAegisGuard(candidate)) return false;
        Set<String> tags = candidate.getTags();
        if (tags.contains(BASENEXUS_NPC_TAG) || tags.contains(SCIENTIST_NPC_TAG) || tags.contains(OUTPOST_TRADER_TAG)) {
            return false;
        }
        return ModIntegrations.isSporeEntity(candidate)
                || ModIntegrations.isHordeEntity(candidate)
                || candidate instanceof Enemy;
    }

    /**
     * Spawns an Aegis-Nexus Scientist NPC ({@code easy_npc:humanoid_slim} if loaded, otherwise
     * named Librarian Villager).
     */
    @Nullable
    public static Mob spawnScientist(ServerLevel level, BlockPos pos, @Nullable String customName) {
        Component name = resolveName(customName, "entity.basenexus.npc.scientist");
        Mob npc = hasEasyNpc() ? trySpawnEasyNpcEntity(level, pos, "humanoid_slim", name) : null;
        if (npc == null) {
            Villager villager = EntityType.VILLAGER.create(level);
            if (villager == null) return null;
            villager.setVillagerData(villager.getVillagerData()
                    .setProfession(VillagerProfession.LIBRARIAN)
                    .setLevel(2));
            villager.moveTo(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D, 0.0F, 0.0F);
            npc = villager;
        } else {
            applyEasyNpcAppearance(npc, SKIN_AEGIS_SCIENTIST, null, "LOOK_AT");
            npc.setItemSlot(EquipmentSlot.CHEST, dyedLeather(Items.LEATHER_CHESTPLATE, COLOR_SCIENTIST_SLATE));
            npc.setItemSlot(EquipmentSlot.LEGS, dyedLeather(Items.LEATHER_LEGGINGS, COLOR_SECURITY_BLACK));
            npc.setItemSlot(EquipmentSlot.FEET, dyedLeather(Items.LEATHER_BOOTS, COLOR_SECURITY_BLACK));
            npc.setItemSlot(EquipmentSlot.MAINHAND, resolveItemStack("nexus_pda", Items.BOOK));
            preventEquipmentDrops(npc);
        }
        finalizeNpc(npc, pos, name, SCIENTIST_NPC_TAG, 8);
        return level.addFreshEntity(npc) ? npc : null;
    }

    /**
     * Spawns an active combat Aegis-Nexus Security Guard armed with a TaCZ rifle by default.
     * Kept as a 3-arg overload for full compatibility with {@code PrologueMeltdownDirector}.
     */
    @Nullable
    public static Mob spawnSecurityGuard(ServerLevel level, BlockPos pos, @Nullable String customName) {
        return spawnSecurityGuard(level, pos, customName, TaczNpcShooterBridge.GuardLoadout.RIFLE);
    }

    /**
     * Spawns an active combat Aegis-Nexus Security Guard with built-in {@code SECURITY_01}
     * full-sleeve uniform (when Easy NPC loaded — eliminates bare Steve/Alex arms under vests!),
     * ZeroContact tactical armor, real TaCZ firearm loadout, >=2.6m separation from sibling guards,
     * and non-stacked {@code LOOK_AT} nametags.
     */
    @Nullable
    public static Mob spawnSecurityGuard(ServerLevel level, BlockPos pos, @Nullable String customName,
                                         TaczNpcShooterBridge.GuardLoadout loadout) {
        BlockPos safePos = findSeparatedGuardSpawnPos(level, pos);
        if (safePos == null) {
            return null;
        }
        Component name = resolveGuardName(customName);
        Mob npc = hasEasyNpc() ? trySpawnEasyNpcEntity(level, safePos, "humanoid", name) : null;
        if (npc == null) {
            Pillager fallback = EntityType.PILLAGER.create(level);
            if (fallback == null) return null;
            fallback.setCanJoinRaid(false);
            fallback.setPatrolLeader(false);
            fallback.moveTo(safePos.getX() + 0.5D, safePos.getY(), safePos.getZ() + 0.5D, 0.0F, 0.0F);
            npc = fallback;
        } else {
            // Apply bundled offline-safe custom tactical skin BEFORE addFreshEntity (zero Steve flash!).
            ResourceLocation skinTex = skinForLoadout(loadout);
            applyEasyNpcAppearance(npc, skinTex, "SECURITY_01", "LOOK_AT");
        }

        // Equip real ZeroContact tactical helmet & standalone vest when installed (safe dyed-leather fallback).
        equipGuardArmor(npc, loadout, level.random.nextInt(12));

        // Equip a real TaCZ firearm (or functional crossbow fallback if TaCZ is not installed).
        boolean armedWithTacz = TaczNpcShooterBridge.equipGuardWithGun(npc, loadout);
        if (!armedWithTacz) {
            npc.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.CROSSBOW));
        }
        preventEquipmentDrops(npc);

        AttributeInstance maxHp = npc.getAttribute(Attributes.MAX_HEALTH);
        if (maxHp != null && maxHp.getBaseValue() < GUARD_MAX_HEALTH) {
            maxHp.setBaseValue(GUARD_MAX_HEALTH);
            npc.setHealth((float) GUARD_MAX_HEALTH);
        }

        finalizeNpc(npc, safePos, name, GUARD_NPC_TAG, 16);
        npc.setCustomNameVisible(false); // Eliminates stacked floating nametag clutter across the courtyard.
        npc.addTag(AEGIS_GUARD_TAG);
        npc.addTag(GUARD_ROLE_TAG_PREFIX + roleNameForLoadout(loadout));
        npc.setCanPickUpLoot(false);
        realignCombatGuardAi(npc);

        if (level.addFreshEntity(npc)) {
            trackGuard(level, npc.getUUID());
            return npc;
        }
        return null;
    }

    /**
     * Spawns a spread-out defensive perimeter of {@code 12..20} Aegis-Nexus guards around the
     * surface T5 core courtyard (guaranteed {@code >= 2.6m} horizontal spacing, rotating loadouts,
     * facing outward toward incoming Virex Spore waves).
     */
    public static List<Mob> spawnCourtyardDefensePerimeter(ServerLevel level, BlockPos coreT5Pos, int desiredCount) {
        if (level == null || coreT5Pos == null || coreT5Pos.equals(BlockPos.ZERO)) return List.of();
        int count = Math.max(12, Math.min(20, desiredCount));
        List<Mob> spawned = new ArrayList<>(count);
        TaczNpcShooterBridge.GuardLoadout[] loadouts = {
                TaczNpcShooterBridge.GuardLoadout.RIFLE,
                TaczNpcShooterBridge.GuardLoadout.HEAVY_MG,
                TaczNpcShooterBridge.GuardLoadout.RIFLE,
                TaczNpcShooterBridge.GuardLoadout.SIDEARM
        };

        for (int i = 0; i < count; i++) {
            double angle = (Math.PI * 2.0D * i) / count;
            double radius = (i % 2 == 0) ? 11.5D : 14.5D;
            int gx = coreT5Pos.getX() + (int) Math.round(Math.cos(angle) * radius);
            int gz = coreT5Pos.getZ() + (int) Math.round(Math.sin(angle) * radius);
            BlockPos ground = snapToSurfaceStandable(level, new BlockPos(gx, coreT5Pos.getY(), gz));
            if (ground == null) continue;

            String squadId = (i % 2 == 0) ? SQUAD_ECHO_7 : SQUAD_WARDEN_2;
            String callsign = resolveSquadCallsign(squadId, i / 2);
            String label = squadId + " " + callsign;
            Mob guard = spawnSecurityGuard(level, ground, label, loadouts[i % loadouts.length]);
            if (guard != null) {
                assignSquadIdentity(guard, squadId, callsign);
                float outwardYaw = (float) (Math.atan2(Math.sin(angle), Math.cos(angle)) * (180.0D / Math.PI)) - 90.0F;
                guard.setYRot(outwardYaw);
                guard.setYHeadRot(outwardYaw);
                guard.yBodyRot = outwardYaw;
                spawned.add(guard);
            }
        }
        return spawned;
    }

    /**
     * Spawns {@code 1..4} tactical Aegis-Nexus guards around a landed drop pod (Mode #3 support squad).
     * Tight collision-safe ring ({@code R=2.3..3.1m}, non-stacking {@code >=2.6m} spacing),
     * offline {@code 64x64} skins ({@code aegis_rifleman}, {@code aegis_breacher}, {@code aegis_officer_medic})
     * applied BEFORE {@code addFreshEntity}, full ZeroContact armor + TaCZ weapons, {@code AEGIS_GUARD_TAG}
     * + {@code BASENEXUS_NPC_TAG}, and {@code LOOK_AT} short callsigns.
     *
     * @return exact number of guards spawned
     */
    public static int spawnDropPodSquad(ServerLevel level, BlockPos landingPos, int count) {
        if (level == null || landingPos == null || !level.isLoaded(landingPos)) return 0;
        int clamped = Math.max(1, Math.min(4, count));
        TaczNpcShooterBridge.GuardLoadout[] loadouts = {
                TaczNpcShooterBridge.GuardLoadout.RIFLE,
                TaczNpcShooterBridge.GuardLoadout.HEAVY_MG,
                TaczNpcShooterBridge.GuardLoadout.SIDEARM,
                TaczNpcShooterBridge.GuardLoadout.RIFLE
        };
        String squadId = "lostcities".equals(level.dimension().location().getNamespace())
                ? SQUAD_SPEAR_9 : SQUAD_VALKYRIE_4;

        int spawned = 0;
        for (int i = 0; i < clamped; i++) {
            double angle = (Math.PI * 2.0D * i) / clamped + (Math.PI / 4.0D);
            double radius = (i % 2 == 0) ? 2.4D : 3.1D;
            int gx = landingPos.getX() + (int) Math.round(Math.cos(angle) * radius);
            int gz = landingPos.getZ() + (int) Math.round(Math.sin(angle) * radius);
            BlockPos ground = snapToSurfaceStandable(level, new BlockPos(gx, landingPos.getY(), gz));
            if (ground == null) ground = new BlockPos(gx, landingPos.getY(), gz);
            if (!level.isLoaded(ground)) continue;

            String callsign = resolveSquadCallsign(squadId, i);
            String shortLabel = squadId + " " + callsign;
            Mob guard = spawnSecurityGuard(level, ground, shortLabel, loadouts[i % loadouts.length]);
            if (guard != null) {
                assignSquadIdentity(guard, squadId, callsign);
                guard.addTag("basenexus_drop_pod_squad");
                float outwardYaw = (float) (Math.atan2(Math.sin(angle), Math.cos(angle)) * (180.0D / Math.PI)) - 90.0F;
                guard.setYRot(outwardYaw);
                guard.setYHeadRot(outwardYaw);
                guard.yBodyRot = outwardYaw;
                spawned++;
            }
        }
        return spawned;
    }

    /**
     * Removes up to {@code maxCorpses} live surface {@value #AEGIS_GUARD_TAG} defenders near
     * {@code corePos} (no spam drops) and returns their snapped positions & role names
     * ({@code "rifleman"}, {@code "breacher"}, {@code "officer"}) so detonation can place static
     * {@code fallen_soldier_block} corpses.
     */
    public static List<FallenGuardSpot> convertSurfaceGuardsToFallen(ServerLevel level, BlockPos corePos, int maxCorpses) {
        if (level == null || corePos == null || maxCorpses <= 0) return List.of();
        PrologueSavedData data = getActivePrologueData(level);
        double surfFloor = (data != null ? data.getSurfaceY() : corePos.getY()) - SURFACE_LAYER_TOLERANCE;

        AABB box = new AABB(corePos).inflate(48.0D, 20.0D, 48.0D);
        List<Mob> surfaceGuards = level.getEntitiesOfClass(Mob.class, box,
                m -> m.isAlive() && !m.isRemoved() && m.getTags().contains(AEGIS_GUARD_TAG) && m.getY() >= surfFloor);
        if (surfaceGuards.isEmpty()) return List.of();

        Vec3 coreCenter = Vec3.atCenterOf(corePos);
        surfaceGuards.sort(Comparator.comparingDouble(g -> g.position().distanceToSqr(coreCenter)));

        Set<UUID> tracked = TRACKED_GUARDS.get(level);
        Map<UUID, Long> missing = MISSING_GUARD_SINCE.get(level);
        List<FallenGuardSpot> spots = new ArrayList<>();
        int limit = Math.min(maxCorpses, surfaceGuards.size());
        for (int i = 0; i < limit; i++) {
            Mob guard = surfaceGuards.get(i);
            BlockPos snap = snapToSurfaceStandable(level, guard.blockPosition());
            BlockPos corpsePos = snap != null ? snap : guard.blockPosition();
            String role = extractGuardRole(guard);
            String squadId = extractSquadId(guard, (i % 2 == 0) ? SQUAD_ECHO_7 : SQUAD_WARDEN_2);
            String callsign = extractCallsign(guard, resolveSquadCallsign(squadId, i));
            UUID id = guard.getUUID();
            guard.discard();
            if (tracked != null) tracked.remove(id);
            if (missing != null) missing.remove(id);
            spots.add(new FallenGuardSpot(corpsePos.immutable(), role, squadId, callsign));
        }
        return spots;
    }

    /** Maps a POI structure ID to its canonical Aegis-Nexus squad designation. */
    public static String squadIdForPoi(@Nullable String structureId) {
        if (structureId == null) return SQUAD_ECHO_7;
        String lower = structureId.toLowerCase();
        if (lower.contains("abandoned_field_post")) return SQUAD_VALKYRIE_4;
        if (lower.contains("lostcity")) return SQUAD_SPEAR_9;
        if (lower.contains("warden") || lower.contains("interior") || lower.contains("decon") || lower.contains("gallery")) {
            return SQUAD_WARDEN_2;
        }
        return SQUAD_ECHO_7;
    }

    /** Returns a deterministic squad callsign/name from the canonical Aegis-Nexus roster. */
    public static String resolveSquadCallsign(@Nullable String squadId, int index) {
        String[] roster = switch (squadId == null ? SQUAD_ECHO_7 : squadId) {
            case SQUAD_WARDEN_2 -> ROSTER_WARDEN_2;
            case SQUAD_VALKYRIE_4 -> ROSTER_VALKYRIE_4;
            case SQUAD_SPEAR_9 -> ROSTER_SPEAR_9;
            default -> ROSTER_ECHO_7;
        };
        return roster[Math.floorMod(index, roster.length)];
    }

    /** Stamps consistent squad ID & callsign onto a live guard entity (tags + persistent NBT). */
    public static void assignSquadIdentity(Entity entity, String squadId, String callsign) {
        if (entity == null) return;
        String cleanSquad = (squadId == null || squadId.isBlank()) ? SQUAD_ECHO_7 : squadId.trim();
        String cleanCall = (callsign == null || callsign.isBlank()) ? resolveSquadCallsign(cleanSquad, 0) : callsign.trim();
        entity.getTags().removeIf(t -> t.startsWith(SQUAD_TAG_PREFIX) || t.startsWith(CALLSIGN_TAG_PREFIX));
        entity.addTag(SQUAD_TAG_PREFIX + cleanSquad);
        entity.addTag(CALLSIGN_TAG_PREFIX + cleanCall);
        entity.getPersistentData().putString("BaseNexusSquadId", cleanSquad);
        entity.getPersistentData().putString("BaseNexusCallsign", cleanCall);
    }

    /** Builds a squad-linked {@code basenexus:aegis_dogtag} ItemStack matching the fallen roster. */
    public static ItemStack createSquadDogtag(@Nullable String squadId, @Nullable String callsign) {
        String sq = (squadId == null || squadId.isBlank()) ? SQUAD_ECHO_7 : squadId;
        String cs = (callsign == null || callsign.isBlank()) ? resolveSquadCallsign(sq, 0) : callsign;
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "aegis_dogtag");
        Item item = BuiltInRegistries.ITEM.getOptional(id).orElse(Items.NAME_TAG);
        ItemStack stack = new ItemStack(item);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal("§a[" + sq + "] §f" + cs));
        stack.set(DataComponents.LORE, new ItemLore(List.of(
                Component.literal("§7Aegis-Nexus Security Division"),
                Component.literal("§8Unit: " + sq + " // Callsign: " + cs)
        )));
        return stack;
    }

    private static String extractSquadId(Mob guard, String fallback) {
        String nbt = guard.getPersistentData().getString("BaseNexusSquadId");
        if (nbt != null && !nbt.isBlank()) return nbt;
        for (String tag : guard.getTags()) {
            if (tag.startsWith(SQUAD_TAG_PREFIX)) return tag.substring(SQUAD_TAG_PREFIX.length());
        }
        return fallback;
    }

    private static String extractCallsign(Mob guard, String fallback) {
        String nbt = guard.getPersistentData().getString("BaseNexusCallsign");
        if (nbt != null && !nbt.isBlank()) return nbt;
        for (String tag : guard.getTags()) {
            if (tag.startsWith(CALLSIGN_TAG_PREFIX)) return tag.substring(CALLSIGN_TAG_PREFIX.length());
        }
        return fallback;
    }

    private static ResourceLocation skinForLoadout(TaczNpcShooterBridge.GuardLoadout loadout) {
        return switch (loadout) {
            case HEAVY_MG -> SKIN_AEGIS_BREACHER;
            case SIDEARM -> SKIN_AEGIS_OFFICER_MEDIC;
            case RIFLE -> SKIN_AEGIS_RIFLEMAN;
        };
    }

    private static String roleNameForLoadout(TaczNpcShooterBridge.GuardLoadout loadout) {
        return switch (loadout) {
            case HEAVY_MG -> "breacher";
            case SIDEARM -> "officer";
            case RIFLE -> "rifleman";
        };
    }

    private static String extractGuardRole(Mob guard) {
        for (String tag : guard.getTags()) {
            if (tag.startsWith(GUARD_ROLE_TAG_PREFIX)) {
                return tag.substring(GUARD_ROLE_TAG_PREFIX.length());
            }
        }
        return "rifleman";
    }

    /**
     * Spawns an Outpost Survivor Trader NPC offering real FE/salvage trades.
     *
     * <p>When Easy NPC is loaded, uses {@code easy_npc:villager} only if it implements vanilla
     * {@link Merchant}; otherwise spawns a named Toolsmith {@link Villager} so players always get
     * interactive salvage/FE {@link MerchantOffers} immediately with zero dead menus.</p>
     */
    @Nullable
    public static Mob spawnOutpostTrader(ServerLevel level, BlockPos pos, @Nullable String customName) {
        Component name = resolveName(customName, "entity.basenexus.npc.outpost_trader");
        Mob npc = null;
        if (hasEasyNpc()) {
            Mob candidate = trySpawnEasyNpcEntity(level, pos, "villager", name);
            if (candidate instanceof Merchant) {
                npc = candidate;
            }
            if (candidate != null && npc == null) {
                candidate.discard();
            }
        }
        if (npc == null) {
            Villager villager = EntityType.VILLAGER.create(level);
            if (villager == null) return null;
            villager.setVillagerData(villager.getVillagerData()
                    .setProfession(VillagerProfession.TOOLSMITH)
                    .setLevel(2));
            villager.moveTo(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D, 0.0F, 0.0F);
            npc = villager;
        }
        if (npc instanceof Villager v) {
            populateOutpostSalvageTrades(v);
        }
        finalizeNpc(npc, pos, name, OUTPOST_TRADER_TAG, 8);
        return level.addFreshEntity(npc) ? npc : null;
    }

    /**
     * Spawns a V24 named Lore NPC with bundled offline 64x64 skin (applied BEFORE
     * {@code addFreshEntity} to prevent any 1-tick Steve flash). Skips silently if the same role
     * already exists within {@value #LORE_NPC_DEDUPE_RADIUS}m so POIs never duplicate NPCs.
     */
    public static boolean spawnLoreNpc(ServerLevel level, BlockPos pos, LoreNpcRole role) {
        if (level == null || pos == null || role == null || !level.isLoaded(pos)) return false;

        // Dedupe check: skip if an alive NPC with this exact lore role is already within 24m.
        AABB dedupe = new AABB(pos).inflate(LORE_NPC_DEDUPE_RADIUS, 12.0D, LORE_NPC_DEDUPE_RADIUS);
        if (!level.getEntities(null, dedupe).stream()
                .filter(e -> e.isAlive() && !e.isRemoved() && e.getTags().contains(role.tag))
                .findFirst().isEmpty()) {
            return false;
        }

        BlockPos safePos = snapToSurfaceStandable(level, pos);
        if (safePos == null) safePos = pos.immutable();
        Component name = Component.literal(role.defaultName);

        Mob npc = hasEasyNpc() ? trySpawnEasyNpcEntity(level, safePos, role.easyNpcEntityPath, name) : null;
        if (npc != null) {
            applyEasyNpcAppearance(npc, role.skinTexture, role.fallbackVariant, "LOOK_AT");
            if (role == LoreNpcRole.QUARTERMASTER) {
                equipGuardArmor(npc, TaczNpcShooterBridge.GuardLoadout.HEAVY_MG, 0);
            } else if (role == LoreNpcRole.SCIENTIST) {
                npc.setItemSlot(EquipmentSlot.CHEST, dyedLeather(Items.LEATHER_CHESTPLATE, COLOR_SCIENTIST_SLATE));
                npc.setItemSlot(EquipmentSlot.MAINHAND, resolveItemStack("nexus_pda", Items.BOOK));
            } else if (role == LoreNpcRole.RADIO_TECH) {
                npc.setItemSlot(EquipmentSlot.MAINHAND, resolveItemStack("mycelium_oscilloscope", Items.COMPASS));
            } else if (role == LoreNpcRole.SCAVENGER) {
                npc.setItemSlot(EquipmentSlot.MAINHAND, resolveItemStack("thermal_cutter", Items.LANTERN));
            }
            preventEquipmentDrops(npc);
        } else {
            Villager villager = EntityType.VILLAGER.create(level);
            if (villager == null) return false;
            VillagerProfession prof = switch (role) {
                case QUARTERMASTER -> VillagerProfession.ARMORER;
                case SCIENTIST -> VillagerProfession.LIBRARIAN;
                case RADIO_TECH -> VillagerProfession.CARTOGRAPHER;
                case SCAVENGER -> VillagerProfession.TOOLSMITH;
            };
            villager.setVillagerData(villager.getVillagerData().setProfession(prof).setLevel(2));
            villager.moveTo(safePos.getX() + 0.5D, safePos.getY(), safePos.getZ() + 0.5D, 0.0F, 0.0F);
            if (role == LoreNpcRole.QUARTERMASTER || role == LoreNpcRole.SCAVENGER) {
                populateOutpostSalvageTrades(villager);
            }
            npc = villager;
        }

        finalizeNpc(npc, safePos, name, role.tag, 6);
        return level.addFreshEntity(npc);
    }

    @Nullable
    public static LoreNpcRole detectLoreNpcRole(@Nullable Entity entity) {
        if (entity == null) return null;
        Set<String> tags = entity.getTags();
        for (LoreNpcRole role : LoreNpcRole.values()) {
            if (tags.contains(role.tag)) return role;
        }
        return null;
    }

    /**
     * Rotates 3 translatable EN/RU lore lines and grants a one-time starter supply bundle per player.
     * Deliberately does NOT cancel the event so EasyNPC dialogs & {@code easynpc-x-ftb-quests-compat}
     * native quest turn-ins remain 100% functional!
     */
    @SubscribeEvent(priority = EventPriority.NORMAL)
    public static void onLoreNpcInteract(PlayerInteractEvent.EntityInteract event) {
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        if (!(event.getLevel() instanceof ServerLevel sl)) return;
        if (!(event.getEntity() instanceof ServerPlayer sp)) return;

        LoreNpcRole role = detectLoreNpcRole(event.getTarget());
        if (role == null) return;

        var pdata = sp.getPersistentData();
        long now = sl.getGameTime();
        String cdKey = "BaseNexusLoreTalkCd";
        if (pdata.contains(cdKey) && (now - pdata.getLong(cdKey)) < 15L) {
            return;
        }
        pdata.putLong(cdKey, now);

        String idxKey = "BaseNexusLoreLine_" + role.keySegment;
        int idx = pdata.getInt(idxKey);
        int lineNum = (idx % 3) + 1;
        pdata.putInt(idxKey, idx + 1);

        sp.displayClientMessage(Component.translatable(
                "message.basenexus.lore_npc." + role.keySegment + "." + lineNum), false);
        sl.playSound(null, event.getTarget().blockPosition(),
                SoundEvents.VILLAGER_YES, SoundSource.NEUTRAL, 0.7F, 1.0F);

        String rewardKey = "BaseNexusLoreReward_" + role.keySegment;
        if (!pdata.getBoolean(rewardKey)) {
            pdata.putBoolean(rewardKey, true);
            grantLoreNpcOneTimeReward(sp, role);
            sp.displayClientMessage(Component.translatable(
                    "message.basenexus.lore_npc." + role.keySegment + ".reward"), false);
            sl.playSound(null, sp.blockPosition(),
                    SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.65F, 1.25F);
        }
    }

    private static void grantLoreNpcOneTimeReward(ServerPlayer sp, LoreNpcRole role) {
        switch (role) {
            case QUARTERMASTER -> {
                giveItemSafe(sp, resolveItemStackCount("core_repair_kit", Items.IRON_INGOT, 1));
                giveItemSafe(sp, new ItemStack(Items.IRON_INGOT, 4));
            }
            case SCIENTIST -> {
                giveItemSafe(sp, resolveItemStackCount("bio_filter_mask", Items.PAPER, 1));
                giveItemSafe(sp, resolveItemStackCount("cryo_charge", Items.SNOWBALL, 1));
            }
            case RADIO_TECH -> {
                giveItemSafe(sp, resolveItemStackCount("emergency_spark_capacitor", Items.REDSTONE, 1));
                giveItemSafe(sp, resolveItemStackCount("energy_cable", Items.COPPER_INGOT, 4));
            }
            case SCAVENGER -> {
                giveItemSafe(sp, resolveItemStackCount("broken_rifle_parts", Items.COPPER_INGOT, 2));
                giveItemSafe(sp, new ItemStack(Items.REDSTONE, 6));
            }
        }
    }

    private static ItemStack resolveItemStackCount(String baseNexusPath, Item fallback, int count) {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, baseNexusPath);
        return new ItemStack(BuiltInRegistries.ITEM.getOptional(id).orElse(fallback), count);
    }

    private static void giveItemSafe(ServerPlayer sp, ItemStack stack) {
        if (stack.isEmpty()) return;
        if (!sp.getInventory().add(stack)) {
            sp.drop(stack, false);
        }
    }

    /**
     * Ticks all tracked Aegis-Nexus combat guards in {@code level} (idempotent per game tick).
     * Drives Prologue West Wing Virex Spore breach waves, applies a 20-tick target re-evaluation
     * cooldown with anti-spin LOS/vertical/horizontal gates, fires real TaCZ weapons via
     * {@link TaczNpcShooterBridge}, and emits throttled NPC radio subtitle cues.
     */
    public static void tickGuards(ServerLevel level) {
        if (level == null) return;
        long now = level.getGameTime();
        Long last = LAST_TICK_TIME.get(level);
        if (last != null && last == now) return;
        LAST_TICK_TIME.put(level, now);

        // Keep Prologue West Wing Virex Spore breach waves active during meltdown (loaded chunks + capped).
        SporeBridgeCompat.tickPrologueWestWingSporeWaves(level);

        // Keep surface Spore raiders focused on the surface T5 core & surface guards (not underground rooms!).
        if (now % SPORE_SURFACE_NUDGE_INTERVAL == 0L) {
            nudgeSurfaceSporeTowardCore(level);
        }

        Set<UUID> set = TRACKED_GUARDS.get(level);
        if (set == null || set.isEmpty()) return;

        Map<UUID, Long> missingSince = MISSING_GUARD_SINCE.computeIfAbsent(level, k -> new ConcurrentHashMap<>());
        List<UUID> snapshot;
        synchronized (set) {
            snapshot = new ArrayList<>(set);
        }

        boolean anyEngaged = false;
        Mob lastActiveGuard = null;

        for (UUID uuid : snapshot) {
            Entity entity = level.getEntity(uuid);
            if (entity == null) {
                // Prune unloaded/lost guard UUIDs after TTL to prevent memory leaks across chunk reloads.
                long firstMissing = missingSince.computeIfAbsent(uuid, k -> now);
                if (now - firstMissing >= MISSING_GUARD_PRUNE_TICKS) {
                    set.remove(uuid);
                    missingSince.remove(uuid);
                }
                continue;
            }
            missingSince.remove(uuid);
            if (!(entity instanceof Mob guard) || !guard.isAlive() || guard.isRemoved()) {
                set.remove(uuid);
                continue;
            }

            lastActiveGuard = guard;
            LivingEntity target = guard.getTarget();
            if (target != null && !canEngageTarget(guard, target)) {
                guard.setTarget(null);
                target = null;
            }

            // 20-tick target re-eval cooldown: hold valid LOS targets instead of ping-ponging.
            long nextRetarget = guard.getPersistentData().getLong(NBT_NEXT_RETARGET);
            if (now >= nextRetarget && (target == null || !canEngageTarget(guard, target))) {
                guard.getPersistentData().putLong(NBT_NEXT_RETARGET, now + GUARD_RETARGET_INTERVAL_TICKS);
                LivingEntity nearest = findNearestGuardTarget(level, guard, GUARD_TARGET_SCAN_RADIUS);
                if (nearest != null) {
                    guard.setTarget(nearest);
                    target = nearest;
                }
            }

            if (target != null && canEngageTarget(guard, target)) {
                anyEngaged = true;
                TaczNpcShooterBridge.tickArmedGuard(level, guard, target);
                if (TaczNpcShooterBridge.didJustStartReload(guard, now)) {
                    emitRadioCallout(level, guard, KEY_RELOAD, now, false);
                } else if (Boolean.FALSE.equals(LEVEL_WAS_ENGAGED.get(level))) {
                    emitRadioCallout(level, guard, level.random.nextBoolean() ? KEY_CONTACT : KEY_BREACH_WEST, now, true);
                } else if (level.random.nextInt(140) == 0) {
                    emitRadioCallout(level, guard, AMBIENT_COMBAT_KEYS[level.random.nextInt(AMBIENT_COMBAT_KEYS.length)], now, false);
                }
            } else {
                TaczNpcShooterBridge.tickArmedGuard(level, guard, null);
            }
        }

        if (anyEngaged) {
            LEVEL_WAS_ENGAGED.put(level, true);
            LAST_ENGAGED_TIME.put(level, now);
        } else if (Boolean.TRUE.equals(LEVEL_WAS_ENGAGED.get(level)) && lastActiveGuard != null) {
            long lastEng = LAST_ENGAGED_TIME.getOrDefault(level, 0L);
            if (now - lastEng >= SECTOR_CLEAR_DEBOUNCE_TICKS) {
                LEVEL_WAS_ENGAGED.put(level, false);
                emitRadioCallout(level, lastActiveGuard, KEY_SECTOR_CLEAR, now, true);
            }
        }
    }

    /**
     * True when target is valid, in LOS, and within stable aim geometry:
     * - Level/above: {@code |dy| <= 3.0m} and {@code horizSq >= 0.25} (anti-spin).
     * - Elevated watchtower firing DOWN: {@code target.Y < guard.Y && dy <= 10.0m && horizSq >= 4.0}
     *   so tower guards engage Spore mobs below without vertical spinning flips.
     */
    private static boolean canEngageTarget(Mob guard, @Nullable LivingEntity target) {
        if (!isValidGuardTarget(target)) return false;
        if (guard.distanceToSqr(target) > GUARD_TARGET_SCAN_RADIUS * GUARD_TARGET_SCAN_RADIUS) return false;
        if (guard.level() instanceof ServerLevel sl && !samePrologueVerticalLayer(sl, guard, target)) return false;
        double drop = guard.getY() - target.getY(); // positive when target is below guard
        double dx = target.getX() - guard.getX();
        double dz = target.getZ() - guard.getZ();
        double horizSq = dx * dx + dz * dz;
        if (drop > GUARD_MAX_VERT_DELTA) {
            if (drop > GUARD_MAX_VERT_DELTA_DOWN || horizSq < GUARD_MIN_HORIZ_SQ_TOWER) return false;
        } else {
            if (Math.abs(drop) > GUARD_MAX_VERT_DELTA || horizSq < GUARD_MIN_HORIZ_SQ) return false;
        }
        return guard.hasLineOfSight(target);
    }

    public static int getTrackedGuardCount(ServerLevel level) {
        Set<UUID> set = TRACKED_GUARDS.get(level);
        return set == null ? 0 : set.size();
    }

    /** Re-tracks spawned/reloaded Aegis-Nexus guards and strips hostile player goals on fallbacks. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onEntityJoinLevel(EntityJoinLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel sl)) return;
        if (!(event.getEntity() instanceof Mob mob)) return;
        if (!isAegisGuard(mob)) return;
        trackGuard(sl, mob.getUUID());
        realignCombatGuardAi(mob);
    }

    /** Guarantees an Aegis-Nexus guard NEVER targets players, scientists, traders, or sibling guards. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onGuardTargetChange(LivingChangeTargetEvent event) {
        if (!(event.getEntity() instanceof Mob mob) || mob.level().isClientSide()) return;
        if (!isAegisGuard(mob)) return;
        LivingEntity next = event.getNewAboutToBeSetTarget();
        if (next != null && !isValidGuardTarget(next)) {
            event.setCanceled(true);
        }
    }

    /**
     * Runs after {@code SporeBridgeCompat}'s HIGH handler: stops surface Spore monsters in Site-01
     * from ignoring the surface T5 courtyard battle to lock onto underground NPCs or players.
     */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void onPrologueSurfaceSporeTarget(LivingChangeTargetEvent event) {
        if (!ModIntegrations.hasSpore()) return;
        if (!(event.getEntity() instanceof Mob mob) || !(mob.level() instanceof ServerLevel sl)) return;
        if (!ModIntegrations.isSporeEntity(mob)) return;

        PrologueSavedData data = getActivePrologueData(sl);
        if (data == null || !isOnSurfaceSide(data, mob)) return;

        LivingEntity next = event.getNewAboutToBeSetTarget();
        if (next != null && !isOnSurfaceSide(data, next)) {
            LivingEntity surfaceGuard = findNearestSurfaceGuard(sl, data, mob.blockPosition(), SPORE_SURFACE_GUARD_AGGRO_RADIUS);
            if (surfaceGuard != null) {
                event.setNewAboutToBeSetTarget(surfaceGuard);
            } else {
                event.setCanceled(true);
            }
        }
    }

    /** Prevents friendly fire from Aegis-Nexus guard bullets/bolts hitting players or allied NPCs. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onGuardFriendlyFire(LivingIncomingDamageEvent event) {
        Entity attacker = event.getSource().getEntity();
        if (attacker == null || !isAegisGuard(attacker)) return;
        LivingEntity victim = event.getEntity();
        if (victim instanceof Player || isAegisGuard(victim)
                || victim.getTags().contains(BASENEXUS_NPC_TAG)) {
            event.setCanceled(true);
        }
    }

    /**
     * Optional helper to import an Easy NPC preset file via command when {@code easy_npc} is loaded.
     * Runs with suppressed output and returns {@code false} safely if Easy NPC is absent or preset missing.
     */
    public static boolean tryImportEasyNpcPreset(ServerLevel level, BlockPos pos, String presetResource) {
        if (!hasEasyNpc() || presetResource == null || presetResource.isBlank()) return false;
        try {
            String cmd = String.format("easy_npc preset import custom %s %d %d %d",
                    presetResource, pos.getX(), pos.getY(), pos.getZ());
            CommandSourceStack src = level.getServer().createCommandSourceStack()
                    .withLevel(level)
                    .withPosition(Vec3.atCenterOf(pos))
                    .withRotation(Vec2.ZERO)
                    .withPermission(2)
                    .withSuppressedOutput();
            int result = level.getServer().getCommands().getDispatcher().execute(cmd, src);
            return result > 0;
        } catch (Throwable t) {
            BaseNexusMod.LOGGER.debug("EasyNpcCompat: preset '{}' unavailable, using direct spawn fallback.", presetResource);
            return false;
        }
    }

    /** Populates practical FE / salvage trades on an Outpost survivor Villager. */
    public static void populateOutpostSalvageTrades(Villager villager) {
        MerchantOffers offers = new MerchantOffers();
        offers.add(new MerchantOffer(new ItemCost(Items.IRON_INGOT, 8), new ItemStack(Items.EMERALD, 2), 16, 4, 0.05F));
        offers.add(new MerchantOffer(new ItemCost(Items.COPPER_INGOT, 12), new ItemStack(Items.EMERALD, 2), 16, 4, 0.05F));
        offers.add(new MerchantOffer(new ItemCost(Items.REDSTONE, 16), new ItemStack(Items.EMERALD, 3), 12, 6, 0.05F));

        addOptionalOffer(offers, new ItemCost(Items.EMERALD, 6), Optional.of(new ItemCost(Items.REDSTONE, 8)),
                "emergency_spark_capacitor", 1, 6, 10);
        addOptionalOffer(offers, new ItemCost(Items.EMERALD, 5), Optional.of(new ItemCost(Items.IRON_INGOT, 4)),
                "core_repair_kit", 1, 6, 8);
        addOptionalOffer(offers, new ItemCost(Items.EMERALD, 4), Optional.empty(),
                "bio_filter_mask", 1, 8, 6);
        addOptionalOffer(offers, new ItemCost(Items.EMERALD, 4), Optional.empty(),
                "cryo_charge", 1, 8, 6);
        addOptionalOffer(offers, new ItemCost(Items.EMERALD, 5), Optional.empty(),
                "emp_disruptor", 1, 8, 8);
        addOptionalOffer(offers, new ItemCost(Items.EMERALD, 14), Optional.of(new ItemCost(Items.GOLD_INGOT, 4)),
                "nexus_relic_key", 1, 2, 16);

        villager.setOffers(offers);
    }

    private static void realignCombatGuardAi(Mob npc) {
        if (npc instanceof Pillager p) {
            p.setCanJoinRaid(false);
            p.setPatrolLeader(false);
            p.targetSelector.removeAllGoals(goal -> true);
            p.targetSelector.addGoal(1, new NearestAttackableTargetGoal<>(
                    p, Mob.class, 10, true, false, EasyNpcCompat::isValidGuardTarget));
        }
    }

    @Nullable
    private static LivingEntity findNearestGuardTarget(ServerLevel level, Mob guard, double radius) {
        AABB box = new AABB(guard.blockPosition()).inflate(radius, GUARD_MAX_VERT_DELTA_DOWN + 0.5D, radius);
        Vec3 origin = guard.position();
        List<Mob> candidates = level.getEntitiesOfClass(Mob.class, box, m -> canEngageTarget(guard, m));
        if (candidates.isEmpty()) return null;

        // Prioritize Virex Spore entities over generic vanilla mobs!
        return candidates.stream()
                .min(Comparator.<Mob>comparingInt(m -> ModIntegrations.isSporeEntity(m) ? 0 : 1)
                        .thenComparingDouble(m -> m.position().distanceToSqr(origin)))
                .orElse(null);
    }

    private static void emitRadioCallout(ServerLevel level, Mob guard, String key, long now, boolean highPriority) {
        RadioCalloutListener listener = radioCalloutListener;
        if (listener == null) return;
        Long prev = LAST_CALLOUT_TIME.get(level);
        long minGap = highPriority ? (MIN_RADIO_CALLOUT_GAP_TICKS / 2L) : MIN_RADIO_CALLOUT_GAP_TICKS;
        if (prev != null && now - prev < minGap) return;

        LAST_CALLOUT_TIME.put(level, now);
        try {
            listener.onCallout(level, guard, key);
        } catch (Throwable t) {
            BaseNexusMod.LOGGER.debug("EasyNpcCompat: radio callout listener failed: {}", t.toString());
        }
    }

    /** Equips real ZeroContact tactical helmet & standalone vest with clean dyed-leather fallback. */
    private static void equipGuardArmor(Mob npc, TaczNpcShooterBridge.GuardLoadout loadout, int variantSeed) {
        ItemStack helmet = ItemStack.EMPTY;
        ItemStack vest = ItemStack.EMPTY;

        if (hasZeroContact()) {
            helmet = resolveZeroContactItem(ZEROCONTACT_HELMETS, switch (loadout) {
                case HEAVY_MG -> 1; // bastion_black
                case SIDEARM -> 2;  // airframe
                case RIFLE -> variantSeed;
            });
            vest = resolveZeroContactItem(ZEROCONTACT_VESTS, switch (loadout) {
                case HEAVY_MG -> 0; // armor_6b43
                case SIDEARM -> 1;  // armor_6b23_2
                case RIFLE -> (variantSeed % 2 == 0) ? 2 : 3; // armor_thor_black / armor_defender_2
            });
        }

        npc.setItemSlot(EquipmentSlot.HEAD, helmet.isEmpty()
                ? dyedLeather(Items.LEATHER_HELMET, COLOR_SECURITY_LIME) : helmet);
        npc.setItemSlot(EquipmentSlot.CHEST, vest.isEmpty()
                ? dyedLeather(Items.LEATHER_CHESTPLATE, COLOR_SECURITY_WHITE) : vest);
        npc.setItemSlot(EquipmentSlot.LEGS, dyedLeather(Items.LEATHER_LEGGINGS, COLOR_SECURITY_BLACK));
        npc.setItemSlot(EquipmentSlot.FEET, dyedLeather(Items.LEATHER_BOOTS, COLOR_SECURITY_BLACK));
    }

    private static ItemStack resolveZeroContactItem(String[] candidates, int preferredIndex) {
        int len = candidates.length;
        for (int i = 0; i < len; i++) {
            String raw = candidates[(Math.abs(preferredIndex) + i) % len];
            ResourceLocation id = ResourceLocation.tryParse(raw);
            if (id == null) continue;
            Optional<Item> opt = BuiltInRegistries.ITEM.getOptional(id);
            if (opt.isPresent() && opt.get() != Items.AIR) {
                return new ItemStack(opt.get());
            }
        }
        return ItemStack.EMPTY;
    }

    private static void trackGuard(ServerLevel level, UUID uuid) {
        TRACKED_GUARDS.computeIfAbsent(level, k -> ConcurrentHashMap.newKeySet()).add(uuid);
        Map<UUID, Long> missing = MISSING_GUARD_SINCE.get(level);
        if (missing != null) missing.remove(uuid);
    }

    private static void addOptionalOffer(MerchantOffers offers, ItemCost primary, Optional<ItemCost> secondary,
                                         String itemPath, int count, int maxUses, int xp) {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, itemPath);
        Optional<Item> opt = BuiltInRegistries.ITEM.getOptional(id);
        if (opt.isEmpty()) return;
        ItemStack result = new ItemStack(opt.get(), count);
        if (secondary.isPresent()) {
            offers.add(new MerchantOffer(primary, secondary, result, maxUses, xp, 0.05F));
        } else {
            offers.add(new MerchantOffer(primary, result, maxUses, xp, 0.05F));
        }
    }

    @Nullable
    private static Mob trySpawnEasyNpcEntity(ServerLevel level, BlockPos pos, String entityPath, Component name) {
        try {
            ResourceLocation id = ResourceLocation.fromNamespaceAndPath(MOD_ID, entityPath);
            Optional<EntityType<?>> opt = BuiltInRegistries.ENTITY_TYPE.getOptional(id);
            if (opt.isEmpty()) return null;
            Entity created = opt.get().create(level);
            if (!(created instanceof Mob mob)) {
                if (created != null) created.discard();
                return null;
            }
            mob.moveTo(pos.getX() + 0.5D, pos.getY(), pos.getZ() + 0.5D, 0.0F, 0.0F);
            mob.setCustomName(name);
            mob.setCustomNameVisible(true);
            return mob;
        } catch (Throwable t) {
            BaseNexusMod.LOGGER.warn("EasyNpcCompat: failed spawning easy_npc:{}", entityPath, t);
            return null;
        }
    }

    private static void finalizeNpc(Mob npc, BlockPos homePos, Component name, String roleTag, int wanderRadius) {
        npc.setCustomName(name);
        npc.setCustomNameVisible(true);
        npc.setPersistenceRequired();
        npc.addTag(BASENEXUS_NPC_TAG);
        npc.addTag(roleTag);
        npc.restrictTo(homePos, wanderRadius);
        npc.getPersistentData().putLong("BaseNexusHomePos", homePos.asLong());
    }

    private static void preventEquipmentDrops(Mob mob) {
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            mob.setDropChance(slot, 0.0F);
        }
    }

    private static ItemStack dyedLeather(Item item, int argb) {
        ItemStack stack = new ItemStack(item);
        stack.set(DataComponents.DYED_COLOR, new DyedItemColor(argb, false));
        return stack;
    }

    private static ItemStack resolveItemStack(String baseNexusPath, Item fallback) {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, baseNexusPath);
        return new ItemStack(BuiltInRegistries.ITEM.getOptional(id).orElse(fallback));
    }

    private static Component resolveName(@Nullable String customName, String translationKey) {
        if (customName != null && !customName.isBlank()) {
            return Component.literal(customName);
        }
        return Component.translatable(translationKey);
    }

    private static Component resolveGuardName(@Nullable String customName) {
        if (customName != null && !customName.isBlank()) {
            String trimmed = customName.trim();
            if (trimmed.startsWith("Aegis-Nexus Guard #")) {
                String num = trimmed.substring("Aegis-Nexus Guard #".length()).trim();
                return Component.literal("Aegis Sec-" + num);
            }
            return Component.literal(trimmed);
        }
        return Component.translatable("entity.basenexus.npc.security_guard");
    }

    /**
     * Applies EasyNPC 7.25.0 offline-safe custom {@link ResourceLocation} skin (BEFORE addFreshEntity
     * so there is zero 1-tick Steve flash!), optional fallback variant (never assumed on slim!),
     * and {@code NAME_VISIBILITY} display attribute via pure reflection. Errors are logged once per key.
     */
    private static void applyEasyNpcAppearance(Mob npc, ResourceLocation customSkinTex,
                                               @Nullable String fallbackVariant, String nameVisibilityName) {
        boolean customSkinApplied = false;
        try {
            Class<?> skinCapCls = Class.forName("de.markusbordihn.easynpc.entity.easynpc.data.SkinDataCapable");
            if (skinCapCls.isInstance(npc)) {
                Class<?> skinEntryCls = Class.forName("de.markusbordihn.easynpc.data.skin.SkinDataEntry");
                Object entry = skinEntryCls.getMethod("createResourceLocationSkin", ResourceLocation.class)
                        .invoke(null, customSkinTex);
                skinCapCls.getMethod("setSkinDataEntry", skinEntryCls).invoke(npc, entry);
                customSkinApplied = true;
            } else {
                logReflectOnce("skin_not_capable:" + npc.getType(),
                        new IllegalStateException("Entity does not implement SkinDataCapable"));
            }
        } catch (Throwable t) {
            logReflectOnce("skin_resource_location:" + customSkinTex, t);
        }

        if (!customSkinApplied && fallbackVariant != null && !fallbackVariant.isBlank()) {
            try {
                Class<?> variantCap = Class.forName("de.markusbordihn.easynpc.entity.easynpc.data.VariantDataCapable");
                if (variantCap.isInstance(npc)) {
                    variantCap.getMethod("setSkinVariantType", String.class).invoke(npc, fallbackVariant);
                }
            } catch (Throwable t) {
                logReflectOnce("skin_variant_fallback:" + fallbackVariant, t);
            }
        }

        try {
            Class<?> displayCap = Class.forName("de.markusbordihn.easynpc.entity.easynpc.data.DisplayAttributeDataCapable");
            if (displayCap.isInstance(npc)) {
                @SuppressWarnings({"unchecked", "rawtypes"})
                Class<Enum> attrTypeCls = (Class<Enum>) Class.forName("de.markusbordihn.easynpc.data.display.DisplayAttributeType");
                @SuppressWarnings({"unchecked", "rawtypes"})
                Class<Enum> visTypeCls = (Class<Enum>) Class.forName("de.markusbordihn.easynpc.data.display.NameVisibilityType");
                Object attr = Enum.valueOf(attrTypeCls, "NAME_VISIBILITY");
                Object vis = Enum.valueOf(visTypeCls, nameVisibilityName);
                displayCap.getMethod("setDisplayAttribute", attrTypeCls, Enum.class).invoke(npc, attr, vis);
            }
        } catch (Throwable t) {
            logReflectOnce("display_name_vis:" + nameVisibilityName, t);
        }
    }

    private static void logReflectOnce(String key, Throwable t) {
        if (LOGGED_REFLECTION_ERRORS.add(key)) {
            BaseNexusMod.LOGGER.warn("EasyNpcCompat reflection [{}]: {}", key, t.toString());
        }
    }

    @Nullable
    private static BlockPos findSeparatedGuardSpawnPos(ServerLevel level, BlockPos requested) {
        if (isGuardSpawnClear(level, requested)) return requested;
        for (int r = 3; r <= 6; r++) {
            for (int i = 0; i < 12; i++) {
                double ang = (Math.PI * 2.0D * i) / 12.0D;
                BlockPos cand = requested.offset(
                        (int) Math.round(Math.cos(ang) * r), 0, (int) Math.round(Math.sin(ang) * r));
                BlockPos ground = snapToSurfaceStandable(level, cand);
                if (ground != null && isGuardSpawnClear(level, ground)) {
                    return ground;
                }
            }
        }
        return null;
    }

    private static boolean isGuardSpawnClear(ServerLevel level, BlockPos pos) {
        if (!level.isLoaded(pos)) return false;
        AABB check = new AABB(pos).inflate(MIN_GUARD_SEPARATION, 2.5D, MIN_GUARD_SEPARATION);
        Vec3 center = Vec3.atCenterOf(pos);
        for (Entity e : level.getEntities(null, check)) {
            if (!e.isAlive() || e.isRemoved() || !isAegisGuard(e)) continue;
            double dx = e.getX() - center.x;
            double dz = e.getZ() - center.z;
            if ((dx * dx + dz * dz) < MIN_GUARD_SEPARATION_SQ && Math.abs(e.getY() - pos.getY()) <= 2.5D) {
                return false;
            }
        }
        return true;
    }

    @Nullable
    private static BlockPos snapToSurfaceStandable(ServerLevel level, BlockPos around) {
        if (!level.isLoaded(around)) return null;
        for (int dy = 3; dy >= -3; dy--) {
            BlockPos feet = around.offset(0, dy, 0);
            BlockPos below = feet.below();
            BlockPos head = feet.above();
            if (level.getBlockState(below).isSolidRender(level, below)
                    && level.getBlockState(feet).getCollisionShape(level, feet).isEmpty()
                    && level.getBlockState(head).getCollisionShape(level, head).isEmpty()
                    && level.getFluidState(feet).isEmpty()) {
                return feet;
            }
        }
        return null;
    }

    @Nullable
    private static PrologueSavedData getActivePrologueData(ServerLevel level) {
        try {
            if (!PrologueSavedData.isPrologueActive(level)) return null;
            PrologueSavedData data = PrologueSavedData.get(level);
            if (!level.dimension().location().equals(data.getDimensionId())) return null;
            return data;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean isOnSurfaceSide(PrologueSavedData data, Entity e) {
        return e.getY() >= data.getSurfaceY() - SURFACE_LAYER_TOLERANCE;
    }

    private static boolean samePrologueVerticalLayer(ServerLevel level, Entity a, Entity b) {
        PrologueSavedData data = getActivePrologueData(level);
        if (data == null) return true;
        // Normal Overworld drop-pod squads outside Site-01 must NOT be restricted by Site-01's surfaceY.
        if (!PrologueSavedData.isInsideActiveSector01(level, a.blockPosition())
                && !PrologueSavedData.isInsideActiveSector01(level, b.blockPosition())) {
            return true;
        }
        return isOnSurfaceSide(data, a) == isOnSurfaceSide(data, b);
    }

    @Nullable
    private static LivingEntity findNearestSurfaceGuard(ServerLevel level, PrologueSavedData data,
                                                        BlockPos origin, double radius) {
        AABB search = new AABB(origin).inflate(radius, 12.0D, radius);
        Vec3 center = Vec3.atCenterOf(origin);
        return level.getEntitiesOfClass(LivingEntity.class, search,
                        g -> g.isAlive() && !g.isRemoved() && isAegisGuard(g) && isOnSurfaceSide(data, g))
                .stream()
                .min(Comparator.comparingDouble(g -> g.position().distanceToSqr(center)))
                .orElse(null);
    }

    /**
     * Redirects surface Virex Spore raiders in Site-01 toward the surface T5 core courtyard
     * (and nearby surface guards), clearing any erroneous underground NPC/player targets.
     */
    private static void nudgeSurfaceSporeTowardCore(ServerLevel level) {
        if (!ModIntegrations.hasSpore()) return;
        PrologueSavedData data = getActivePrologueData(level);
        if (data == null) return;
        BlockPos corePos = data.getCoreT5Pos();
        if (corePos == null || corePos.equals(BlockPos.ZERO)) return;

        double surfFloor = data.getSurfaceY() - SURFACE_LAYER_TOLERANCE;
        AABB scan = new AABB(corePos).inflate(SPORE_SURFACE_CORE_SCAN_RADIUS, 18.0D, SPORE_SURFACE_CORE_SCAN_RADIUS);
        for (Mob mob : level.getEntitiesOfClass(Mob.class, scan,
                m -> m.isAlive() && !m.isRemoved() && ModIntegrations.isSporeEntity(m))) {
            if (mob.getY() < surfFloor) continue;
            LivingEntity cur = mob.getTarget();
            boolean badUndergroundTarget = (cur != null && cur.getY() < surfFloor);
            if (badUndergroundTarget) {
                mob.setTarget(null);
                cur = null;
            }
            if (cur == null) {
                LivingEntity nearGuard = findNearestSurfaceGuard(level, data, mob.blockPosition(), SPORE_SURFACE_GUARD_AGGRO_RADIUS);
                if (nearGuard != null) {
                    mob.setTarget(nearGuard);
                } else if (mob.distanceToSqr(corePos.getX() + 0.5D, corePos.getY(), corePos.getZ() + 0.5D) > 25.0D) {
                    mob.getNavigation().moveTo(corePos.getX() + 0.5D, corePos.getY(), corePos.getZ() + 0.5D, 1.15D);
                }
            }
        }
    }
}
