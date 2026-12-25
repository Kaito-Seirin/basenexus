package com.basenexus.block;

import com.basenexus.BaseNexusMod;
import com.basenexus.compat.ModIntegrations;
import com.basenexus.network.NexusPackets;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;
import software.bernie.geckolib.animatable.GeoBlockEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

import javax.annotation.Nullable;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Proto-Hivemind Infected Core:
 * - Scales Tier 1..5 with SporeSavedData.getHiveminds(ServerLevel) (safe reflection) or fallback biomass.
 * - Cannot be captured or rewritten to the player's side.
 * - Crimson organic shield blocks players & projectiles except through an active sector breach.
 * - Right-clicking with liquidation_code triggers a 20s liquidation countdown that destroys the core
 *   and damages nearby Proto-Hivemind structures.
 */
public class InfectedCoreBlockEntity extends BlockEntity implements GeoBlockEntity {
    public static final int MIN_TIER = 1;
    public static final int MAX_TIER = 5;
    public static final int BREACH_DURATION_TICKS = 1500; // 75 seconds (60-90s window)
    public static final int HACK_TARGET_TICKS = 200;      // 10 seconds solo, faster cooperatively
    public static final int LIQUIDATION_DURATION_TICKS = 1800; // 90 seconds
    public static final float BREACH_HALF_ANGLE_DEG = 8.0F;

    private static final RawAnimation[] IDLE_ANIMS = new RawAnimation[6];
    private static final RawAnimation[] SPINUP_ANIMS = new RawAnimation[6];
    private static final RawAnimation[] CRITICAL_ANIMS = new RawAnimation[6];

    static {
        for (int i = 0; i < 6; i++) {
            IDLE_ANIMS[i] = RawAnimation.begin().thenLoop("animation.base_core_t" + i + ".idle");
            SPINUP_ANIMS[i] = RawAnimation.begin().thenLoop("animation.base_core_t" + i + ".sd_spinup");
            CRITICAL_ANIMS[i] = RawAnimation.begin().thenLoop("animation.base_core_t" + i + ".sd_critical");
        }
    }

    private static final String[] SPORE_SAVED_DATA_CLASSES = {
            "com.Harbinger.Spore.Sentities.Utility.SporeSavedData",
            "com.harbinger.spore.Sentities.Utility.SporeSavedData",
            "com.Harbinger.Spore.Core.SporeSavedData",
            "com.Harbinger.Spore.SporeSavedData"
    };

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    private int tier = 1;
    private int hivemindCount = 0;
    private float breachAngle = 0.0F;
    private int breachTicks = 0;
    private int hackProgress = 0;
    private float hackTargetAngle = 0.0F;
    private int hackIdleTicks = 0;
    private int hackSpawnCooldown = 0;
    private boolean liquidating = false;
    private int liquidationTicks = 0;
    private int tickCounter = 0;

    public InfectedCoreBlockEntity(BlockPos pos, BlockState state) {
        super(BaseNexusMod.INFECTED_CORE_BE.get(), pos, state);
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (this.level != null) {
            InfectedCoreRegistry.registerInfectedCore(this.level, this.worldPosition);
        }
    }

    @Override
    public void setRemoved() {
        if (this.level != null) {
            InfectedCoreRegistry.unregisterInfectedCore(this.level, this.worldPosition);
        }
        super.setRemoved();
    }

    public int getTier() {
        return tier;
    }

    public int getHivemindCount() {
        return hivemindCount;
    }

    public float getShieldRadius() {
        return 12.0F + tier * 3.0F;
    }

    public boolean isShieldActive() {
        return !liquidating || liquidationTicks > 0;
    }

    public boolean hasActiveBreach() {
        return breachTicks > 0;
    }

    public float getBreachAngle() {
        return breachAngle;
    }

    public int getBreachTicks() {
        return breachTicks;
    }

    public int getHackProgress() {
        return hackProgress;
    }

    public boolean isLiquidating() {
        return liquidating;
    }

    public int getLiquidationTicks() {
        return liquidationTicks;
    }

