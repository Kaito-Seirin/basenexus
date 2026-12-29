package com.basenexus.compat;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.BaseCoreBlockEntity;
import com.basenexus.block.BaseCoreRegistry;
import com.basenexus.block.DecoyBeaconBlockEntity;
import com.basenexus.block.InfectedCoreBlockEntity;
import com.basenexus.block.InfectedCoreRegistry;
import com.basenexus.block.ShieldShapeHelper;
import com.basenexus.prologue.PrologueSavedData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.IronGolem;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.entity.EntityMobGriefingEvent;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.entity.living.LivingDestroyBlockEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

import javax.annotation.Nullable;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Zero-hard-dependency Fungal Infection: Spore (2.2.0j) bridge.
 *
 * <p>NEVER reflects into Spore internal AI goal classes. Uses solely standard NeoForge events
 * and registry IDs verified against {@code spore_1.21.1_2.2.0j_neo.jar}.</p>
 *
 * <p>Registered explicitly via {@code NeoForge.EVENT_BUS.register(SporeBridgeCompat.class)}.</p>
 * <p>Server-side only. Zero client imports.</p>
 */
public final class SporeBridgeCompat {
    public static final double INFECTED_CORE_ALLY_RADIUS = 64.0D;
    public static final double PROLOGUE_GUARD_BIAS_RADIUS = 48.0D;
    public static final double PROLOGUE_DECOY_BIAS_RADIUS = 40.0D;
    public static final float BIO_PURGE_DAMAGE = 18.0F;
    public static final int MAX_PURGE_RADIUS = 20;

    public static final String PROLOGUE_WAVE_TAG = "basenexus_prologue_wave";
    private static final double SURFACE_LAYER_TOLERANCE = 3.0D;
    private static final double WAVE_PLAYER_NEAR_RADIUS = 112.0D;
    private static final int WEST_WING_WAVE_INTERVAL_TICKS = 115; // 100-130t steady siege cadence
    private static final int WEST_WING_STAGE1_MAX_ALIVE = 6;
    private static final int WEST_WING_MAX_ALIVE_SPORE = 44;
    private static final int WEST_WING_MIN_SPAWN = 6;
    private static final int WEST_WING_MAX_SPAWN = 9;
    private static final int WEST_BREACH_OUTER_DIST_MIN = 70;
    private static final int WEST_BREACH_OUTER_DIST_MAX = 76;
    private static final double WEST_BREACH_Z_SPREAD = 18.0D;

    /** Safe West Wing Virex Spore breach wave pools (verified in spore_1.21.1_2.2.0j_neo.jar). */
    private static final String[] WEST_WAVE_COMMON = {
            "spore:inf_human", "spore:inf_villager", "spore:inf_wanderer", "spore:inf_hazmat"
    };
    private static final String[] WEST_WAVE_ESCALATED = {
            "spore:knight", "spore:slasher", "spore:scamper", "spore:leaper", "spore:brute"
    };

    public static final int PROGRESSION_CACHE_TICKS = 200; // 10s
    public static final double DEFAULT_PROGRESSION_RADIUS = 64.0D;
    private static final int PROGRESSION_MYCELIUM_SCAN_RADIUS = 14;
    private static final int PROGRESSION_MYCELIUM_STEP = 2;

    /** Real Spore Calamity entity paths verified in spore_1.21.1_2.2.0j_neo.jar. */
    private static final Set<String> CALAMITY_PATHS = Set.of(
            "sieger", "howitzer", "gazenbreacher", "hindenburg",
            "leviathan", "hohlfresser", "stahl", "verfall", "gorgon", "kraken"
    );

    /** Spore Organoid / support Hive entity paths (outside Proto & Mound). */
    private static final Set<String> HIVE_ORGANOID_PATHS = Set.of(
            "vigil", "hivetumor", "braurei", "reconstructor", "delusioner", "usurper", "umarmed", "verva"
    );

    /** Immutable snapshot of real Spore + SporeWithin world progression around a position. */
    public record SporeProgressionSnapshot(
            int score,
            int maxTier,
            int globalHiveminds,
            int localProtos,
            int protoBiomass,
            int localMounds,
            int globalActiveMounds,
            int localVigils,
            int localCalamities,
            int myceliumSamples,
            boolean dominancePhase,
            boolean protoActiveFlag,
            boolean activeWorldEvent,
            String activeEventName,
            int worldEventScore,
            long computedAtGameTime
    ) {
        public static SporeProgressionSnapshot standalone(long gameTime) {
            return new SporeProgressionSnapshot(
                    0, 5, 0, 0, 0, 0, 0, 0, 0, 0,
                    false, false, false, "NONE", 0, gameTime);
        }
    }

    /** Lazy cached reflection handles for SporeSavedData / Proto / SporeWithin (zero hard dep!). */
    private static final class ProgressionHandles {
        @Nullable final Method sporeSavedDataGet;
        @Nullable final Method sporeGetAmountOfHiveminds;
        @Nullable final Method sporeGetHiveminds;
        @Nullable final Method protoGetBiomass;

        @Nullable final Method swDominanceActive;
        @Nullable final Method swProtoActive;
        @Nullable final Method swMoundTrackerGetActive;
        @Nullable final Method swMoundTrackerProtoActive;
        @Nullable final Method swWorldEventGet;
        @Nullable final Method swWorldEventGetCurrent;
        @Nullable final Method swWorldEventGetScore;

        ProgressionHandles() {
            Method sGet = null, sAmt = null, sList = null, pBio = null;
            try {
                Class<?> sd = Class.forName("com.Harbinger.Spore.ExtremelySusThings.SporeSavedData");
                sGet = findOptionalMethod(sd, "get", ServerLevel.class);
                sAmt = findOptionalMethod(sd, "getAmountOfHiveminds");
                sList = findOptionalMethod(sd, "getHiveminds", ServerLevel.class);
                Class<?> proto = Class.forName("com.Harbinger.Spore.Sentities.Organoids.Proto");
                pBio = findOptionalMethod(proto, "getBiomass");
            } catch (Throwable ignored) {
            }
            this.sporeSavedDataGet = sGet;
            this.sporeGetAmountOfHiveminds = sAmt;
            this.sporeGetHiveminds = sList;
            this.protoGetBiomass = pBio;

            Method domAct = null, pAct = null, mtGet = null, mtProto = null, weGet = null, weCur = null, weScore = null;
            try {
                Class<?> dom = Class.forName("com.sporewithin.util.DominancePhase");
                domAct = findOptionalMethod(dom, "active", ServerLevel.class);
            } catch (Throwable ignored) {}
            try {
                Class<?> pm = Class.forName("com.sporewithin.util.ProtoManager");
                pAct = findOptionalMethod(pm, "isProtoActiveInLevel", ServerLevel.class);
            } catch (Throwable ignored) {}
            try {
                Class<?> mt = Class.forName("com.sporewithin.util.MoundTracker");
                mtGet = findOptionalMethod(mt, "getActiveMounds", ServerLevel.class);
                mtProto = findOptionalMethod(mt, "isProtoActive", ServerLevel.class);
            } catch (Throwable ignored) {}
            try {
                Class<?> wed = Class.forName("com.sporewithin.event.world.SporeWorldEventData");
                weGet = findOptionalMethod(wed, "get", ServerLevel.class);
                weCur = findOptionalMethod(wed, "getCurrentEvent");
                weScore = findOptionalMethod(wed, "getEventScore");
            } catch (Throwable ignored) {}
            this.swDominanceActive = domAct;
            this.swProtoActive = pAct;
            this.swMoundTrackerGetActive = mtGet;
            this.swMoundTrackerProtoActive = mtProto;
            this.swWorldEventGet = weGet;
            this.swWorldEventGetCurrent = weCur;
            this.swWorldEventGetScore = weScore;
        }
    }

