package com.basenexus.block;

import com.basenexus.BaseNexusMod;
import com.basenexus.compat.ModIntegrations;
import com.basenexus.compat.SporeBridgeCompat;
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
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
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
public class InfectedCoreBlockEntity extends BlockEntity implements GeoBlockEntity, IMultiblockMaster {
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
            IDLE_ANIMS[i] = RawAnimation.begin().thenLoop("animation.infected_core_t" + i + ".idle");
            SPINUP_ANIMS[i] = RawAnimation.begin().thenLoop("animation.infected_core_t" + i + ".sd_spinup");
            CRITICAL_ANIMS[i] = RawAnimation.begin().thenLoop("animation.infected_core_t" + i + ".sd_critical");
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
    private int evolutionProgressTicks = 0;
    private int evolutionCapTier = 1;
    private boolean evolutionCapped = false;
    private String evolutionStatus = "";
    private float breachAngle = 0.0F;
    private int breachTicks = 0;
    private int hackProgress = 0;
    private float hackTargetAngle = 0.0F;
    private int hackIdleTicks = 0;
    private int hackSpawnCooldown = 0;
    private int hackWaveStage = 0;
    private boolean liquidating = false;
    private int liquidationTicks = 0;
    private int tickCounter = 0;
    private final List<BlockPos> dummyPositions = new ArrayList<>();
    private boolean disassembling = false;
    private int assembledTier = -1;

    private static final VoxelShape CRYSTAL_COL_SHAPE = Block.box(2, 0, 2, 14, 16, 14);
    private static final VoxelShape CRYSTAL_T1_TOP_SHAPE = Block.box(2, 0, 2, 14, 14, 14);
    private static final VoxelShape CRYSTAL_T2_TOP_SHAPE = Block.box(2, 0, 2, 14, 7, 14);
    private static final VoxelShape CRYSTAL_T4_TOP_SHAPE = Block.box(2, 0, 2, 14, 14, 14);
    private static final VoxelShape PILLAR_COL_SHAPE = Block.box(3, 0, 3, 13, 16, 13);