    /**
     * Returns true if the world position lies inside the small crawl-hole breach portal (±8°, Y within ±2.2 blocks).
     */
    public boolean isInsideBreachSector(Vec3 pos) {
        if (breachTicks <= 0) return false;
        double dx = pos.x - (this.worldPosition.getX() + 0.5D);
        double dz = pos.z - (this.worldPosition.getZ() + 0.5D);
        if (dx * dx + dz * dz < 0.25D) return true;
        if (Math.abs(pos.y - (this.worldPosition.getY() + 1.5D)) > 2.2D) return false;
        double angle = Math.atan2(dz, dx);
        float diffDeg = Math.abs(Mth.wrapDegrees((float) Math.toDegrees(angle - breachAngle)));
        return diffDeg <= BREACH_HALF_ANGLE_DEG;
    }

    public static void tickServer(Level level, BlockPos pos, BlockState state, InfectedCoreBlockEntity core) {
        if (!(level instanceof ServerLevel sl)) return;
        core.tickCounter++;

        // Refresh Spore Proto-Hivemind biomass scaling every 5 seconds
        if (core.tickCounter % 100 == 1) {
            core.updateBiomassTier(sl);
        }

        // Breach timer countdown -> Proto-Hivemind seals the sector back when timer expires
        if (core.breachTicks > 0) {
            core.breachTicks--;
            if (core.breachTicks == 0) {
                sl.playSound(null, pos, SoundEvents.BEACON_ACTIVATE, SoundSource.HOSTILE, 1.2F, 0.55F);
                core.notifyNearbyPlayers(sl, "§4[Прото-Рой]: §cБрешь в багровом щите затянулась!", 48.0D);
                core.syncToClients(sl);
            } else if (core.breachTicks % 20 == 0) {
                core.syncToClients(sl);
            }
        }

        // Cooperative hack decay if nobody is actively channeling
        if (core.hackSpawnCooldown > 0) {
            core.hackSpawnCooldown--;
        }
        if (core.hackProgress > 0) {
            core.hackIdleTicks++;
            if (core.hackIdleTicks > 30) {
                core.hackProgress = Math.max(0, core.hackProgress - 4);
                if (core.hackProgress == 0) {
                    core.syncToClients(sl);
                }
            }
        }

        // Tier-scaled ambient crimson spores & mycelium bio-aura around the core
        if (core.tickCounter % 10 == 0) {
            int t = Mth.clamp(core.tier, 0, MAX_TIER);
            double spread = 0.5D + t * 0.18D;
            sl.sendParticles(ParticleTypes.CRIMSON_SPORE,
                    pos.getX() + 0.5D, pos.getY() + 1.2D, pos.getZ() + 0.5D,
                    4 + t * 3, spread, spread, spread, 0.02D + t * 0.005D);
            if (t >= 2) {
                sl.sendParticles(ParticleTypes.MYCELIUM,
                        pos.getX() + 0.5D, pos.getY() + 1.0D, pos.getZ() + 0.5D,
                        2 + t * 2, spread * 1.1D, 0.6D + t * 0.12D, spread * 1.1D, 0.01D);
            }
            if (t >= 4 && core.tickCounter % 20 == 0) {
                sl.sendParticles(ParticleTypes.DRIPPING_OBSIDIAN_TEAR,
                        pos.getX() + 0.5D, pos.getY() + 1.6D + t * 0.15D, pos.getZ() + 0.5D,
                        t, 0.45D, 0.3D, 0.45D, 0.02D);
            }
        }

        // Spore Ally AI: rally nearby Spore mobs to defend the Infected Core against non-creative players
        if (core.tickCounter % 40 == 0) {
            core.rallySporeDefenders(sl);
        }

        // Liquidation 90-second countdown
        if (core.liquidating) {
            core.liquidationTicks--;
            if (core.liquidationTicks == 1200) {
                core.broadcastSporeVoice(sl, "infected_t60", 128.0D);
                core.notifyNearbyPlayers(sl, "§4[ПРОТО-РОЙ]: §c60 секунд до детонации Заражённого Ядра!", 96.0D);
            } else if (core.liquidationTicks == 600) {
                core.broadcastSporeVoice(sl, "infected_t30", 128.0D);
                core.notifyNearbyPlayers(sl, "§4[ПРОТО-РОЙ]: §c30 секунд до детонации! Покиньте сектор!", 96.0D);
            } else if (core.liquidationTicks == 200) {
                core.broadcastSporeVoice(sl, "infected_t10", 128.0D);
                core.notifyNearbyPlayers(sl, "§4§l[ПРОТО-РОЙ]: §c10 СЕКУНД! КРИТИЧЕСКАЯ ДЕСТАБИЛИЗАЦИЯ!", 112.0D);
            }

            if (core.liquidationTicks % 20 == 0 && core.liquidationTicks > 0) {
                int sec = core.liquidationTicks / 20;
                float pitch = 0.8F + (1.0F - (core.liquidationTicks / (float) LIQUIDATION_DURATION_TICKS)) * 0.8F;
                sl.playSound(null, pos, BaseNexusMod.SIREN_ALARM_SOUND.get(), SoundSource.BLOCKS, 1.1F, pitch);
                sl.sendParticles(ParticleTypes.SOUL_FIRE_FLAME,
                        pos.getX() + 0.5D, pos.getY() + 1.5D, pos.getZ() + 0.5D,
                        14, 0.5D, 1.0D, 0.5D, 0.05D);
                core.notifyNearbyPlayers(sl, "§4[ЛИКВИДАЦИЯ ПРОТО-РОЯ]: §e" + sec + "с", 56.0D);
                core.syncToClients(sl);
            }
            if (core.liquidationTicks <= 0) {
                core.broadcastSporeVoice(sl, "infected_detonate", 128.0D);
                core.finishLiquidation(sl);
            }
        }
    }