    private static volatile ProgressionHandles progressionHandles = null;
    private static final Map<String, SporeProgressionSnapshot> PROGRESSION_CACHE = new ConcurrentHashMap<>();

    private static ProgressionHandles getProgressionHandles() {
        ProgressionHandles h = progressionHandles;
        if (h != null) return h;
        synchronized (SporeBridgeCompat.class) {
            if (progressionHandles == null) {
                progressionHandles = new ProgressionHandles();
            }
            return progressionHandles;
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

    private static final Map<ServerLevel, Long> LAST_WAVE_CHECK_TIME =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<ServerLevel, Long> NEXT_WAVE_TIME =
            Collections.synchronizedMap(new WeakHashMap<>());

    /**
     * Clean static provider so Sector-01 bounds checks never risk circular class initialization.
     * Defaults lazily to {@link PrologueSavedData} methods on first call.
     */
    public interface PrologueBoundsProvider {
        boolean isMeltdownActive(ServerLevel level);
        boolean isInsideSector01(ServerLevel level, BlockPos pos);
        boolean isInsideActiveSector01(ServerLevel level, BlockPos pos);
        @Nullable AABB getActiveSector01Bounds(ServerLevel level);

        /** True whenever the Site-01 courtyard warzone is live (prologue active, incl. West Sector breach). */
        default boolean isSector01WarzoneActive(ServerLevel level) {
            return isMeltdownActive(level);
        }
    }

    private static final PrologueBoundsProvider DEFAULT_BOUNDS_PROVIDER = new PrologueBoundsProvider() {
        @Override
        public boolean isMeltdownActive(ServerLevel level) {
            try {
                return PrologueSavedData.isMeltdownActive(level);
            } catch (Throwable ignored) {
                return false;
            }
        }

        @Override
        public boolean isSector01WarzoneActive(ServerLevel level) {
            try {
                return PrologueSavedData.isPrologueActive(level);
            } catch (Throwable ignored) {
                return false;
            }
        }

        @Override
        public boolean isInsideSector01(ServerLevel level, BlockPos pos) {
            try {
                return PrologueSavedData.isInsideSector01(level, pos);
            } catch (Throwable ignored) {
                return false;
            }
        }

        @Override
        public boolean isInsideActiveSector01(ServerLevel level, BlockPos pos) {
            try {
                return PrologueSavedData.isInsideActiveSector01(level, pos);
            } catch (Throwable ignored) {
                return false;
            }
        }

        @Nullable
        @Override
        public AABB getActiveSector01Bounds(ServerLevel level) {
            try {
                return PrologueSavedData.getActiveSector01Bounds(level);
            } catch (Throwable ignored) {
                return null;
            }
        }
    };

    private static volatile PrologueBoundsProvider boundsProvider = DEFAULT_BOUNDS_PROVIDER;

    /** Spore heavy siege/boss mobs strictly banned inside Sector-01 prologue bounds. */
    private static final Set<String> BLOCKED_PROLOGUE_PATHS = Set.of(
            "griefer",
            "calamity",
            "sieger",
            "sieger_tail",
            "howitzer",
            "howit_arm",
            "tumoroid_nuke",
            "hindenburg",
            "gazenbreacher"
    );

    /** Spore projectile & hazard entity paths blocked by active BaseCore domes and cleared by Bio-Purge. */
    private static final Set<String> SPORE_PROJECTILE_PATHS = Set.of(
            "acid",
            "acid_ball",
            "bile",
            "harpoon",
            "spit",
            "thorn",
            "thrown_spear",
            "thrown_tool",
            "thrown_tumor",
            "tumoroid_nuke",
            "wave"
    );

    /** Surface mycelium / growth / fluid block paths cleared cleanly to AIR. */
    private static final Set<String> MYCELIUM_AIR_PATHS = Set.of(
            "acid",
            "bile_lump",
            "blomfung",
            "bloomfung2",
            "crusted_bile",
            "fungal_clamp",
            "fungal_roots",
            "fungal_stem_sapling",
            "growth_mycelium",
            "growths_big",
            "growths_small",
            "hanging_fungal_stem",
            "mycelium_veins",
            "rotten_branch",
            "rotten_bush",
            "rotten_crops",
            "rotten_fern",
            "rotten_grass",
            "rotten_scraps",
            "wall_growths",
            "wall_growths_big",
            "wall_growths_fleshy"
    );

    /** Converted terrain/biomass block paths replaced with walkable COARSE_DIRT. */
    private static final Set<String> MYCELIUM_GROUND_PATHS = Set.of(
            "biomass_block",
            "biomass_bulb",
            "biomass_lump",
            "calcified_biomass_block",
            "freeze_burned_biomass",
            "fungal_shell",
            "gastric_biomass_block",
            "membrane_block",
            "mycelium_block",
            "rooted_biomass",
            "rooted_mycelium",
            "sicken_biomass_block"
    );

    private SporeBridgeCompat() {}

    public static void setBoundsProvider(@Nullable PrologueBoundsProvider provider) {
        boundsProvider = provider != null ? provider : DEFAULT_BOUNDS_PROVIDER;
    }

    public static void resetBoundsProvider() {
        boundsProvider = DEFAULT_BOUNDS_PROVIDER;
    }

    public static boolean isSporeNamespace(@Nullable ResourceLocation id) {
        if (id == null) return false;
        String ns = id.getNamespace();
        return "spore".equals(ns) || "sporewithin".equals(ns);
    }

    public static boolean isBlockedPrologueSporeEntity(@Nullable Entity entity) {
        if (entity == null) return false;
        ResourceLocation id = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
        if (!isSporeNamespace(id)) return false;
        String path = id.getPath();
        return BLOCKED_PROLOGUE_PATHS.contains(path) || path.contains("calamity");
    }

    public static boolean isSporeProjectile(@Nullable Entity entity) {
        if (entity == null) return false;
        ResourceLocation id = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
        if (!isSporeNamespace(id)) return false;
        return SPORE_PROJECTILE_PATHS.contains(id.getPath());
    }

    public static boolean isGuardNpc(@Nullable Entity entity) {
        if (!(entity instanceof LivingEntity le) || !le.isAlive() || le.isRemoved()) return false;
        if (entity instanceof Player) return false;
        Set<String> tags = entity.getTags();
        if (tags.contains(EasyNpcCompat.AEGIS_GUARD_TAG)
                || tags.contains(EasyNpcCompat.GUARD_NPC_TAG)
                || tags.contains("basenexus_prologue_guard")
                || tags.contains("basenexus_security_guard")) {
            return true;
        }
        return entity instanceof IronGolem golem && golem.isPlayerCreated();
    }

    /**
     * Returns {@code true} if the given block state is a purgeable Spore surface mycelium,
     * growth, fluid, or biomass block.
     */
    public static boolean isPurgeableMyceliumBlock(BlockState state) {
        if (state == null || state.isAir()) return false;
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        if (!isSporeNamespace(id)) return false;
        String path = id.getPath();
        return MYCELIUM_AIR_PATHS.contains(path)
                || MYCELIUM_GROUND_PATHS.contains(path)
                || path.contains("mycelium")
                || path.contains("biomass");
    }

    /**
     * Event 1: Spore targeting rules via NeoForge {@link LivingChangeTargetEvent}.
     * <ul>
     *   <li>Near an {@link InfectedCoreBlockEntity} (64m): Spore mobs treat the Core and sibling
     *       Spore mobs as allies and rally against players actively hacking or liquidating it.</li>
     *   <li>Inside active Sector-01 bounds during {@code MELTDOWN}: bias Spore targeting toward
     *       Guard NPCs / active decoy beacons instead of unfairly tunneling fresh players.</li>
     * </ul>
     */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onLivingChangeTarget(LivingChangeTargetEvent event) {
        if (!(event.getEntity() instanceof Mob mob) || !(mob.level() instanceof ServerLevel sl)) return;
        LivingEntity nextTarget = event.getNewAboutToBeSetTarget();

        // Safety belt: never allow Aegis-Nexus guards to target players or friendly NPCs.
        if (EasyNpcCompat.isAegisGuard(mob)) {
            if (nextTarget != null && !EasyNpcCompat.isValidGuardTarget(nextTarget)) {
                event.setCanceled(true);
            }
            return;
        }

        if (!ModIntegrations.hasSpore()) return;
        if (!ModIntegrations.isSporeEntity(mob)) return;

        BlockPos mobPos = mob.blockPosition();

        // (a) InfectedCore alliance + liquidation defense rally (within 64m)
        InfectedCoreBlockEntity nearInfected = InfectedCoreRegistry.findNearestInfectedCore(
                sl, mobPos, INFECTED_CORE_ALLY_RADIUS);
        if (nearInfected != null) {
            if (nextTarget != null && ModIntegrations.isSporeEntity(nextTarget)) {
                event.setCanceled(true);
                return;
            }
            if (nearInfected.isLiquidating() || nearInfected.getHackProgress() > 0) {
                if (!(nextTarget instanceof Player p) || p.isCreative() || p.isSpectator()) {
                    Player threat = findNearestActivePlayer(sl, nearInfected.getBlockPos(), INFECTED_CORE_ALLY_RADIUS);
                    if (threat != null) {
                        event.setNewAboutToBeSetTarget(threat);
                        return;
                    }
                }
            }
        }

        // (b) Aegis-Nexus Site-01 warzone (breached West Sector & courtyard perimeter):
        //     bias Virex Spore waves toward BaseNexusAegisGuard defenders and decoy beacons
        //     so courtyard battles rage visibly and Cryo/Locker rooms remain safe.
        PrologueBoundsProvider provider = boundsProvider;
        if (provider.isSector01WarzoneActive(sl) && provider.isInsideActiveSector01(sl, mobPos)) {
            if (nextTarget != null && ModIntegrations.isSporeEntity(nextTarget)) {
                event.setCanceled(true);
                return;
            }
            AABB sectorBounds = provider.getActiveSector01Bounds(sl);
            if (nextTarget != null && !samePrologueVerticalLayer(sl, mob, nextTarget)) {
                LivingEntity guard = findNearestGuard(sl, mobPos, PROLOGUE_GUARD_BIAS_RADIUS, sectorBounds);
                if (guard != null) {
                    event.setNewAboutToBeSetTarget(guard);
                } else {
                    event.setCanceled(true);
                }
                return;
            }
            if (nextTarget == null || nextTarget instanceof Player) {
                LivingEntity guard = findNearestGuard(sl, mobPos, PROLOGUE_GUARD_BIAS_RADIUS, sectorBounds);
                if (guard != null) {
                    event.setNewAboutToBeSetTarget(guard);
                    return;
                }
            }
            if (nextTarget instanceof Player player) {
                BlockPos decoy = DecoyBeaconBlockEntity.findNearestActiveDecoy(sl, mobPos, PROLOGUE_DECOY_BIAS_RADIUS);
                if (decoy != null) {
                    event.setCanceled(true);
                    if (mob.tickCount % 10 == 0) {
                        mob.getNavigation().moveTo(decoy.getX() + 0.5D, decoy.getY(), decoy.getZ() + 0.5D, 1.15D);
                    }
                    return;
                }
                if (player.invulnerableTime > 20) {
                    event.setCanceled(true);
                }
            }
        }
    }

    /**
     * Event 2: Block forbidden heavy/siege Spore spawns inside Sector-01 prologue bounds,
     * and block Spore projectiles spawned inside an active BaseCore dome from outside attackers.
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onEntityJoinLevel(EntityJoinLevelEvent event) {
        if (!ModIntegrations.hasSpore()) return;
        if (!(event.getLevel() instanceof ServerLevel sl)) return;
        Entity entity = event.getEntity();
        if (!ModIntegrations.isSporeEntity(entity)) return;

        BlockPos pos = entity.blockPosition();
        if (isBlockedPrologueSporeEntity(entity) && boundsProvider.isInsideActiveSector01(sl, pos)) {
            event.setCanceled(true);
            BaseNexusMod.LOGGER.debug("SporeBridgeCompat: blocked prologue spawn of {} at {}",
                    BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()), pos);
            return;
        }

        if (isSporeProjectile(entity)) {
            BaseCoreBlockEntity dome = findActiveCoreDomeContaining(sl, entity.position());
            if (dome != null) {
                dome.damageCoreOrShield(6.0F, entity, false);
                sl.sendParticles(ParticleTypes.SPORE_BLOSSOM_AIR,
                        entity.getX(), entity.getY(), entity.getZ(), 6, 0.25D, 0.25D, 0.25D, 0.02D);
                event.setCanceled(true);
            }
        }
    }

    /**
     * Event 3: Stop in-flight Spore projectiles (spit, acid_ball, thrown_tumor, etc.)
     * from crossing into an active BaseCore dome.
     */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onSporeProjectileTick(EntityTickEvent.Pre event) {
        if (!ModIntegrations.hasSpore()) return;
        Entity entity = event.getEntity();
        if (entity.isRemoved() || entity.level().isClientSide()) return;
        if (!isSporeProjectile(entity)) return;
        ServerLevel sl = (ServerLevel) entity.level();

        BaseCoreBlockEntity dome = findActiveCoreDomeContaining(sl, entity.position());
        if (dome != null) {
            dome.damageCoreOrShield(6.0F, entity, false);
            sl.sendParticles(ParticleTypes.ELECTRIC_SPARK,
                    entity.getX(), entity.getY(), entity.getZ(), 8, 0.2D, 0.2D, 0.2D, 0.04D);
            entity.discard();
        }
    }

    /**
     * Event 4: Strictly prevent Spore or block-destroying explosions inside Sector-01 prologue bounds.
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onExplosionStart(ExplosionEvent.Start event) {
        if (!(event.getLevel() instanceof ServerLevel sl)) return;
        Explosion explosion = event.getExplosion();
        BlockPos center = BlockPos.containing(explosion.center());
        PrologueBoundsProvider provider = boundsProvider;

        boolean isSporeExplosion = ModIntegrations.hasSpore()
                && (ModIntegrations.isSporeEntity(explosion.getDirectSourceEntity())
                || ModIntegrations.isSporeEntity(explosion.getIndirectSourceEntity()));

        if (isSporeExplosion && provider.isInsideSector01(sl, center)) {
            event.setCanceled(true);
            return;
        }
        if (provider.isInsideActiveSector01(sl, center) && explosion.interactsWithBlocks()) {
            event.setCanceled(true);
        }
    }

    /**
     * Event 5: Stop Spore entities from placing mycelium/growth blocks inside active BaseCore domes
     * or inside active Sector-01 prologue bounds.
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onEntityPlaceBlock(BlockEvent.EntityPlaceEvent event) {
        if (!ModIntegrations.hasSpore()) return;
        if (!(event.getLevel() instanceof ServerLevel sl)) return;

        Entity placer = event.getEntity();
        boolean sporeActor = placer != null && ModIntegrations.isSporeEntity(placer);
        boolean sporeBlock = isPurgeableMyceliumBlock(event.getPlacedBlock());
        if (!sporeActor && !sporeBlock) return;

        BlockPos pos = event.getPos();
        if (boundsProvider.isInsideActiveSector01(sl, pos)) {
            event.setCanceled(true);
            return;
        }
        if (findActiveCoreDomeContaining(sl, Vec3.atCenterOf(pos)) != null) {
            event.setCanceled(true);
        }
    }

    /**
     * Event 6: Stop Spore entities from breaking blocks inside active Sector-01 or active BaseCore domes.
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLivingDestroyBlock(LivingDestroyBlockEvent event) {
        if (!ModIntegrations.hasSpore()) return;
        if (!(event.getEntity().level() instanceof ServerLevel sl)) return;
        if (!ModIntegrations.isSporeEntity(event.getEntity())) return;

        BlockPos pos = event.getPos();
        if (boundsProvider.isInsideActiveSector01(sl, pos)
                || findActiveCoreDomeContaining(sl, Vec3.atCenterOf(pos)) != null) {
            event.setCanceled(true);
        }
    }

    /**
     * Event 7: Deny Spore mob griefing inside active Sector-01 or active BaseCore domes.
     */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onEntityMobGriefing(EntityMobGriefingEvent event) {
        if (!ModIntegrations.hasSpore()) return;
        Entity entity = event.getEntity();
        if (entity == null || !(entity.level() instanceof ServerLevel sl)) return;
        if (!ModIntegrations.isSporeEntity(entity)) return;

        if (boundsProvider.isInsideActiveSector01(sl, entity.blockPosition())
                || findActiveCoreDomeContaining(sl, entity.position()) != null) {
            event.setCanGrief(false);
        }
    }

    /**
     * Explicitly rallies nearby Spore mobs (within 64m) to defend an {@link InfectedCoreBlockEntity}
     * against a player hacking or liquidating it. Safe no-op when Spore is not installed.
     *
     * @return number of Spore mobs rallied
     */
    public static int rallySporeNearInfectedCore(ServerLevel level, InfectedCoreBlockEntity core,
                                                 @Nullable LivingEntity offender) {
        if (!ModIntegrations.hasSpore() || level == null || core == null) return 0;
        LivingEntity target = offender;
        if (target == null || (target instanceof Player p && (p.isCreative() || p.isSpectator()))) {
            target = findNearestActivePlayer(level, core.getBlockPos(), INFECTED_CORE_ALLY_RADIUS);
        }
        if (target == null || !target.isAlive()) return 0;

        AABB box = new AABB(core.getBlockPos()).inflate(INFECTED_CORE_ALLY_RADIUS);
        int rallied = 0;
        for (Mob mob : level.getEntitiesOfClass(Mob.class, box, ModIntegrations::isSporeEntity)) {
            if (mob.isAlive() && !mob.isRemoved()) {
                mob.setTarget(target);
                rallied++;
            }
        }
        return rallied;
    }

    /**
     * Spawns capped Virex Spore breach threat waves at {@code PrologueSavedData.getWestSporeSpawnPoints()}
     * during Site-01 {@code MELTDOWN}, strictly respecting loaded chunks, entity cap, and heavy-boss bans.
     * Idempotent per game tick. Safe no-op returning {@code 0} when Spore is not loaded.
     */
    public static int tickPrologueWestWingSporeWaves(ServerLevel level) {
        if (!ModIntegrations.hasSpore() || level == null) return 0;
        long now = level.getGameTime();
        Long last = LAST_WAVE_CHECK_TIME.get(level);
        if (last != null && last == now) return 0;
        LAST_WAVE_CHECK_TIME.put(level, now);

        PrologueSavedData data;
        try {
            if (!PrologueSavedData.isPrologueActive(level)) return 0;
            data = PrologueSavedData.get(level);
            if (!level.dimension().location().equals(data.getDimensionId())) return 0;
        } catch (Throwable ignored) {
            return 0;
        }

        // Tiered surface cutscene gate:
        // 0 = SILENT (B2) -> ZERO spawns; 1 = GALLERY_TEASE -> cap 6; 2 = FULL_BATTLE -> cap 28.
        int stage = getPrologueSurfaceStage(level, data);
        if (stage <= 0) return 0;

        List<BlockPos> spawnPoints = data.getWestSporeSpawnPoints();
        if (spawnPoints == null || spawnPoints.isEmpty()) return 0;

        BlockPos coreAnchor = PrologueSavedData.getSurfaceCorePos(level);
        if (coreAnchor == null || coreAnchor.equals(BlockPos.ZERO)) {
            coreAnchor = spawnPoints.get(0);
        }
        // Prevent unloaded-chunk infinite-wave trap: require an online player within 96m!
        if (!anyOnlinePlayerNear(level, coreAnchor, WAVE_PLAYER_NEAR_RADIUS)) return 0;

        long nextAllowed = NEXT_WAVE_TIME.getOrDefault(level, now + 40L);
        if (now < nextAllowed) {
            NEXT_WAVE_TIME.putIfAbsent(level, nextAllowed);
            return 0;
        }
        NEXT_WAVE_TIME.put(level, now + WEST_WING_WAVE_INTERVAL_TICKS);

        int maxAlive = (stage == 1) ? WEST_WING_STAGE1_MAX_ALIVE : WEST_WING_MAX_ALIVE_SPORE;

        // Expand count box to cover the outer West Breach staging lane (~68-74m west of corePos).
        AABB bounds = boundsProvider.getActiveSector01Bounds(level);
        AABB capBox = new AABB(coreAnchor).inflate(82.0D, 24.0D, 56.0D);
        if (bounds != null) {
            capBox = capBox.minmax(bounds.inflate(16.0D));
        }
        int aliveSpore = level.getEntitiesOfClass(Mob.class, capBox,
                m -> m.isAlive() && !m.isRemoved() && ModIntegrations.isSporeEntity(m)).size();
        if (aliveSpore >= maxAlive) return 0;

        // Collect fallback western anchors ONLY (never spawn behind East Garrison guards!).
        int surfY = data.getSurfaceY();
        List<BlockPos> westernLoadedPoints = new ArrayList<>();
        for (BlockPos bp : spawnPoints) {
            if (bp.getX() < coreAnchor.getX() - 12 && level.isLoaded(bp) && level.hasChunkAt(bp)) {
                westernLoadedPoints.add(bp);
            }
        }

        // For Stage 2 full siege, prioritize spawning OUTSIDE the West Shield Breach perimeter (68-74m west).
        boolean hasOuterWestLoaded = false;
        if (stage >= 2) {
            BlockPos probeOuter = new BlockPos(coreAnchor.getX() - WEST_BREACH_OUTER_DIST_MIN, surfY, coreAnchor.getZ());
            hasOuterWestLoaded = level.isLoaded(probeOuter) && level.hasChunkAt(probeOuter);
        }
        if (!hasOuterWestLoaded && westernLoadedPoints.isEmpty()) return 0;

        boolean escalated = stage >= 2 && data.getMeltdownTicksRemaining() < (data.getMeltdownDurationTicks() / 2);
        List<EntityType<?>> pool = resolveSporeWavePool(escalated);
        if (pool.isEmpty()) return 0;

        int remainingRoom = maxAlive - aliveSpore;
        int burst = (stage == 1)
                ? (1 + level.random.nextInt(2))
                : (WEST_WING_MIN_SPAWN + level.random.nextInt(WEST_WING_MAX_SPAWN - WEST_WING_MIN_SPAWN + 1));
        int want = Math.min(remainingRoom, burst);
        int spawned = 0;

        for (int i = 0; i < want; i++) {
            BlockPos anchor = null;
            if (stage >= 2) {
                anchor = pickOuterWestBreachSpawn(level, coreAnchor, surfY);
            }
            if (anchor == null && !westernLoadedPoints.isEmpty()) {
                anchor = westernLoadedPoints.get(level.random.nextInt(westernLoadedPoints.size()));
            }
            if (anchor == null) continue;

            EntityType<?> chosenType = pool.get(level.random.nextInt(pool.size()));
            Entity created = chosenType.create(level);
            if (!(created instanceof Mob mob)) {
                if (created != null) created.discard();
                continue;
            }
            if (isBlockedPrologueSporeEntity(mob)) {
                mob.discard();
                continue;
            }
            double sx = anchor.getX() + 0.5D + (level.random.nextDouble() - 0.5D) * 2.0D;
            double sy = anchor.getY();
            double sz = anchor.getZ() + 0.5D + (level.random.nextDouble() - 0.5D) * 2.0D;
            mob.moveTo(sx, sy, sz, -90.0F, 0.0F); // Facing east straight into the West Breach!
            mob.addTag(PROLOGUE_WAVE_TAG);

            // Always bias forward march straight into the T5 courtyard; engage guards if within reach.
            mob.getNavigation().moveTo(coreAnchor.getX() + 0.5D, coreAnchor.getY(), coreAnchor.getZ() + 0.5D, 1.28D);
            LivingEntity guard = findNearestGuard(level, anchor, 52.0D, capBox);
            if (guard != null) {
                mob.setTarget(guard);
            }

            if (level.addFreshEntity(mob)) {
                level.sendParticles(ParticleTypes.CRIMSON_SPORE, sx, sy + 1.0D, sz, 10, 0.45D, 0.6D, 0.45D, 0.03D);
                spawned++;
            }
        }
        return spawned;
    }

    /** Picks a loaded ground-snapped spawn spot 68-74m west of coreAnchor (outside the West Shield Breach). */
    @Nullable
    public static BlockPos pickOuterWestBreachSpawn(ServerLevel level, BlockPos coreAnchor, int surfY) {
        int dist = WEST_BREACH_OUTER_DIST_MIN
                + level.random.nextInt(WEST_BREACH_OUTER_DIST_MAX - WEST_BREACH_OUTER_DIST_MIN + 1);
        int dz = (int) Math.round((level.random.nextDouble() - 0.5D) * (WEST_BREACH_Z_SPREAD * 2.0D));
        int bx = coreAnchor.getX() - dist;
        int bz = coreAnchor.getZ() + dz;
        BlockPos probe = new BlockPos(bx, surfY, bz);
        if (!level.isLoaded(probe) || !level.hasChunkAt(probe)) return null;
        for (int dy = 6; dy >= -6; dy--) {
            BlockPos feet = new BlockPos(bx, surfY + dy, bz);
            BlockPos below = feet.below();
            BlockPos head = feet.above();
            if (level.getBlockState(below).isSolidRender(level, below)
                    && level.getBlockState(feet).getCollisionShape(level, feet).isEmpty()
                    && level.getBlockState(head).getCollisionShape(level, head).isEmpty()
                    && level.getFluidState(feet).isEmpty()) {
                return feet;
            }
        }
        return probe;
    }

    private static int getPrologueSurfaceStage(ServerLevel level, PrologueSavedData data) {
        // Call PrologueSavedData.getSurfaceStage(ServerLevel) reflectively until all V23 modules land.
        try {
            Method m = PrologueSavedData.class.getMethod("getSurfaceStage", ServerLevel.class);
            Object r = m.invoke(null, level);
            if (r instanceof Number n) return n.intValue();
        } catch (NoSuchMethodException ignored) {
            try {
                Method inst = PrologueSavedData.class.getMethod("getSurfaceStage");
                Object r = inst.invoke(data);
                if (r instanceof Number n) return n.intValue();
            } catch (Throwable ignored2) {
            }
        } catch (Throwable ignored) {
        }
        return data.getState() == PrologueSavedData.State.MELTDOWN ? 2 : 0;
    }

    private static boolean anyOnlinePlayerNear(ServerLevel level, BlockPos center, double radius) {
        double rSq = radius * radius;
        Vec3 c = Vec3.atCenterOf(center);
        for (ServerPlayer sp : level.players()) {
            if (sp.isAlive() && !sp.isRemoved() && sp.position().distanceToSqr(c) <= rSq) {
                return true;
            }
        }
        return false;
    }

    private static List<EntityType<?>> resolveSporeWavePool(boolean escalated) {
        List<EntityType<?>> types = new ArrayList<>();
        String[] source = escalated ? WEST_WAVE_ESCALATED : WEST_WAVE_COMMON;
        for (String raw : source) {
            ResourceLocation id = ResourceLocation.tryParse(raw);
            if (id == null) continue;
            Optional<EntityType<?>> opt = BuiltInRegistries.ENTITY_TYPE.getOptional(id);
            opt.ifPresent(types::add);
        }
        if (types.isEmpty() && escalated) {
            for (String raw : WEST_WAVE_COMMON) {
                ResourceLocation id = ResourceLocation.tryParse(raw);
                if (id == null) continue;
                BuiltInRegistries.ENTITY_TYPE.getOptional(id).ifPresent(types::add);
            }
        }
        return types;
    }

    /**
     * Sweeps a capped area around {@code center} to damage/purge Spore entities and safely clear
     * {@code spore:*} / {@code sporewithin:*} surface mycelium, growths, bile, acid, and biomass.
     * Safe no-op returning {@code 0} when Spore is absent.
     *
     * @return total count of Spore entities damaged/cleared + mycelium blocks cleaned
     */
    public static int applyBioPurgeToSpore(ServerLevel level, BlockPos center, double radius) {
        if (!ModIntegrations.hasSpore() || level == null || center == null || radius <= 0.0D) {
            return 0;
        }
        double clampedRadius = Math.min(radius, MAX_PURGE_RADIUS);
        double rSq = clampedRadius * clampedRadius;
        int affected = 0;

        // 1. Damage Spore living mobs and discard Spore projectile/acid hazards.
        AABB box = new AABB(center).inflate(clampedRadius);
        for (Entity entity : level.getEntities(null, box)) {
            if (entity.isRemoved() || !ModIntegrations.isSporeEntity(entity)) continue;
            if (entity.position().distanceToSqr(Vec3.atCenterOf(center)) > rSq) continue;

            if (entity instanceof LivingEntity living) {
                living.hurt(level.damageSources().magic(), BIO_PURGE_DAMAGE);
                living.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SLOWDOWN, 100, 1));
                living.addEffect(new MobEffectInstance(MobEffects.GLOWING, 80, 0));
                level.sendParticles(ParticleTypes.END_ROD,
                        living.getX(), living.getY() + living.getBbHeight() * 0.5D, living.getZ(),
                        6, 0.3D, 0.35D, 0.3D, 0.04D);
                affected++;
            } else if (isSporeProjectile(entity) || isScentOrHazard(entity)) {
                level.sendParticles(ParticleTypes.CLOUD,
                        entity.getX(), entity.getY() + 0.2D, entity.getZ(),
                        4, 0.2D, 0.2D, 0.2D, 0.02D);
                entity.discard();
                affected++;
            }
        }

        // 2. Safely clear loaded spore:* surface mycelium & biomass blocks.
        int ir = (int) Math.ceil(clampedRadius);
        int iy = Math.min(ir, 8);
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        int clearedBlocks = 0;
        for (int dx = -ir; dx <= ir; dx++) {
            for (int dz = -ir; dz <= ir; dz++) {
                if (dx * dx + dz * dz > rSq) continue;
                for (int dy = -iy; dy <= iy; dy++) {
                    if (dx * dx + dy * dy + dz * dz > rSq) continue;
                    cursor.set(center.getX() + dx, center.getY() + dy, center.getZ() + dz);
                    if (!level.isLoaded(cursor)) continue;
                    BlockState state = level.getBlockState(cursor);
                    if (clearMyceliumBlockIfMatch(level, cursor, state)) {
                        clearedBlocks++;
                    }
                }
            }
        }

        if (clearedBlocks > 0 || affected > 0) {
            level.playSound(null, center, SoundEvents.FIRE_EXTINGUISH, SoundSource.BLOCKS, 0.7F, 1.35F);
            level.sendParticles(ParticleTypes.WHITE_ASH,
                    center.getX() + 0.5D, center.getY() + 1.0D, center.getZ() + 0.5D,
                    Math.min(32, 6 + clearedBlocks), clampedRadius * 0.35D, 0.6D, clampedRadius * 0.35D, 0.02D);
        }
        return affected + clearedBlocks;
    }