    public void assembleMultiblock() {
        if (!(level instanceof ServerLevel sl) || disassembling) return;
        disassembleMultiblock();
        if (tier <= 0) {
            assembledTier = tier;
            setChanged();
            return;
        }
        // 3x3 base plinth at dy = 0 (InfectedCoreRenderer has NO Y-1 offset)
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) continue;
                placeDummyAt(sl, worldPosition.offset(dx, 0, dz));
            }
        }
        if (tier >= 5) {
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    if (Math.abs(dx) <= 1 && Math.abs(dz) <= 1) continue;
                    if (Math.abs(dx) + Math.abs(dz) <= 3) {
                        placeDummyAt(sl, worldPosition.offset(dx, 0, dz));
                    }
                }
            }
        }
        // Exact per-tier inner corner pylons & center spire (matching v5.2 infected_core_t1..t5.geo.json)
        int cornerMaxDy = switch (tier) {
            case 1 -> 0;
            case 2, 3 -> 2;
            case 4 -> 3;
            default -> 4; // T5
        };
        int centerMaxDy = switch (tier) {
            case 1 -> 1;
            case 2, 3 -> 2;
            case 4 -> 4;
            default -> 5; // T5
        };
        for (int dy = 1; dy <= cornerMaxDy; dy++) {
            for (int sx : new int[]{-1, 1}) {
                for (int sz : new int[]{-1, 1}) {
                    placeDummyAt(sl, worldPosition.offset(sx, dy, sz));
                }
            }
        }
        if (tier >= 5) {
            int[][] outerButtresses = {{2, 0}, {-2, 0}, {0, 2}, {0, -2}};
            for (int[] ob : outerButtresses) {
                for (int dy = 1; dy <= 3; dy++) {
                    placeDummyAt(sl, worldPosition.offset(ob[0], dy, ob[1]));
                }
            }
        }
        for (int dy = 1; dy <= centerMaxDy; dy++) {
            placeDummyAt(sl, worldPosition.offset(0, dy, 0));
        }
        assembledTier = tier;
        setChanged();
    }

    private void placeDummyAt(ServerLevel sl, BlockPos dp) {
        BlockState bs = sl.getBlockState(dp);
        if (bs.isAir() || bs.canBeReplaced() || bs.getBlock() instanceof NexusDummyBlock) {
            sl.setBlock(dp, BaseNexusMod.NEXUS_DUMMY_BLOCK.get().defaultBlockState(), Block.UPDATE_ALL);
            if (sl.getBlockEntity(dp) instanceof NexusDummyBlockEntity dummy) {
                dummy.setMasterPos(worldPosition);
            }
            dummyPositions.add(dp.immutable());
        }
    }

    public void disassembleMultiblock() {
        if (!(level instanceof ServerLevel sl) || disassembling || dummyPositions.isEmpty()) return;
        disassembling = true;
        try {
            MultiblockHelper.disassembleBox(sl, dummyPositions);
        } finally {
            disassembling = false;
        }
    }

    @Override
    public VoxelShape getDummyShape(BlockPos dummyPos, BlockState state, BlockGetter lvl, CollisionContext ctx) {
        int dx = Math.abs(dummyPos.getX() - worldPosition.getX());
        int dy = dummyPos.getY() - worldPosition.getY();
        int dz = Math.abs(dummyPos.getZ() - worldPosition.getZ());
        if (dy == 0) return Shapes.block();
        if (dx == 0 && dz == 0) {
            if (tier == 1 && dy == 1) return CRYSTAL_T1_TOP_SHAPE;
            if (tier == 2 && dy == 2) return CRYSTAL_T2_TOP_SHAPE;
            if (tier == 4 && dy == 4) return CRYSTAL_T4_TOP_SHAPE;
            return CRYSTAL_COL_SHAPE;
        }
        return PILLAR_COL_SHAPE;
    }

    @Override
    public InteractionResult onDummyUseWithoutItem(Player player, BlockHitResult hit) {
        if (level == null) return InteractionResult.PASS;
        BlockState mState = level.getBlockState(worldPosition);
        if (mState.getBlock() instanceof InfectedCoreBlock coreBlock) {
            InteractionResult res = coreBlock.useWithoutItem(mState, level, worldPosition, player, hit.withPosition(worldPosition));
            if (!level.isClientSide && !liquidating && !hasActiveBreach() && evolutionCapped && tier < MAX_TIER) {
                String info = evolutionStatus.isBlank() && level instanceof ServerLevel sl
                        ? SporeBridgeCompat.describeSporeProgression(sl, worldPosition)
                        : evolutionStatus;
                player.displayClientMessage(Component.literal(
                        "§4[Hive]: §7Hive maturation insufficient — awaiting ProtoMind expansion (" + info + ")"), false);
            }
            return res;
        }
        return InteractionResult.PASS;
    }

    @Override
    public void onDummyBroken(BlockPos dummyPos) {
        // Infected Core dummies are indestructible outside liquidation/creative master removal
    }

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

    public int getEvolutionCapTier() {
        return evolutionCapTier;
    }

    public boolean isEvolutionCapped() {
        return evolutionCapped;
    }

    public int getEvolutionProgressTicks() {
        return evolutionProgressTicks;
    }

    public int getRequiredTicksForNextTier() {
        return requiredTicksForNextTier(tier);
    }

    public String getEvolutionStatus() {
        return evolutionStatus;
    }

    public static int requiredTicksForNextTier(int currentTier) {
        return switch (Mth.clamp(currentTier, 0, MAX_TIER)) {
            case 0 -> 6000;  // 5 min -> T1
            case 1 -> 12000; // 10 min -> T2
            case 2 -> 18000; // 15 min -> T3
            case 3 -> 24000; // 20 min -> T4
            case 4 -> 36000; // 30 min -> T5
            default -> Integer.MAX_VALUE;
        };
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
        // Ensure multiblock collision dummies match current v5.2 tier (safe outside chunk-load)
        if (core.tier >= 1 && (core.assembledTier != core.tier || core.dummyPositions.isEmpty())
                && (core.tickCounter == 1 || core.tickCounter % 100 == 2)) {
            core.assembleMultiblock();
        }

        // Breach timer countdown -> Proto-Hivemind seals the sector back when timer expires
        if (core.breachTicks > 0) {
            core.breachTicks--;
            if (core.breachTicks == 0) {
                sl.playSound(null, pos, SoundEvents.BEACON_ACTIVATE, SoundSource.HOSTILE, 1.2F, 0.55F);
                core.notifyNearbyPlayers(sl, Component.translatable("message.basenexus.infected_core.breach_sealed"), 48.0D);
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

        // Spore Ally AI: rally nearby Spore mobs to defend the Infected Core (faster & wider during liquidation!)
        int rallyInterval = core.liquidating ? 20 : 40;
        if (core.tickCounter % rallyInterval == 0) {
            core.rallySporeDefenders(sl);
        }

        // Liquidation 90-second cinematic countdown (Virex/Spore parity with SelfDestructSequence!)
        if (core.liquidating) {
            core.liquidationTicks--;
            core.tickLiquidationVfx(sl, pos);
            if (core.liquidationTicks <= 0) {
                core.broadcastSporeVoice(sl, "infected_detonate", 160.0D);
                core.finishLiquidation(sl);
            }
        }
    }

    private int getLiquidationBeatPeriodTicks() {
        if (liquidationTicks <= 200) return 6;   // T-10s..0s: frantic organic climax
        if (liquidationTicks <= 600) return 10;  // T-30s..10s: critical spore eruption
        if (liquidationTicks <= 1200) return 16; // T-60s..30s: destabilizing bio-shield
        return 20;                               // T-90s..60s: awakening hive pressure
    }

    private void tickLiquidationVfx(ServerLevel sl, BlockPos pos) {
        double cx = pos.getX() + 0.5D;
        double cy = pos.getY() + 1.5D;
        double cz = pos.getZ() + 0.5D;
        float progress = Mth.clamp(1.0F - (liquidationTicks / (float) LIQUIDATION_DURATION_TICKS), 0.0F, 1.0F);
        int stage = (liquidationTicks <= 200 ? 4 : (liquidationTicks <= 600 ? 3 : (liquidationTicks <= 1200 ? 2 : 1)));
        int elapsed = Math.max(0, LIQUIDATION_DURATION_TICKS - liquidationTicks);
        int beatPeriod = getLiquidationBeatPeriodTicks();
        boolean onBeat = (elapsed % beatPeriod) == 0;
        double shieldR = getShieldRadius();

        // Key milestone beats (voice + guardian wave + lightning + shield crack + camera tremor!)
        if (liquidationTicks == 1200) {
            broadcastSporeVoice(sl, "infected_t60", 140.0D);
            notifyNearbyPlayers(sl, Component.translatable("message.basenexus.infected_core.liq_t60"), 112.0D);
            spawnLiquidationWave(sl, 2 + tier / 2);
            spawnVisualLightning(sl, cx + 5.5D, cy, cz + 5.5D);
            sl.playSound(null, pos, SoundEvents.WITHER_SPAWN, SoundSource.HOSTILE, 2.2F, 0.52F);
            sl.playSound(null, pos, BaseNexusMod.SHIELD_DISABLE_SOUND.get(), SoundSource.HOSTILE, 2.0F, 0.62F);
            sendCameraShake(sl, pos, 112.0D, 40, 0.45F);
            applyScreenPulse(sl, pos, 96.0D, 45, 0);
            spawnSporePlasmaRing(sl, cx, cy, cz, shieldR * 0.65D, 16, 0.08D);
        } else if (liquidationTicks == 600) {
            broadcastSporeVoice(sl, "infected_t30", 140.0D);
            notifyNearbyPlayers(sl, Component.translatable("message.basenexus.infected_core.liq_t30"), 112.0D);
            spawnLiquidationWave(sl, 2 + tier);
            spawnVisualLightning(sl, cx - 5.5D, cy, cz + 4.5D);
            spawnVisualLightning(sl, cx + 4.5D, cy, cz - 5.5D);
            sl.playSound(null, pos, SoundEvents.WARDEN_SONIC_BOOM, SoundSource.HOSTILE, 2.4F, 0.58F);
            sl.playSound(null, pos, SoundEvents.PORTAL_TRIGGER, SoundSource.HOSTILE, 2.0F, 0.50F);
            sendCameraShake(sl, pos, 128.0D, 55, 0.68F);
            applyScreenPulse(sl, pos, 112.0D, 60, 1);
            spawnSporePlasmaRing(sl, cx, cy, cz, shieldR * 0.85D, 24, 0.14D);
            spawnBioColumn(sl, cx, cy, cz, 26, 2);
        } else if (liquidationTicks == 200) {
            broadcastSporeVoice(sl, "infected_t10", 160.0D);
            notifyNearbyPlayers(sl, Component.translatable("message.basenexus.infected_core.liq_t10"), 128.0D);
            SelfDestructSequence.broadcastShieldBreach(sl, pos, (float) shieldR, 0xD91E48, true);
            sl.playSound(null, pos, SoundEvents.GLASS_BREAK, SoundSource.HOSTILE, 3.0F, 0.48F);
            sl.playSound(null, pos, BaseNexusMod.SHIELD_DISABLE_SOUND.get(), SoundSource.HOSTILE, 2.6F, 0.60F);
            sl.playSound(null, pos, SoundEvents.LIGHTNING_BOLT_THUNDER, SoundSource.HOSTILE, 2.8F, 0.55F);
            sendCameraShake(sl, pos, 140.0D, 75, 0.85F);
            applyScreenPulse(sl, pos, 128.0D, 80, 1);
            spawnSporePlasmaRing(sl, cx, cy, cz, shieldR, 28, 0.18D);
            spawnVisualLightning(sl, cx, cy, cz);
            syncToClients(sl);
        }

        // Escalating rhythmic beat pulses (plasma rings, bio-discharge column, bass rumble, tremors!)
        if (onBeat && liquidationTicks > 0) {
            int ringPts = 10 + stage * 4;
            double ringR = 2.4D + stage * 1.35D;
            spawnSporePlasmaRing(sl, cx, cy, cz, ringR, ringPts, 0.05D + stage * 0.03D);

            // Core thermal/organic eruption burst
            sl.sendParticles(ParticleTypes.CRIMSON_SPORE, cx, cy, cz, 14 + stage * 10, 1.8D, 2.2D, 1.8D, 0.09D);
            sl.sendParticles(ParticleTypes.DRAGON_BREATH, cx, cy + 0.5D, cz, 8 + stage * 6, 1.4D, 1.8D, 1.4D, 0.08D);
            sl.sendParticles(ParticleTypes.PORTAL, cx, cy + 0.6D, cz, 10 + stage * 7, 2.0D, 2.0D, 2.0D, 0.22D);
            sl.sendParticles(ParticleTypes.FLAME, cx, cy, cz, 6 + stage * 5, 1.2D, 1.5D, 1.2D, 0.08D);

            // Vertical bio-discharge column shooting into the sky
            spawnBioColumn(sl, cx, cy, cz, 10 + stage * 8, stage >= 3 ? 2 : 1);

            // Fracturing crimson shield perimeter sparks during stage 2+
            if (stage >= 2 && liquidationTicks > 200) {
                int arcs = 4 + stage * 2;
                for (int ai = 0; ai < arcs; ai++) {
                    double ang = sl.random.nextDouble() * Math.PI * 2.0D;
                    double sx = cx + Math.cos(ang) * shieldR;
                    double sz = cz + Math.sin(ang) * shieldR;
                    double sy = cy + (sl.random.nextDouble() - 0.2D) * Math.min(8.0D, shieldR * 0.45D);
                    sl.sendParticles(ParticleTypes.CRIMSON_SPORE, sx, sy, sz, 4, 0.4D, 0.6D, 0.4D, 0.06D);
                    sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, sx, sy, sz, 4, 0.4D, 0.6D, 0.4D, 0.14D);
                }
            }

            // Escalating heartbeat & deep bass rumble
            float hbVol = 1.2F + progress * 1.4F;
            float hbPitch = 0.58F + progress * 0.72F;
            sl.playSound(null, pos, SoundEvents.WARDEN_HEARTBEAT, SoundSource.HOSTILE, hbVol, hbPitch);
            if (stage >= 2 && (elapsed % (beatPeriod * 2) == 0)) {
                sl.playSound(null, pos, SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.HOSTILE, 1.6F + progress, 0.50F + progress * 0.35F);
                sl.playSound(null, pos, SoundEvents.RESPAWN_ANCHOR_SET_SPAWN, SoundSource.HOSTILE, 1.2F + progress * 0.6F, 0.48F + progress * 0.40F);
                sendCameraShake(sl, pos, 88.0D + stage * 14.0D, 14 + stage * 4, 0.16F + progress * 0.52F);
            }
            if (stage >= 3 && (elapsed % (beatPeriod * 3) == 0)) {
                double rx = (sl.random.nextDouble() - 0.5D) * 14.0D;
                double rz = (sl.random.nextDouble() - 0.5D) * 14.0D;
                spawnVisualLightning(sl, cx + rx, cy, cz + rz);
                sl.sendParticles(ParticleTypes.EXPLOSION, cx + rx * 0.4D, cy + 0.5D, cz + rz * 0.4D, 1, 0.4D, 0.4D, 0.4D, 0.0D);
            }
        } else if (liquidationTicks % 4 == 0 && liquidationTicks > 0) {
            // Swirling between-beat ambient spores, dark smoke & rising lava embers
            sl.sendParticles(ParticleTypes.LARGE_SMOKE, cx, cy + 1.2D, cz, stage * 2, 1.4D, 1.6D, 1.4D, 0.03D);
            sl.sendParticles(ParticleTypes.REVERSE_PORTAL, cx, cy + 0.8D, cz, stage * 3, 1.8D, 2.0D, 1.8D, 0.06D);
            if (stage >= 2) {
                sl.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, cx, cy, cz, stage * 2, 1.6D, 1.8D, 1.6D, 0.05D);
            }
            if (stage >= 3) {
                sl.sendParticles(ParticleTypes.LAVA, cx, cy + 0.4D, cz, stage, 1.2D, 1.2D, 1.2D, 0.09D);
            }
        }

        // Per-second siren, HUD countdown & final 3-second peak tremor
        if (liquidationTicks % 20 == 0 && liquidationTicks > 0) {
            int sec = liquidationTicks / 20;
            float pitch = 0.65F + progress * 0.95F;
            sl.playSound(null, pos, BaseNexusMod.SIREN_ALARM_SOUND.get(), SoundSource.BLOCKS, 1.35F + progress * 0.9F, pitch);
            if (sec <= 10) {
                sl.playSound(null, pos, SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.HOSTILE, 2.0F, 0.55F + (10 - sec) * 0.12F);
                sl.sendParticles(ParticleTypes.FLAME, cx, cy + 1.0D, cz, 18, 2.2D, 2.2D, 2.2D, 0.12D);
                if (sec <= 3) {
                    sendCameraShake(sl, pos, 140.0D, 26, 0.65F + (3 - sec) * 0.15F);
                    applyScreenPulse(sl, pos, 96.0D, 24, 1);
                }
            }
            notifyNearbyPlayers(sl, Component.translatable("message.basenexus.infected_core.liq_countdown", sec), 88.0D);
            syncToClients(sl);
        }
    }

    private static void spawnVisualLightning(ServerLevel sl, double x, double y, double z) {
        LightningBolt bolt = EntityType.LIGHTNING_BOLT.create(sl);
        if (bolt != null) {
            bolt.moveTo(x, y, z);
            bolt.setVisualOnly(true);
            sl.addFreshEntity(bolt);
        }
    }

    private static void spawnSporePlasmaRing(ServerLevel sl, double cx, double cy, double cz, double radius, int points, double speed) {
        for (int i = 0; i < points; i++) {
            double ang = (Math.PI * 2.0D * i) / points;
            double rx = cx + Math.cos(ang) * radius;
            double rz = cz + Math.sin(ang) * radius;
            sl.sendParticles(ParticleTypes.CRIMSON_SPORE, rx, cy + 0.4D, rz, 2, 0.35D, 0.35D, 0.35D, speed);
            sl.sendParticles(ParticleTypes.DRAGON_BREATH, rx, cy + 0.6D, rz, 1, 0.25D, 0.25D, 0.25D, speed * 0.7D);
            if ((i & 1) == 0) {
                sl.sendParticles(ParticleTypes.PORTAL, rx, cy + 0.5D, rz, 2, 0.3D, 0.4D, 0.3D, speed * 1.4D);
            }
        }
    }

    private static void spawnBioColumn(ServerLevel sl, double cx, double cy, double cz, int height, int density) {
        for (int dy = 1; dy <= height; dy += 3) {
            double y = cy + dy;
            sl.sendParticles(ParticleTypes.DRAGON_BREATH, cx, y, cz, density * 2, 0.75D, 0.8D, 0.75D, 0.04D);
            sl.sendParticles(ParticleTypes.CRIMSON_SPORE, cx, y, cz, density * 2, 0.9D, 0.9D, 0.9D, 0.06D);
            sl.sendParticles(ParticleTypes.PORTAL, cx, y, cz, density, 0.6D, 0.8D, 0.6D, 0.14D);
        }
    }

    private static void sendCameraShake(ServerLevel sl, BlockPos center, double radius, int ticks, float intensity) {
        double rSq = radius * radius;
        NexusPackets.PrologueEffectPayload pkt = new NexusPackets.PrologueEffectPayload("camera_shake", ticks, intensity);
        for (ServerPlayer sp : sl.players()) {
            if (sp.blockPosition().distSqr(center) <= rSq) {
                PacketDistributor.sendToPlayer(sp, pkt);
            }
        }
    }

    private static void applyScreenPulse(ServerLevel sl, BlockPos center, double radius, int ticks, int amp) {
        AABB box = new AABB(center).inflate(radius);
        for (ServerPlayer sp : sl.getEntitiesOfClass(ServerPlayer.class, box)) {
            sp.addEffect(new MobEffectInstance(MobEffects.DARKNESS, ticks, amp, false, false));
        }
    }

    private void updateBiomassTier(ServerLevel sl) {
        SporeBridgeCompat.SporeProgressionSnapshot snap = SporeBridgeCompat.getSporeProgression(
                sl, worldPosition, SporeBridgeCompat.DEFAULT_PROGRESSION_RADIUS);
        int hiveminds = Math.max(snap.globalHiveminds(), querySporeHiveminds(sl));

        int effectiveCap;
        int creditTicks;
        if (ModIntegrations.hasSpore()) {
            effectiveCap = Mth.clamp(
                    SporeBridgeCompat.getMaxAllowedInfectedCoreTier(sl, worldPosition),
                    0, MAX_TIER);
            creditTicks = (snap.dominancePhase() || snap.localCalamities() > 0) ? 150
                    : (snap.localProtos() > 0 ? 120 : 100);
        } else {
            // Standalone fallback if Spore is absent: scales slowly with world day + nearby hostiles
            int nearbyHostiles = sl.getEntitiesOfClass(Mob.class, new AABB(worldPosition).inflate(48.0D),
                    ModIntegrations::isHostileThreat).size();
            long days = sl.getDayTime() / 24000L;
            int score = (int) Math.min(12, days / 3) + nearbyHostiles / 3;
            effectiveCap = Mth.clamp(1 + score / 3, MIN_TIER, MAX_TIER);
            creditTicks = 100;
        }

        boolean changed = (hiveminds != this.hivemindCount) || (effectiveCap != this.evolutionCapTier);
        this.hivemindCount = hiveminds;
        this.evolutionCapTier = effectiveCap;

        String newStatus = ModIntegrations.hasSpore()
                ? SporeBridgeCompat.describeSporeProgression(sl, worldPosition)
                : ("standalone day=" + (sl.getDayTime() / 24000L) + " cap=T" + effectiveCap);
        if (!newStatus.equals(this.evolutionStatus)) {
            this.evolutionStatus = newStatus;
            changed = true;
        }

        if (this.tier < MAX_TIER && !this.liquidating) {
            if (this.tier >= effectiveCap) {
                int req = requiredTicksForNextTier(this.tier);
                if (this.evolutionProgressTicks >= req) {
                    this.evolutionProgressTicks = Math.max(0, req - 1);
                }
                if (!this.evolutionCapped) {
                    this.evolutionCapped = true;
                    changed = true;
                }
            } else {
                if (this.evolutionCapped) {
                    this.evolutionCapped = false;
                    changed = true;
                }
                int req = requiredTicksForNextTier(this.tier);
                this.evolutionProgressTicks += creditTicks;
                if (this.evolutionProgressTicks >= req) {
                    this.evolutionProgressTicks = 0;
                    this.tier = Math.min(MAX_TIER, this.tier + 1);
                    this.evolutionCapped = (this.tier >= effectiveCap && this.tier < MAX_TIER);
                    assembleMultiblock();
                    double cx = worldPosition.getX() + 0.5D;
                    double cy = worldPosition.getY() + 1.5D;
                    double cz = worldPosition.getZ() + 0.5D;
                    sl.playSound(null, worldPosition, SoundEvents.WITHER_SPAWN, SoundSource.HOSTILE, 1.8F, 0.55F + this.tier * 0.06F);
                    spawnSporePlasmaRing(sl, cx, cy, cz, 4.0D + this.tier * 1.2D, 18, 0.09D);
                    notifyNearbyPlayers(sl, Component.literal("§4[Hive]: §cInfected Core evolved to §eT" + this.tier), 64.0D);
                    changed = true;
                }
            }
        } else if (this.evolutionCapped) {
            this.evolutionCapped = false;
            changed = true;
        }

        if (changed) {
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
        double detectR = getShieldRadius() + (liquidating ? 48.0D : 24.0D);
        AABB box = new AABB(worldPosition).inflate(detectR);
        List<Mob> sporeMobs = sl.getEntitiesOfClass(Mob.class, box,
                m -> m.isAlive() && ModIntegrations.isSporeEntity(m));
        if (sporeMobs.isEmpty()) return;

        List<Player> players = sl.getEntitiesOfClass(Player.class, box,
                p -> p.isAlive() && !p.isSpectator() && !p.isCreative());

        Vec3 coreCenter = worldPosition.getCenter();
        double rallyDistSq = (getShieldRadius() + 6.0D) * (getShieldRadius() + 6.0D);
        boolean grantHiveAura = (tickCounter % 120 == 0);
        double moveSpeed = liquidating ? 1.28D : 1.15D;

        for (Mob mob : sporeMobs) {
            LivingEntity curTarget = mob.getTarget();
            // Treat InfectedCore as allied Hive node: suppress any Spore infighting near it
            if (curTarget != null && ModIntegrations.isSporeEntity(curTarget)) {
                mob.setTarget(null);
                curTarget = null;
            }
            if (grantHiveAura && mob.distanceToSqr(coreCenter) <= rallyDistSq) {
                mob.addEffect(new MobEffectInstance(MobEffects.REGENERATION, 140, 0, true, false));
            }
            if (players.isEmpty()) continue;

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
            if (curTarget == null || !curTarget.isAlive()) {
                mob.setTarget(nearest);
            }
            if (liquidating || mob.distanceToSqr(coreCenter) > rallyDistSq) {
                mob.getNavigation().moveTo(nearest, moveSpeed);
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

        // Spawn tier-scaled guardian waves at 25% / 55% / 85% hack progress
        int pctNow = (int) ((hackProgress / (float) HACK_TARGET_TICKS) * 100.0F);
        if (hackSpawnCooldown <= 0) {
            if (hackWaveStage < 1 && pctNow >= 25) {
                hackWaveStage = 1;
                spawnGuardianDefenders(sl, player, Math.max(2, 1 + tier / 2));
                hackSpawnCooldown = 60;
            } else if (hackWaveStage < 2 && pctNow >= 55) {
                hackWaveStage = 2;
                spawnGuardianDefenders(sl, player, 2 + tier / 2);
                hackSpawnCooldown = 60;
            } else if (hackWaveStage < 3 && pctNow >= 85) {
                hackWaveStage = 3;
                spawnGuardianDefenders(sl, player, 2 + tier);
                hackSpawnCooldown = 60;
            }
        }

        int pct = pctNow;
        player.displayClientMessage(Component.translatable("message.basenexus.infected_core.hack_progress", pct), true);

        if (hackProgress >= HACK_TARGET_TICKS) {
            openBreach(sl, angle, BREACH_DURATION_TICKS);
            hackProgress = 0;
            hackWaveStage = 0;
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
        notifyNearbyPlayers(sl, Component.translatable("message.basenexus.infected_core.breach_opened", ticks / 20), 64.0D);
        com.basenexus.event.NexusAdvancements.grantNearby(sl, worldPosition, 64.0D, "firewall_breach");
    }

    public void tryStartLiquidation(Player player, ItemStack codeStack) {
        if (!(level instanceof ServerLevel sl)) return;
        if (liquidating) {
            player.displayClientMessage(Component.translatable("message.basenexus.infected_core.liq_already"), true);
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
        notifyNearbyPlayers(sl, Component.translatable("message.basenexus.infected_core.liq_accepted"), 96.0D);
        spawnGuardianDefenders(sl, player, 3);
    }

    private void finishLiquidation(ServerLevel sl) {
        this.liquidating = false;
        this.liquidationTicks = 0;
        BlockPos center = this.worldPosition;
        double cx = center.getX() + 0.5D;
        double cy = center.getY() + 1.2D;
        double cz = center.getZ() + 0.5D;

        // Dramatic organic Virex/Spore detonation visuals & shockwave (ZERO laggy level.explode terrain grief!)
        sl.sendParticles(ParticleTypes.SONIC_BOOM, cx, cy, cz, 12, 3.8D, 2.8D, 3.8D, 0.0D);
        sl.sendParticles(ParticleTypes.EXPLOSION_EMITTER, cx, cy, cz, 14, 4.0D, 2.8D, 4.0D, 0.0D);
        sl.sendParticles(ParticleTypes.DRAGON_BREATH, cx, cy, cz, 75, 4.8D, 3.5D, 4.8D, 0.22D);
        sl.sendParticles(ParticleTypes.CRIMSON_SPORE, cx, cy, cz, 90, 5.5D, 3.8D, 5.5D, 0.20D);
        sl.sendParticles(ParticleTypes.PORTAL, cx, cy, cz, 75, 4.5D, 3.2D, 4.5D, 0.35D);
        sl.sendParticles(ParticleTypes.FLAME, cx, cy, cz, 60, 4.2D, 2.8D, 4.2D, 0.22D);
        sl.sendParticles(ParticleTypes.LARGE_SMOKE, cx, cy + 1.0D, cz, 45, 4.5D, 3.0D, 4.5D, 0.10D);

        // Triple radial expanding shockwave rings + skyward bio-discharge column
        spawnSporePlasmaRing(sl, cx, cy, cz, 5.5D, 20, 0.18D);
        spawnSporePlasmaRing(sl, cx, cy + 0.5D, cz, 11.5D, 24, 0.22D);
        spawnSporePlasmaRing(sl, cx, cy + 1.0D, cz, 18.0D, 28, 0.26D);
        spawnBioColumn(sl, cx, cy, cz, 32, 3);
        for (int dy = 2; dy <= 28; dy += 6) {
            sl.sendParticles(ParticleTypes.EXPLOSION_EMITTER, cx, cy + dy, cz, 2, 1.4D, 1.0D, 1.4D, 0.0D);
        }

        // Visual lightning crown around the detonating core
        spawnVisualLightning(sl, cx, cy, cz);
        for (int li = 0; li < 6; li++) {
            double ang = (Math.PI * 2.0D * li) / 6.0D;
            spawnVisualLightning(sl, cx + Math.cos(ang) * 7.0D, cy, cz + Math.sin(ang) * 7.0D);
        }

        // Layered catastrophic organic acoustics
        sl.playSound(null, center, SoundEvents.ENDER_DRAGON_DEATH, SoundSource.HOSTILE, 3.8F, 0.48F);
        sl.playSound(null, center, SoundEvents.WITHER_DEATH, SoundSource.HOSTILE, 3.6F, 0.58F);
        sl.playSound(null, center, SoundEvents.WARDEN_SONIC_BOOM, SoundSource.HOSTILE, 3.4F, 0.55F);
        sl.playSound(null, center, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.HOSTILE, 4.0F, 0.45F);

        // Cinematic player shockwave feedback (shake + brief flash + radial pushback)
        AABB fxBox = new AABB(center).inflate(112.0D);
        NexusPackets.PrologueEffectPayload shakePkt = new NexusPackets.PrologueEffectPayload("shockwave_shake", 70, 1.0F);
        NexusPackets.PrologueEffectPayload flashPkt = new NexusPackets.PrologueEffectPayload("whiteout_tinnitus", 18, 0.75F);
        for (ServerPlayer sp : sl.getEntitiesOfClass(ServerPlayer.class, fxBox)) {
            double dSq = sp.distanceToSqr(cx, cy, cz);
            PacketDistributor.sendToPlayer(sp, shakePkt);
            if (dSq <= 48.0D * 48.0D) {
                PacketDistributor.sendToPlayer(sp, flashPkt);
            }
            if (dSq <= 56.0D * 56.0D) {
                sp.addEffect(new MobEffectInstance(MobEffects.BLINDNESS, 40, 0, false, false));
                sp.addEffect(new MobEffectInstance(MobEffects.DARKNESS, 85, 0, false, false));
                sp.addEffect(new MobEffectInstance(MobEffects.CONFUSION, 90, 0, false, false));
                double dist = Math.max(2.0D, Math.sqrt(dSq));
                if (dist <= 26.0D) {
                    double push = (1.0D - dist / 28.0D) * 0.95D;
                    sp.push((sp.getX() - cx) / dist * push, 0.35D * push + 0.12D, (sp.getZ() - cz) / dist * push);
                    sp.hurtMarked = true;
                }
            }
        }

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

        // Cleanse mycelium-infected cables within shield radius + 12 blocks
        int cableR = (int) Math.ceil(getShieldRadius()) + 12;
        int minCx = (center.getX() - cableR) >> 4;
        int maxCx = (center.getX() + cableR) >> 4;
        int minCz = (center.getZ() - cableR) >> 4;
        int maxCz = (center.getZ() + cableR) >> 4;
        double cableRSq = cableR * cableR;
        for (int chx = minCx; chx <= maxCx; chx++) {
            for (int chz = minCz; chz <= maxCz; chz++) {
                if (!sl.hasChunk(chx, chz)) continue;
                for (BlockEntity be : sl.getChunk(chx, chz).getBlockEntities().values()) {
                    if (be instanceof EnergyCableBlockEntity cable && cable.isMyceliumInfected()
                            && be.getBlockPos().distSqr(center) <= cableRSq) {
                        cable.setMyceliumInfected(false);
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

        // Spawn tier-scaled trophy chest so loot isn't lost in lava/explosion
        disassembleMultiblock();
        sl.removeBlock(center, false);
        spawnTrophyCrate(sl, center);

        notifyNearbyPlayers(sl, Component.translatable("message.basenexus.infected_core.liquidated"), 96.0D);
        com.basenexus.event.NexusAdvancements.grantNearby(sl, center, 96.0D, "proto_liquidated");
    }

    private void spawnTrophyCrate(ServerLevel sl, BlockPos pos) {
        sl.setBlock(pos, Blocks.CHEST.defaultBlockState(), Block.UPDATE_ALL);
        if (sl.getBlockEntity(pos) instanceof net.minecraft.world.level.block.entity.ChestBlockEntity chest) {
            int slot = 0;
            chest.setItem(slot++, new ItemStack(BaseNexusMod.NEXUS_RELIC_KEY.get(), 1));
            chest.setItem(slot++, new ItemStack(Items.NETHERITE_SCRAP, 1 + tier));
            chest.setItem(slot++, new ItemStack(Items.DIAMOND, 2 + tier * 2));
            if (tier >= 3) {
                chest.setItem(slot++, new ItemStack(BaseNexusMod.CORE_MEMORY_SEED.get(), 1));
            }
            if (tier >= 4) {
                chest.setItem(slot++, new ItemStack(sl.random.nextBoolean()
                        ? BaseNexusMod.MODULE_SHIELD.get()
                        : BaseNexusMod.MODULE_ENERGY.get(), 1));
            }
            if (tier >= 5 && sl.random.nextFloat() < 0.65F) {
                chest.setItem(slot, new ItemStack(BaseNexusMod.RELIC_RTG_CORE_ITEM.get(), 1));
            }
            chest.setChanged();
        } else {
            dropReward(sl, pos, new ItemStack(BaseNexusMod.NEXUS_RELIC_KEY.get(), 1));
            dropReward(sl, pos, new ItemStack(Items.NETHERITE_SCRAP, 1 + tier));
            dropReward(sl, pos, new ItemStack(Items.DIAMOND, 2 + tier));
        }
    }

    private void spawnLiquidationWave(ServerLevel sl, int desiredCount) {
        Player target = sl.getNearestPlayer(worldPosition.getX() + 0.5D, worldPosition.getY() + 0.5D, worldPosition.getZ() + 0.5D, 72.0D, false);
        if (target == null) return;
        int alive = sl.getEntitiesOfClass(Mob.class, new AABB(worldPosition).inflate(36.0D),
                m -> m.isAlive() && (ModIntegrations.isSporeEntity(m) || ModIntegrations.isHostileThreat(m))).size();
        int cap = 4 + tier * 2;
        int toSpawn = Math.max(0, Math.min(desiredCount, cap - alive));
        if (toSpawn > 0) {
            spawnGuardianDefenders(sl, target, toSpawn);
        }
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

    private void notifyNearbyPlayers(ServerLevel sl, Component msg, double radius) {
        double rSq = radius * radius;
        for (ServerPlayer sp : sl.players()) {
            if (sp.blockPosition().distSqr(worldPosition) <= rSq) {
                sp.displayClientMessage(msg, true);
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
        tag.putInt("EvolutionProgressTicks", evolutionProgressTicks);
        tag.putInt("EvolutionCapTier", evolutionCapTier);
        tag.putBoolean("EvolutionCapped", evolutionCapped);
        tag.putString("EvolutionStatus", evolutionStatus == null ? "" : evolutionStatus);
        tag.putFloat("BreachAngle", breachAngle);
        tag.putInt("BreachTicks", breachTicks);
        tag.putInt("HackProgress", hackProgress);
        tag.putFloat("HackTargetAngle", hackTargetAngle);
        tag.putBoolean("Liquidating", liquidating);
        tag.putInt("LiquidationTicks", liquidationTicks);
        MultiblockHelper.saveDummies(tag, dummyPositions);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        tier = Mth.clamp(tag.getInt("Tier"), 0, MAX_TIER);
        hivemindCount = tag.getInt("HivemindCount");
        evolutionProgressTicks = Math.max(0, tag.getInt("EvolutionProgressTicks"));
        evolutionCapTier = tag.contains("EvolutionCapTier") ? Mth.clamp(tag.getInt("EvolutionCapTier"), 0, MAX_TIER) : tier;
        evolutionCapped = tag.getBoolean("EvolutionCapped");
        evolutionStatus = tag.getString("EvolutionStatus");
        breachAngle = tag.getFloat("BreachAngle");
        breachTicks = Math.max(0, tag.getInt("BreachTicks"));
        hackProgress = Math.max(0, tag.getInt("HackProgress"));
        hackTargetAngle = tag.getFloat("HackTargetAngle");
        liquidating = tag.getBoolean("Liquidating");
        liquidationTicks = Math.max(0, tag.getInt("LiquidationTicks"));
        MultiblockHelper.loadDummies(tag, dummyPositions);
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