    private void updateBiomassTier(ServerLevel sl) {
        int hiveminds = querySporeHiveminds(sl);
        int localSporeMobs = sl.getEntitiesOfClass(Mob.class, new AABB(worldPosition).inflate(64.0D),
                ModIntegrations::isSporeEntity).size();

        int newTier;
        if (ModIntegrations.hasSpore()) {
            int biomassScore = hiveminds * 3 + localSporeMobs;
            if (biomassScore >= 24 || hiveminds >= 5) newTier = 5;
            else if (biomassScore >= 14 || hiveminds >= 3) newTier = 4;
            else if (biomassScore >= 7 || hiveminds >= 2) newTier = 3;
            else if (biomassScore >= 3 || hiveminds >= 1) newTier = 2;
            else newTier = 1;
        } else {
            // Fallback scaling if Spore is not loaded: scales with world day + nearby hostiles
            int nearbyHostiles = sl.getEntitiesOfClass(Mob.class, new AABB(worldPosition).inflate(48.0D),
                    ModIntegrations::isHostileThreat).size();
            long days = sl.getDayTime() / 24000L;
            int score = (int) Math.min(8, days / 3) + nearbyHostiles / 3;
            newTier = Mth.clamp(1 + score / 3, MIN_TIER, MAX_TIER);
        }

        if (newTier != this.tier || hiveminds != this.hivemindCount) {
            this.tier = newTier;
            this.hivemindCount = hiveminds;
            setChanged();
            syncToClients(sl);
        }
    }

    /**
     * Safe reflection lookup for SporeSavedData.getHiveminds(ServerLevel).
     */
    public static int querySporeHiveminds(ServerLevel sl) {
        if (!ModIntegrations.hasSpore()) return 0;
        for (String clsName : SPORE_SAVED_DATA_CLASSES) {
            try {
                Class<?> cls = Class.forName(clsName);
                Method m = cls.getMethod("getHiveminds", ServerLevel.class);
                Object res = m.invoke(null, sl);
                if (res instanceof Number n) {
                    return Math.max(0, n.intValue());
                }
                if (res instanceof Collection<?> col) {
                    return col.size();
                }
            } catch (Throwable ignored) {
            }
        }
        return 0;
    }