    /**
     * Bounded helper to clear any residual Spore mycelium inside an active {@link BaseCoreBlockEntity}
     * shield dome without causing large lag spikes.
     */
    public static int purgeMyceliumInsideCoreDome(ServerLevel level, BaseCoreBlockEntity core, int maxBlocksCleared) {
        if (!ModIntegrations.hasSpore() || core == null || !core.isShieldActive() || maxBlocksCleared <= 0) {
            return 0;
        }
        BlockPos center = core.getBlockPos();
        int scanRadius = Math.min(core.getShieldRadius(), MAX_PURGE_RADIUS);
        int rSq = scanRadius * scanRadius;
        int cleared = 0;
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int dx = -scanRadius; dx <= scanRadius && cleared < maxBlocksCleared; dx++) {
            for (int dz = -scanRadius; dz <= scanRadius && cleared < maxBlocksCleared; dz++) {
                if (dx * dx + dz * dz > rSq) continue;
                for (int dy = -6; dy <= 8 && cleared < maxBlocksCleared; dy++) {
                    cursor.set(center.getX() + dx, center.getY() + dy, center.getZ() + dz);
                    if (!level.isLoaded(cursor)) continue;
                    BlockState state = level.getBlockState(cursor);
                    if (isPurgeableMyceliumBlock(state)
                            && ShieldShapeHelper.isInside(core, Vec3.atCenterOf(cursor))) {
                        if (clearMyceliumBlockIfMatch(level, cursor, state)) {
                            cleared++;
                        }
                    }
                }
            }
        }
        return cleared;
    }

    private static boolean clearMyceliumBlockIfMatch(ServerLevel level, BlockPos pos, BlockState state) {
        if (state.isAir()) return false;
        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        if (!isSporeNamespace(id)) return false;
        String path = id.getPath();

        Block replacement;
        if (MYCELIUM_AIR_PATHS.contains(path)) {
            replacement = Blocks.AIR;
        } else if (MYCELIUM_GROUND_PATHS.contains(path) || path.contains("mycelium") || path.contains("biomass")) {
            replacement = Blocks.COARSE_DIRT;
        } else {
            return false;
        }
        return level.setBlock(pos, replacement.defaultBlockState(), Block.UPDATE_CLIENTS);
    }

    private static boolean isScentOrHazard(Entity entity) {
        ResourceLocation id = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType());
        if (!isSporeNamespace(id)) return false;
        String path = id.getPath();
        return "scent".equals(path) || "corpse_piece".equals(path);
    }

    @Nullable
    private static BaseCoreBlockEntity findActiveCoreDomeContaining(ServerLevel level, Vec3 pos) {
        List<BaseCoreBlockEntity> cores = BaseCoreRegistry.getCores(level);
        if (cores.isEmpty()) return null;
        for (BaseCoreBlockEntity core : cores) {
            if (core.isShieldActive() && ShieldShapeHelper.isInside(core, pos)) {
                return core;
            }
        }
        return null;
    }

    @Nullable
    private static Player findNearestActivePlayer(ServerLevel level, BlockPos origin, double radius) {
        double rSq = radius * radius;
        Vec3 center = Vec3.atCenterOf(origin);
        return level.players().stream()
                .filter(p -> p.isAlive() && !p.isCreative() && !p.isSpectator())
                .filter(p -> p.position().distanceToSqr(center) <= rSq)
                .min(Comparator.comparingDouble(p -> p.position().distanceToSqr(center)))
                .orElse(null);
    }

    /**
     * Computes the real Spore + SporeWithin outbreak progression score around {@code center}.
     * Cached for {@value #PROGRESSION_CACHE_TICKS} ticks (10s) so calling from ticks/Jade is free.
     *
     * <p>Reads {@code SporeSavedData}, {@code Proto.getBiomass()}, {@code DominancePhase},
     * {@code ProtoManager}, {@code MoundTracker}, {@code SporeWorldEventData} via pure reflection,
     * plus a loaded-only entity census (Proto/Mound/Vigil/Calamity) and sparse mycelium sample.</p>
     */
    public static int computeSporeProgressionScore(ServerLevel level, BlockPos center, double radius) {
        return getSporeProgression(level, center, radius).score();
    }

    /**
     * Maps real Spore outbreak growth to the maximum allowed Infected Core tier ({@code 0..5}).
     * When Spore is not installed at all, returns {@code 5} so standalone BaseNexus stays playable.
     */
    public static int getMaxAllowedInfectedCoreTier(ServerLevel level, BlockPos center) {
        return getSporeProgression(level, center, DEFAULT_PROGRESSION_RADIUS).maxTier();
    }

    /**
     * Returns a concise diagnostic summary for Jade / chat tooltips explaining why an Infected
     * Core is currently capped or awaiting further Hive maturation.
     */
    public static String describeSporeProgression(ServerLevel level, BlockPos center) {
        if (level == null || center == null) return "Spore progression unavailable";
        if (!ModIntegrations.hasSpore()) {
            return "Standalone mode (Spore absent) — Infected Core unrestricted (max T5)";
        }
        SporeProgressionSnapshot s = getSporeProgression(level, center, DEFAULT_PROGRESSION_RADIUS);
        String nextHint = switch (s.maxTier()) {
            case 0 -> "Next T1: >=12 pts or 12+ mycelium / 1 Mound";
            case 1 -> "Next T2: >=30 pts + Mound/Vigil/Proto/event";
            case 2 -> "Next T3: >=55 pts + ProtoMind or 2+ Vigils / 3+ Mounds";
            case 3 -> "Next T4: >=90 pts + ProtoMind/Calamity/Dominance Phase";
            case 4 -> "Next T5: >=130 pts + ProtoMind + (Calamity/Dominance/Biomass>=120/2+ Protos)";
            default -> "Hive fully matured (Protomind Leviathan unlocked)";
        };
        StringBuilder sb = new StringBuilder();
        sb.append("Cap T").append(s.maxTier()).append("/5")
                .append(" (score ").append(s.score()).append(") | ")
                .append("Hive=").append(s.globalHiveminds())
                .append(" Proto=").append(s.localProtos())
                .append(" Bio=").append(s.protoBiomass())
                .append(" Mnd=").append(s.localMounds()).append('/').append(s.globalActiveMounds())
                .append(" Vig=").append(s.localVigils())
                .append(" Cal=").append(s.localCalamities())
                .append(" Myc=").append(s.myceliumSamples());
        if (s.dominancePhase()) sb.append(" [DOMINANCE]");
        if (s.activeWorldEvent()) sb.append(" [EVENT:").append(s.activeEventName()).append(']');
        sb.append(" | ").append(nextHint);
        return sb.toString();
    }

    /** Clears the 10-second Spore progression cache (handy for admin commands/tests). */
    public static void clearSporeProgressionCache() {
        PROGRESSION_CACHE.clear();
    }

    /**
     * Returns the cached {@link SporeProgressionSnapshot} (200-tick / 10s TTL) for {@code (level, center, radius)}.
     */
    public static SporeProgressionSnapshot getSporeProgression(ServerLevel level, BlockPos center, double radius) {
        if (level == null || center == null) return SporeProgressionSnapshot.standalone(0L);
        long now = level.getGameTime();
        if (!ModIntegrations.hasSpore()) {
            return SporeProgressionSnapshot.standalone(now);
        }

        double clampedRadius = Math.max(16.0D, Math.min(128.0D, radius));
        String cacheKey = level.dimension().location() + "@" + center.asLong() + "#" + ((int) clampedRadius);
        SporeProgressionSnapshot cached = PROGRESSION_CACHE.get(cacheKey);
        if (cached != null && now >= cached.computedAtGameTime()
                && (now - cached.computedAtGameTime()) < PROGRESSION_CACHE_TICKS) {
            return cached;
        }

        ProgressionHandles h = getProgressionHandles();

        // 1. Global SporeSavedData (hiveminds + live Proto biomass).
        int globalHiveminds = 0;
        int protoBiomass = 0;
        if (h.sporeSavedDataGet != null) {
            try {
                Object sd = h.sporeSavedDataGet.invoke(null, level);
                if (sd != null && h.sporeGetAmountOfHiveminds != null) {
                    Object amt = h.sporeGetAmountOfHiveminds.invoke(sd);
                    if (amt instanceof Number n) globalHiveminds = Math.max(0, n.intValue());
                }
                if (h.sporeGetHiveminds != null && h.protoGetBiomass != null) {
                    Object listObj = h.sporeGetHiveminds.invoke(null, level);
                    if (listObj instanceof Collection<?> protos) {
                        if (protos.size() > globalHiveminds) globalHiveminds = protos.size();
                        for (Object proto : protos) {
                            if (proto == null) continue;
                            try {
                                Object bio = h.protoGetBiomass.invoke(proto);
                                if (bio instanceof Number bn) protoBiomass += Math.max(0, bn.intValue());
                            } catch (Throwable ignored) {}
                        }
                    }
                }
            } catch (Throwable ignored) {}
        }

        // 2. SporeWithin global signals (DominancePhase, ProtoManager, MoundTracker, SporeWorldEventData).
        boolean dominancePhase = false;
        boolean protoActiveFlag = false;
        int globalActiveMounds = 0;
        boolean activeWorldEvent = false;
        String activeEventName = "NONE";
        int worldEventScore = 0;

        if (h.swDominanceActive != null) {
            try { dominancePhase = Boolean.TRUE.equals(h.swDominanceActive.invoke(null, level)); } catch (Throwable ignored) {}
        }
        if (h.swProtoActive != null) {
            try { protoActiveFlag = Boolean.TRUE.equals(h.swProtoActive.invoke(null, level)); } catch (Throwable ignored) {}
        }
        if (h.swMoundTrackerProtoActive != null && !protoActiveFlag) {
            try { protoActiveFlag = Boolean.TRUE.equals(h.swMoundTrackerProtoActive.invoke(null, level)); } catch (Throwable ignored) {}
        }
        if (h.swMoundTrackerGetActive != null) {
            try {
                Object setObj = h.swMoundTrackerGetActive.invoke(null, level);
                if (setObj instanceof Collection<?> c) globalActiveMounds = c.size();
            } catch (Throwable ignored) {}
        }
        if (h.swWorldEventGet != null) {
            try {
                Object wed = h.swWorldEventGet.invoke(null, level);
                if (wed != null) {
                    if (h.swWorldEventGetCurrent != null) {
                        Object cur = h.swWorldEventGetCurrent.invoke(wed);
                        if (cur instanceof Enum<?> en) {
                            activeEventName = en.name();
                            activeWorldEvent = !"NONE".equalsIgnoreCase(activeEventName);
                        }
                    }
                    if (h.swWorldEventGetScore != null) {
                        Object sc = h.swWorldEventGetScore.invoke(wed);
                        if (sc instanceof Number n) worldEventScore = Math.max(0, n.intValue());
                    }
                }
            } catch (Throwable ignored) {}
        }

        // 3. Loaded-only local Spore entity census around center.
        int localProtos = 0;
        int localMounds = 0;
        int localVigils = 0;
        int localCalamities = 0;
        AABB search = new AABB(center).inflate(clampedRadius);
        for (Entity e : level.getEntities(null, search)) {
            if (e.isRemoved() || !e.isAlive()) continue;
            ResourceLocation id = BuiltInRegistries.ENTITY_TYPE.getKey(e.getType());
            if (!isSporeNamespace(id)) continue;
            String path = id.getPath();
            if ("proto".equals(path)) {
                localProtos++;
                if (h.protoGetBiomass != null) {
                    try {
                        Object bio = h.protoGetBiomass.invoke(e);
                        if (bio instanceof Number bn) {
                            int v = Math.max(0, bn.intValue());
                            if (v > protoBiomass) protoBiomass = v;
                        }
                    } catch (Throwable ignored) {}
                }
            } else if ("mound".equals(path)) {
                localMounds++;
            } else if (HIVE_ORGANOID_PATHS.contains(path)) {
                localVigils++;
            } else if (CALAMITY_PATHS.contains(path) || path.contains("calamity")) {
                localCalamities++;
            }
        }

        // 4. Sparse loaded-only mycelium/biomass surface sample (step=2 over +-14m, dy=-3..3 -> <=600 lookups / 10s).
        int myceliumSamples = 0;
        BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();
        for (int dx = -PROGRESSION_MYCELIUM_SCAN_RADIUS; dx <= PROGRESSION_MYCELIUM_SCAN_RADIUS; dx += PROGRESSION_MYCELIUM_STEP) {
            for (int dz = -PROGRESSION_MYCELIUM_SCAN_RADIUS; dz <= PROGRESSION_MYCELIUM_SCAN_RADIUS; dz += PROGRESSION_MYCELIUM_STEP) {
                cursor.set(center.getX() + dx, center.getY(), center.getZ() + dz);
                if (!level.isLoaded(cursor)) continue;
                for (int dy = -3; dy <= 3; dy += 2) {
                    cursor.set(center.getX() + dx, center.getY() + dy, center.getZ() + dz);
                    if (isPurgeableMyceliumBlock(level.getBlockState(cursor))) {
                        myceliumSamples++;
                    }
                }
            }
        }

        // 5. Weighted outbreak score + deterministic tier gating (0..5).
        int score = 0;
        if (globalHiveminds > 0) {
            score += Math.min(66, globalHiveminds * 22);
        } else if (protoActiveFlag) {
            score += 22;
        }
        score += Math.min(36, localProtos * 18);
        score += Math.min(30, protoBiomass / 20);
        score += Math.min(24, localMounds * 6);
        score += Math.min(16, globalActiveMounds * 2);
        score += Math.min(20, localVigils * 5);
        score += Math.min(60, localCalamities * 30);
        score += Math.min(20, myceliumSamples / 4);
        if (dominancePhase) score += 25;
        if (activeWorldEvent) score += 10 + Math.min(15, worldEventScore / 20);

        boolean hasProto = globalHiveminds >= 1 || localProtos >= 1 || protoActiveFlag;
        int maxTier = 0;
        if (score >= 12 || myceliumSamples >= 12 || localMounds >= 1) maxTier = 1;
        if (score >= 30 && (localMounds >= 1 || localVigils >= 1 || hasProto || activeWorldEvent)) maxTier = 2;
        if (score >= 55 && (hasProto || localVigils >= 2 || localMounds >= 3)) maxTier = 3;
        if (score >= 90 && (hasProto || localCalamities >= 1 || dominancePhase)) maxTier = 4;
        if (score >= 130 && hasProto && (localCalamities >= 1 || dominancePhase || protoBiomass >= 120 || globalHiveminds >= 2)) {
            maxTier = 5;
        }

        SporeProgressionSnapshot snap = new SporeProgressionSnapshot(
                score, maxTier, globalHiveminds, localProtos, protoBiomass,
                localMounds, globalActiveMounds, localVigils, localCalamities,
                myceliumSamples, dominancePhase, protoActiveFlag,
                activeWorldEvent, activeEventName, worldEventScore, now);

        // Bound cache growth defensively across worlds/sessions.
        if (PROGRESSION_CACHE.size() > 128) {
            PROGRESSION_CACHE.clear();
        }
        PROGRESSION_CACHE.put(cacheKey, snap);
        return snap;
    }

    private static boolean samePrologueVerticalLayer(ServerLevel level, Entity a, Entity b) {
        return samePrologueVerticalLayerY(level, a.getY(), b.getY());
    }

    private static boolean samePrologueVerticalLayerY(ServerLevel level, double yA, double yB) {
        try {
            if (!PrologueSavedData.isPrologueActive(level)) return true;
            PrologueSavedData data = PrologueSavedData.get(level);
            if (!level.dimension().location().equals(data.getDimensionId())) return true;
            double surfFloor = data.getSurfaceY() - SURFACE_LAYER_TOLERANCE;
            return (yA >= surfFloor) == (yB >= surfFloor);
        } catch (Throwable ignored) {
            return true;
        }
    }

    @Nullable
    private static LivingEntity findNearestGuard(ServerLevel level, BlockPos origin, double radius,
                                                   @Nullable AABB sectorBounds) {
        AABB search = new AABB(origin).inflate(radius);
        if (sectorBounds != null) {
            search = search.intersect(sectorBounds.inflate(4.0D));
        }
        Vec3 center = Vec3.atCenterOf(origin);
        double originY = origin.getY();
        return level.getEntitiesOfClass(LivingEntity.class, search,
                        g -> isGuardNpc(g) && samePrologueVerticalLayerY(level, originY, g.getY()))
                .stream()
                .min(Comparator.comparingDouble(g -> g.position().distanceToSqr(center)))
                .orElse(null);
    }
}