    /**
     * Called when a player opens the Bio-Firewall HackingScreen near the crimson shield.
     * Spawns Spore guardian defenders around the hacker while they complete the minigame.
     */
    public void onHackSessionStarted(ServerPlayer player) {
        if (!(level instanceof ServerLevel sl) || liquidating) return;
        if (hackSpawnCooldown <= 0) {
            spawnGuardianDefenders(sl, player, 2);
            hackSpawnCooldown = 80;
        }
    }

    private void rallySporeDefenders(ServerLevel sl) {
        double detectR = getShieldRadius() + 24.0D;
        AABB box = new AABB(worldPosition).inflate(detectR);
        List<Player> players = sl.getEntitiesOfClass(Player.class, box,
                p -> p.isAlive() && !p.isSpectator() && !p.isCreative());
        if (players.isEmpty()) return;

        List<Mob> sporeMobs = sl.getEntitiesOfClass(Mob.class, box,
                m -> m.isAlive() && ModIntegrations.isSporeEntity(m));
        if (sporeMobs.isEmpty()) return;

        Vec3 coreCenter = worldPosition.getCenter();
        double rallyDistSq = (getShieldRadius() + 6.0D) * (getShieldRadius() + 6.0D);

        for (Mob mob : sporeMobs) {
            Player nearest = null;
            double bestDistSq = Double.MAX_VALUE;
            for (Player p : players) {
                double dSq = p.distanceToSqr(mob);
                if (dSq < bestDistSq) {
                    bestDistSq = dSq;
                    nearest = p;
                }
            }
            if (nearest == null) continue;
            LivingEntity curTarget = mob.getTarget();
            if (curTarget == null || !curTarget.isAlive() || ModIntegrations.isSporeEntity(curTarget)) {
                mob.setTarget(nearest);
            }
            if (mob.distanceToSqr(coreCenter) > rallyDistSq) {
                mob.getNavigation().moveTo(nearest, 1.15D);
            }
        }
    }

    private void broadcastSporeVoice(ServerLevel sl, String clipId, double radius) {
        NexusPackets.SelfDestructVoicePayload pkt = new NexusPackets.SelfDestructVoicePayload(this.worldPosition, "basenexus.sd.voice." + clipId);
        double rSq = radius * radius;
        for (ServerPlayer sp : sl.players()) {
            if (sp.blockPosition().distSqr(worldPosition) <= rSq) {
                PacketDistributor.sendToPlayer(sp, pkt);
            }
        }
    }

    /**
     * Called by HackingDeviceItem during channeling near the crimson shield.
     * Supports cooperative hacking by multiple players in the same sector.
     */
    public void addCooperativeHack(ServerPlayer player, float angle, int amount) {
        if (!(level instanceof ServerLevel sl)) return;
        if (liquidating) return;

        // If hacking a completely different sector, softly shift target angle
        float diffDeg = Math.abs(Mth.wrapDegrees((float) Math.toDegrees(angle - hackTargetAngle)));
        if (hackProgress == 0 || diffDeg > 45.0F) {
            hackTargetAngle = angle;
            if (diffDeg > 45.0F) {
                hackProgress = Math.max(0, hackProgress / 2);
            }
        }

        hackIdleTicks = 0;
        hackProgress = Math.min(HACK_TARGET_TICKS, hackProgress + amount);

        // Spawn guardian defenders periodically while hacking
        if (hackSpawnCooldown <= 0 && (hackProgress >= 35 && hackProgress <= 55 || hackProgress >= 115 && hackProgress <= 140)) {
            spawnGuardianDefenders(sl, player, 2);
            hackSpawnCooldown = 70;
        }

        int pct = (int) ((hackProgress / (float) HACK_TARGET_TICKS) * 100.0F);
        player.displayClientMessage(Component.literal("§b[Взлом багрового щита]: §e" + pct + "%"), true);

        if (hackProgress >= HACK_TARGET_TICKS) {
            openBreach(sl, angle, BREACH_DURATION_TICKS);
            hackProgress = 0;
        } else if (hackProgress % 20 == 0) {
            syncToClients(sl);
        }
        setChanged();
    }

    public void openBreach(ServerLevel sl, float angle, int ticks) {
        this.breachAngle = angle;
        this.breachTicks = ticks;
        setChanged();
        syncToClients(sl);

        double r = getShieldRadius();
        double bx = worldPosition.getX() + 0.5D + Math.cos(angle) * r;
        double by = worldPosition.getY() + 1.5D;
        double bz = worldPosition.getZ() + 0.5D + Math.sin(angle) * r;
        BlockPos breachPos = BlockPos.containing(bx, by, bz);
        sl.sendParticles(ParticleTypes.EXPLOSION_EMITTER, bx, by, bz, 2, 0.6D, 0.6D, 0.6D, 0.0D);
        sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, bx, by, bz, 45, 2.0D, 2.0D, 2.0D, 0.15D);
        sl.sendParticles(ParticleTypes.CRIMSON_SPORE, bx, by, bz, 35, 2.0D, 2.0D, 2.0D, 0.08D);
        sl.playSound(null, breachPos, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE, 1.4F, 0.9F);
        sl.playSound(null, breachPos, BaseNexusMod.SHIELD_DISABLE_SOUND.get(), SoundSource.HOSTILE, 1.4F, 0.8F);
        broadcastSporeVoice(sl, "anom_hive_surge", 128.0D);
        notifyNearbyPlayers(sl, "§a[Взлом завершён]: §fСектор багрового щита прорван на " + (ticks / 20) + " сек!", 64.0D);
    }

    public void tryStartLiquidation(Player player, ItemStack codeStack) {
        if (!(level instanceof ServerLevel sl)) return;
        if (liquidating) {
            player.displayClientMessage(Component.literal("§4[Прото-Рой]: §eЛиквидация уже запущена!"), true);
            return;
        }
        if (!player.getAbilities().instabuild) {
            codeStack.shrink(1);
        }
        this.liquidating = true;
        this.liquidationTicks = LIQUIDATION_DURATION_TICKS;
        setChanged();
        syncToClients(sl);

        double cx = worldPosition.getX() + 0.5D;
        double cy = worldPosition.getY() + 1.2D;
        double cz = worldPosition.getZ() + 0.5D;
        sl.sendParticles(ParticleTypes.EXPLOSION_EMITTER, cx, cy, cz, 2, 0.8D, 0.8D, 0.8D, 0.0D);
        sl.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, cx, cy, cz, 35, 1.8D, 1.5D, 1.8D, 0.1D);
        sl.sendParticles(ParticleTypes.CRIMSON_SPORE, cx, cy, cz, 40, 2.2D, 1.5D, 2.2D, 0.08D);
        sl.playSound(null, worldPosition, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE, 1.5F, 0.75F);
        sl.playSound(null, worldPosition, BaseNexusMod.SIREN_ALARM_SOUND.get(), SoundSource.BLOCKS, 1.5F, 0.9F);
        sl.playSound(null, worldPosition,
                SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "infected_liquidation")),
                SoundSource.RECORDS, 3.5F, 1.0F);
        broadcastSporeVoice(sl, "infected_liquidation_start", 128.0D);
        notifyNearbyPlayers(sl, "§4[КОД ЛИКВИДАЦИИ ПРИНЯТ]: §cДетонация Заражённого Ядра через 90 сек! Покиньте периметр!", 96.0D);
        spawnGuardianDefenders(sl, player, 3);
    }

    private void finishLiquidation(ServerLevel sl) {
        BlockPos center = this.worldPosition;
        // Visual & acoustic detonation without destroying player-built terrain indiscriminately
        sl.explode(null, center.getX() + 0.5D, center.getY() + 0.5D, center.getZ() + 0.5D,
                6.0F, false, Level.ExplosionInteraction.NONE);
        sl.sendParticles(ParticleTypes.EXPLOSION_EMITTER, center.getX() + 0.5D, center.getY() + 1.0D, center.getZ() + 0.5D,
                4, 1.5D, 1.5D, 1.5D, 0.0D);
        sl.sendParticles(ParticleTypes.CRIMSON_SPORE, center.getX() + 0.5D, center.getY() + 1.0D, center.getZ() + 0.5D,
                60, 4.0D, 3.0D, 4.0D, 0.1D);
        sl.playSound(null, center, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 2.0F, 0.65F);

        // Damage & purge nearby Proto-Hivemind / Spore structures in R=24
        int purgeR = 24;
        int purgeRSq = purgeR * purgeR;
        BlockPos.MutableBlockPos mp = new BlockPos.MutableBlockPos();
        int minY = Math.max(sl.getMinBuildHeight(), center.getY() - 12);
        int maxY = Math.min(sl.getMaxBuildHeight() - 1, center.getY() + 18);
        for (int dx = -purgeR; dx <= purgeR; dx++) {
            for (int dz = -purgeR; dz <= purgeR; dz++) {
                if (dx * dx + dz * dz > purgeRSq) continue;
                for (int y = minY; y <= maxY; y++) {
                    mp.set(center.getX() + dx, y, center.getZ() + dz);
                    if (!sl.isLoaded(mp) || mp.equals(center)) continue;
                    BlockState bs = sl.getBlockState(mp);
                    if (bs.isAir()) continue;
                    if (bs.is(Blocks.MYCELIUM)) {
                        sl.setBlock(mp, Blocks.DIRT.defaultBlockState(), Block.UPDATE_ALL);
                    } else {
                        ResourceLocation id = BuiltInRegistries.BLOCK.getKey(bs.getBlock());
                        if (id != null && ("spore".equals(id.getNamespace()) || "sporewithin".equals(id.getNamespace()))) {
                            sl.removeBlock(mp, false);
                        }
                    }
                }
            }
        }

        // Heavy shockwave damage to Spore & hostile mobs in R=28
        for (LivingEntity le : sl.getEntitiesOfClass(LivingEntity.class, new AABB(center).inflate(28.0D))) {
            if (ModIntegrations.isSporeEntity(le) || ModIntegrations.isHostileThreat(le)) {
                le.hurt(sl.damageSources().magic(), 100.0F);
            }
        }

        // Drop endgame rewards
        dropReward(sl, center, new ItemStack(BaseNexusMod.NEXUS_RELIC_KEY.get(), 1));
        dropReward(sl, center, new ItemStack(Items.NETHERITE_SCRAP, 1 + tier));
        dropReward(sl, center, new ItemStack(Items.DIAMOND, 2 + tier));

        notifyNearbyPlayers(sl, "§a[ПРОТО-РОЙ ЛИКВИДИРОВАН]: §fЗаражённое Ядро уничтожено, биоструктуры разрушены!", 96.0D);
        sl.removeBlock(center, false);
    }

    private void dropReward(ServerLevel sl, BlockPos pos, ItemStack stack) {
        ItemEntity ie = new ItemEntity(sl, pos.getX() + 0.5D, pos.getY() + 0.8D, pos.getZ() + 0.5D, stack);
        ie.setDeltaMovement((sl.random.nextDouble() - 0.5D) * 0.25D, 0.35D, (sl.random.nextDouble() - 0.5D) * 0.25D);
        sl.addFreshEntity(ie);
    }

    private void spawnGuardianDefenders(ServerLevel sl, Player target, int count) {
        List<EntityType<?>> sporeTypes = new ArrayList<>();
        if (ModIntegrations.hasSpore()) {
            for (String candidate : new String[]{"spore:infected_human", "spore:knight", "spore:griefer", "spore:braiomil"}) {
                ResourceLocation rl = ResourceLocation.tryParse(candidate);
                if (rl != null && BuiltInRegistries.ENTITY_TYPE.containsKey(rl)) {
                    sporeTypes.add(BuiltInRegistries.ENTITY_TYPE.get(rl));
                }
            }
        }

        sl.playSound(null, target.blockPosition(), SoundEvents.EVOKER_PREPARE_SUMMON, SoundSource.HOSTILE, 1.2F, 0.85F);

        for (int i = 0; i < count; i++) {
            double ang = sl.random.nextDouble() * Math.PI * 2.0D;
            double dist = 4.0D + sl.random.nextDouble() * 4.0D;
            int sx = Mth.floor(target.getX() + Math.cos(ang) * dist);
            int sz = Mth.floor(target.getZ() + Math.sin(ang) * dist);
            int sy = sl.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, sx, sz);
            BlockPos spawnPos = new BlockPos(sx, sy, sz);

            Entity spawned = null;
            if (!sporeTypes.isEmpty()) {
                EntityType<?> et = sporeTypes.get(sl.random.nextInt(sporeTypes.size()));
                spawned = et.create(sl);
            }
            if (spawned == null) {
                EntityType<?> fallback = (tier >= 3 && sl.random.nextBoolean()) ? EntityType.WITHER_SKELETON : EntityType.ZOMBIE;
                spawned = fallback.create(sl);
            }
            if (spawned instanceof Mob mob) {
                mob.moveTo(spawnPos.getX() + 0.5D, spawnPos.getY(), spawnPos.getZ() + 0.5D, sl.random.nextFloat() * 360.0F, 0.0F);
                mob.finalizeSpawn(sl, sl.getCurrentDifficultyAt(spawnPos), MobSpawnType.REINFORCEMENT, null);
                if (mob.getItemBySlot(EquipmentSlot.HEAD).isEmpty()) {
                    mob.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
                }
                mob.setTarget(target);
                sl.addFreshEntity(mob);
                sl.sendParticles(ParticleTypes.CRIMSON_SPORE, mob.getX(), mob.getY() + 1.0D, mob.getZ(), 18, 0.45D, 0.6D, 0.45D, 0.04D);
                sl.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, mob.getX(), mob.getY() + 0.8D, mob.getZ(), 8, 0.3D, 0.4D, 0.3D, 0.03D);
                sl.sendParticles(ParticleTypes.EXPLOSION, mob.getX(), mob.getY() + 1.0D, mob.getZ(), 1, 0.1D, 0.1D, 0.1D, 0.0D);
                sl.playSound(null, spawnPos, SoundEvents.CHORUS_FRUIT_TELEPORT, SoundSource.HOSTILE, 0.8F, 0.7F);
            }
        }
    }

    private void notifyNearbyPlayers(ServerLevel sl, String msg, double radius) {
        double rSq = radius * radius;
        for (ServerPlayer sp : sl.players()) {
            if (sp.blockPosition().distSqr(worldPosition) <= rSq) {
                sp.displayClientMessage(Component.literal(msg), true);
            }
        }
    }

    private void syncToClients(ServerLevel sl) {
        sl.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("Tier", tier);
        tag.putInt("HivemindCount", hivemindCount);
        tag.putFloat("BreachAngle", breachAngle);
        tag.putInt("BreachTicks", breachTicks);
        tag.putInt("HackProgress", hackProgress);
        tag.putFloat("HackTargetAngle", hackTargetAngle);
        tag.putBoolean("Liquidating", liquidating);
        tag.putInt("LiquidationTicks", liquidationTicks);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        tier = Mth.clamp(tag.getInt("Tier"), 0, MAX_TIER);
        hivemindCount = tag.getInt("HivemindCount");
        breachAngle = tag.getFloat("BreachAngle");
        breachTicks = Math.max(0, tag.getInt("BreachTicks"));
        hackProgress = Math.max(0, tag.getInt("HackProgress"));
        hackTargetAngle = tag.getFloat("HackTargetAngle");
        liquidating = tag.getBoolean("Liquidating");
        liquidationTicks = Math.max(0, tag.getInt("LiquidationTicks"));
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Nullable
    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "infected_core_ctrl", 4, state -> {
            int t = Mth.clamp(this.tier, 0, MAX_TIER);
            if (this.liquidating) {
                return state.setAndContinue(this.liquidationTicks <= 300 ? CRITICAL_ANIMS[t] : SPINUP_ANIMS[t]);
            }
            return state.setAndContinue(IDLE_ANIMS[t]);
        }));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }
}
