package com.basenexus.block;

import com.basenexus.BaseNexusMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.energy.IEnergyStorage;
import software.bernie.geckolib.animatable.GeoBlockEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * Autonomous Outpost Crystal (non-upgradeable relay/outpost mini-grid):
 * - Capturable/claimable by players; exists in intact or corrupted variants (synced to client).
 * - Projects a local autonomous mini-shield (~14 block radius) when active & powered.
 * - Tracks linked Relic Generators & defense turrets within 18 blocks and trickle-charges turrets.
 * - Connects with Scout Drones (NexusDroneEntity in SCOUT mode) to survey Spore biomass, Hordes, and POIs.
 * - 2+ active Outpost Nodes + Scout Recon data triangulate & synthesize liquidation_code + report Infected Core coords/tier.
 * - Once per in-game day (24000 ticks), intercepts a dead transponder and drops an orbital_supply_pod nearby.
 */
public class OutpostNodeBlockEntity extends BlockEntity implements GeoBlockEntity {
    public static final int ORBITAL_DROP_INTERVAL_TICKS = 24000;
    public static final int CODE_SYNTHESIS_COOLDOWN_TICKS = 6000;
    public static final int MINI_SHIELD_RADIUS = 14;
    public static final float MAX_MINI_SHIELD_HP = 600.0F;
    public static final int MAX_MINI_ENERGY = 100_000;
    public static final int AUTONOMOUS_GEN_FE_PER_TICK = 15;
    public static final int MINI_SHIELD_UPKEEP_FE_PER_TICK = 10;
    public static final double LINK_SCAN_RADIUS = 18.0D;
    public static final double CORRUPTION_SCAN_RADIUS = 48.0D;

    private static final RawAnimation IDLE_ANIM = RawAnimation.begin().thenLoop("animation.outpost_node.idle");
    private static final RawAnimation ACTIVE_ANIM = RawAnimation.begin().thenLoop("animation.outpost_node.active");
    private static final RawAnimation CORRUPTED_IDLE_ANIM = RawAnimation.begin().thenLoop("animation.outpost_node_corrupted.idle");
    private static final RawAnimation CORRUPTED_ACTIVE_ANIM = RawAnimation.begin().thenLoop("animation.outpost_node_corrupted.active");

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    @Nullable
    private UUID ownerUuid;
    private String ownerName = "";
    private boolean active = false;
    private boolean corrupted = false;

    // Autonomous mini-grid state (synced to client)
    private int energyStored = 20_000;
    private float miniShieldHp = MAX_MINI_SHIELD_HP;
    private boolean miniShieldActive = false;
    private int linkedRelicCount = 0;
    private int linkedTurretCount = 0;
    private final List<BlockPos> linkedRelicPositions = new ArrayList<>();
    private final List<BlockPos> linkedTurretPositions = new ArrayList<>();
    private long lastGridScanTick = -200L;

    // Scout Drone Recon Data
    private boolean hasReconData = false;
    private int reconBiomass = 0;
    private int reconHordes = 0;
    private BlockPos reconPoiPos = BlockPos.ZERO;
    private int reconPoiTier = 0;
    private long lastReconGameTime = 0L;

    // Daily Orbital Supply Pod & Triangulation Cooldown
    private int supplyDropTicks = 0;
    private int codeCooldownTicks = 0;
    private int triangulateTicks = 0;
    @Nullable
    private UUID triangulatePlayerUuid = null;
    private int tickCounter = 0;

    private final IEnergyStorage energyStorage = new IEnergyStorage() {
        @Override
        public int receiveEnergy(int maxReceive, boolean simulate) {
            if (maxReceive <= 0 || corrupted) return 0;
            int space = MAX_MINI_ENERGY - energyStored;
            int acc = Math.min(space, maxReceive);
            if (!simulate && acc > 0) {
                energyStored += acc;
                setChanged();
            }
            return acc;
        }

        @Override
        public int extractEnergy(int maxExtract, boolean simulate) {
            if (maxExtract <= 0) return 0;
            int ext = Math.min(energyStored, maxExtract);
            if (!simulate && ext > 0) {
                energyStored -= ext;
                setChanged();
            }
            return ext;
        }

        @Override
        public int getEnergyStored() {
            return energyStored;
        }

        @Override
        public int getMaxEnergyStored() {
            return MAX_MINI_ENERGY;
        }

        @Override
        public boolean canExtract() {
            return !corrupted;
        }

        @Override
        public boolean canReceive() {
            return !corrupted;
        }
    };

    public OutpostNodeBlockEntity(BlockPos pos, BlockState state) {
        super(BaseNexusMod.OUTPOST_NODE_BE.get(), pos, state);
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (this.level != null) {
            InfectedCoreRegistry.registerOutpostNode(this.level, this.worldPosition);
        }
    }

    @Override
    public void setRemoved() {
        if (this.level != null) {
            InfectedCoreRegistry.unregisterOutpostNode(this.level, this.worldPosition);
        }
        super.setRemoved();
    }

    public IEnergyStorage getEnergyStorage() {
        return energyStorage;
    }

    public boolean isActive() {
        return active && ownerUuid != null;
    }

    public boolean isCorrupted() {
        return corrupted;
    }

    public void setCorrupted(boolean corrupted) {
        if (this.corrupted == corrupted) return;
        this.corrupted = corrupted;
        if (corrupted) {
            this.miniShieldActive = false;
        }
        markDirtyAndSync();
    }

    public int getMiniShieldRadius() {
        return MINI_SHIELD_RADIUS;
    }

    public float getMiniShieldHp() {
        return miniShieldHp;
    }

    public float getMaxMiniShieldHp() {
        return MAX_MINI_SHIELD_HP;
    }

    public boolean isMiniShieldActive() {
        return miniShieldActive && !corrupted && miniShieldHp > 0.0F;
    }

    public int getEnergyStored() {
        return energyStored;
    }

    public int getMaxEnergy() {
        return MAX_MINI_ENERGY;
    }

    public int getLinkedRelicCount() {
        return linkedRelicCount;
    }

    public int getLinkedTurretCount() {
        return linkedTurretCount;
    }

    public List<BlockPos> getLinkedRelicPositions() {
        return Collections.unmodifiableList(linkedRelicPositions);
    }

    public List<BlockPos> getLinkedTurretPositions() {
        return Collections.unmodifiableList(linkedTurretPositions);
    }

    public int getSupplyDropRemainingSeconds() {
        return Math.max(0, (ORBITAL_DROP_INTERVAL_TICKS - supplyDropTicks) / 20);
    }

    public String getOwnerName() {
        return ownerName;
    }

    public boolean isBlackoutMode() {
        return isActive() && !corrupted && energyStored <= 0;
    }

    public Component getUnifiedDisplayName() {
        return Component.translatable(corrupted
                ? "block.basenexus.outpost_node.corrupted"
                : "block.basenexus.outpost_node");
    }

    @Nullable
    public UUID getOwnerUuid() {
        return ownerUuid;
    }

    public boolean hasReconData() {
        return hasReconData;
    }

    public void receiveScoutRecon(ServerLevel sl, int biomass, int hordes, @Nullable BlockPos poiPos, int poiTier) {
        this.reconBiomass = biomass;
        this.reconHordes = hordes;
        this.reconPoiPos = poiPos != null ? poiPos.immutable() : BlockPos.ZERO;
        this.reconPoiTier = poiTier;
        this.hasReconData = true;
        this.lastReconGameTime = sl.getGameTime();
        setChanged();
    }

    private void scanMiniGrid(ServerLevel sl) {
        List<BlockPos> relics = new ArrayList<>();
        List<BlockPos> turrets = new ArrayList<>();
        double rSq = LINK_SCAN_RADIUS * LINK_SCAN_RADIUS;

        for (BlockPos rp : RelicGeneratorBlockEntity.getAllRelics(sl)) {
            if (rp.distSqr(worldPosition) <= rSq && sl.isLoaded(rp)) {
                relics.add(rp.immutable());
            }
        }

        int minCx = (worldPosition.getX() - (int) Math.ceil(LINK_SCAN_RADIUS)) >> 4;
        int maxCx = (worldPosition.getX() + (int) Math.ceil(LINK_SCAN_RADIUS)) >> 4;
        int minCz = (worldPosition.getZ() - (int) Math.ceil(LINK_SCAN_RADIUS)) >> 4;
        int maxCz = (worldPosition.getZ() + (int) Math.ceil(LINK_SCAN_RADIUS)) >> 4;
        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                if (!sl.hasChunk(cx, cz)) continue;
                for (BlockEntity be : sl.getChunk(cx, cz).getBlockEntities().values()) {
                    if (be.isRemoved()) continue;
                    BlockPos bp = be.getBlockPos();
                    if (bp.equals(worldPosition) || bp.distSqr(worldPosition) > rSq) continue;
                    if (be.getClass().getName().toLowerCase().contains("turret")) {
                        turrets.add(bp.immutable());
                    }
                }
            }
        }

        boolean changed = relics.size() != linkedRelicCount
                || turrets.size() != linkedTurretCount
                || !relics.equals(linkedRelicPositions)
                || !turrets.equals(linkedTurretPositions);

        linkedRelicPositions.clear();
        linkedRelicPositions.addAll(relics);
        linkedTurretPositions.clear();
        linkedTurretPositions.addAll(turrets);
        linkedRelicCount = relics.size();
        linkedTurretCount = turrets.size();
        if (changed) {
            markDirtyAndSync();
        }
    }

    public static void tickServer(Level level, BlockPos pos, BlockState state, OutpostNodeBlockEntity node) {
        if (!(level instanceof ServerLevel sl)) return;
        node.tickCounter++;

        if (node.codeCooldownTicks > 0) {
            node.codeCooldownTicks--;
        }

        long now = sl.getGameTime();
        if (now - node.lastGridScanTick >= 100L) {
            node.lastGridScanTick = now;
            node.scanMiniGrid(sl);

            // Auto-detect corruption on unclaimed outposts near an Infected Core
            if (!node.isActive() && !node.corrupted) {
                InfectedCoreBlockEntity nearInf = InfectedCoreRegistry.findNearestInfectedCore(sl, pos, CORRUPTION_SCAN_RADIUS);
                if (nearInf != null) {
                    node.setCorrupted(true);
                }
            }
        }

        // Autonomous mini-grid energy & shield maintenance
        if (node.corrupted) {
            if (node.miniShieldActive) {
                node.miniShieldActive = false;
                node.markDirtyAndSync();
            }
            if (node.tickCounter % 35 == 0) {
                sl.sendParticles(ParticleTypes.CRIMSON_SPORE,
                        pos.getX() + 0.5D, pos.getY() + 1.4D, pos.getZ() + 0.5D,
                        3, 0.5D, 0.6D, 0.5D, 0.02D);
            }
            return;
        }

        if (!node.isActive()) {
            if (node.energyStored < MAX_MINI_ENERGY / 4 && node.tickCounter % 20 == 0) {
                node.energyStored = Math.min(MAX_MINI_ENERGY / 4, node.energyStored + 100);
            }
            return;
        }

        boolean sync = false;

        // Autonomous relic trickle generation + pull from linked Relic Generators
        int gen = AUTONOMOUS_GEN_FE_PER_TICK + node.linkedRelicCount * 20;
        if (node.energyStored < MAX_MINI_ENERGY) {
            node.energyStored = Math.min(MAX_MINI_ENERGY, node.energyStored + gen);
        }
        if (node.tickCounter % 20 == 0 && node.energyStored < MAX_MINI_ENERGY) {
            for (BlockPos rp : node.linkedRelicPositions) {
                if (!sl.isLoaded(rp)) continue;
                IEnergyStorage relicEs = sl.getCapability(Capabilities.EnergyStorage.BLOCK, rp, null);
                if (relicEs != null && relicEs.canExtract()) {
                    int want = Math.min(1000, MAX_MINI_ENERGY - node.energyStored);
                    int pulled = relicEs.extractEnergy(want, false);
                    if (pulled > 0) {
                        node.energyStored += pulled;
                        sync = true;
                    }
                }
            }
            // Trickle charge linked turrets inside the mini-grid
            for (BlockPos tp : node.linkedTurretPositions) {
                if (node.energyStored < 500 || !sl.isLoaded(tp)) continue;
                IEnergyStorage turretEs = sl.getCapability(Capabilities.EnergyStorage.BLOCK, tp, null);
                if (turretEs != null && turretEs.canReceive()) {
                    int sent = turretEs.receiveEnergy(Math.min(400, node.energyStored - 200), false);
                    if (sent > 0) {
                        node.energyStored -= sent;
                    }
                }
            }
        }

        // Local mini-shield (~14 block radius)
        if (node.energyStored >= MINI_SHIELD_UPKEEP_FE_PER_TICK) {
            node.energyStored -= MINI_SHIELD_UPKEEP_FE_PER_TICK;
            if (node.miniShieldHp < MAX_MINI_SHIELD_HP) {
                node.miniShieldHp = Math.min(MAX_MINI_SHIELD_HP, node.miniShieldHp + 0.5F);
            }
            if (!node.miniShieldActive && node.miniShieldHp >= MAX_MINI_SHIELD_HP * 0.15F) {
                node.miniShieldActive = true;
                sync = true;
            }
        } else if (node.miniShieldActive) {
            node.miniShieldActive = false;
            sync = true;
        }

        // Escalating triangulation pulse sequence before awarding liquidation_code
        if (node.triangulateTicks > 0) {
            node.triangulateTicks--;
            if (node.triangulateTicks % 8 == 7) {
                float progress = 1.0F - (node.triangulateTicks / 40.0F);
                sl.playSound(null, pos, SoundEvents.NOTE_BLOCK_CHIME.value(), SoundSource.BLOCKS,
                        0.9F + progress * 0.4F, 0.85F + progress * 0.85F);
                sl.playSound(null, pos, SoundEvents.NOTE_BLOCK_BIT.value(), SoundSource.BLOCKS,
                        0.6F, 0.9F + progress * 0.9F);
                for (double y = 1.5D; y <= 14.0D; y += 1.25D) {
                    sl.sendParticles(ParticleTypes.END_ROD,
                            pos.getX() + 0.5D, pos.getY() + y, pos.getZ() + 0.5D,
                            2, 0.08D, 0.1D, 0.08D, 0.01D);
                }
                sl.sendParticles(ParticleTypes.ELECTRIC_SPARK,
                        pos.getX() + 0.5D, pos.getY() + 1.4D, pos.getZ() + 0.5D,
                        8, 0.35D, 0.4D, 0.35D, 0.04D);
            }
            if (node.triangulateTicks == 0) {
                node.awardLiquidationCode(sl);
            }
        }

        // Ambient active beacon ping
        if (node.tickCounter % 40 == 0) {
            sl.sendParticles(ParticleTypes.END_ROD,
                    pos.getX() + 0.5D, pos.getY() + 1.8D, pos.getZ() + 0.5D,
                    2, 0.1D, 0.2D, 0.1D, 0.01D);
        }

        // Daily Orbital Supply Pod drop (once per 24000 ticks)
        node.supplyDropTicks++;
        if (node.supplyDropTicks >= ORBITAL_DROP_INTERVAL_TICKS) {
            node.supplyDropTicks = 0;
            node.spawnOrbitalSupplyPod(sl);
            node.setChanged();
        }

        if (sync || node.tickCounter % 40 == 0) {
            node.markDirtyAndSync();
        }
    }

    public void onPlayerInteract(Player player) {
        if (!(level instanceof ServerLevel sl)) return;

        if (!isActive() || (ownerUuid != null && !ownerUuid.equals(player.getUUID()) && player.isShiftKeyDown())) {
            boolean wasCorrupted = this.corrupted;
            this.corrupted = false;
            this.ownerUuid = player.getUUID();
            this.ownerName = player.getGameProfile().getName();
            this.active = true;
            this.miniShieldActive = this.energyStored >= MINI_SHIELD_UPKEEP_FE_PER_TICK;
            // First drop ready ~60s after claiming, then once every 24000 ticks
            if (this.supplyDropTicks == 0) {
                this.supplyDropTicks = ORBITAL_DROP_INTERVAL_TICKS - 1200;
            }
            scanMiniGrid(sl);
            markDirtyAndSync();
            sl.playSound(null, worldPosition, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 1.0F, wasCorrupted ? 1.05F : 1.3F);
            sl.sendParticles(ParticleTypes.ELECTRIC_SPARK,
                    worldPosition.getX() + 0.5D, worldPosition.getY() + 1.2D, worldPosition.getZ() + 0.5D,
                    18, 0.4D, 0.5D, 0.4D, 0.05D);
            player.displayClientMessage(Component.translatable(wasCorrupted
                    ? "message.basenexus.outpost.purified_claimed"
                    : "message.basenexus.outpost.claimed"), true);
            int claimedActive = 0;
            for (OutpostNodeBlockEntity n : InfectedCoreRegistry.getOutpostNodes(sl)) {
                if (n.isActive()) claimedActive++;
            }
            if (claimedActive >= 2 && player instanceof ServerPlayer sp) {
                com.basenexus.event.NexusAdvancements.grant(sp, "outpost_network");
            }
            return;
        }

        List<OutpostNodeBlockEntity> allNodes = InfectedCoreRegistry.getOutpostNodes(sl);
        int activeCount = 0;
        boolean anyRecon = this.hasReconData;
        int bestBiomass = this.reconBiomass;
        int bestHordes = this.reconHordes;
        BlockPos bestPoi = this.reconPoiPos;
        int bestTier = this.reconPoiTier;

        for (OutpostNodeBlockEntity n : allNodes) {
            if (!n.isActive()) continue;
            activeCount++;
            if (n.hasReconData && (!anyRecon || n.lastReconGameTime > this.lastReconGameTime)) {
                anyRecon = true;
                bestBiomass = n.reconBiomass;
                bestHordes = n.reconHordes;
                if (!n.reconPoiPos.equals(BlockPos.ZERO)) {
                    bestPoi = n.reconPoiPos;
                    bestTier = n.reconPoiTier;
                }
            }
        }

        // Also check nearest InfectedCore directly if scout recon found none in cache
        if (bestPoi.equals(BlockPos.ZERO)) {
            InfectedCoreBlockEntity nearest = InfectedCoreRegistry.findNearestInfectedCore(sl, worldPosition, 512.0D);
            if (nearest != null) {
                bestPoi = nearest.getBlockPos();
                bestTier = nearest.getTier();
            }
        }

        if (activeCount >= 2 && anyRecon) {
            if (player instanceof ServerPlayer sp) {
                com.basenexus.event.NexusAdvancements.grant(sp, "outpost_network");
            }
            Component poiText = bestPoi.equals(BlockPos.ZERO)
                    ? Component.translatable("message.basenexus.outpost.poi_none")
                    : Component.translatable("message.basenexus.outpost.poi_found",
                            Math.max(1, bestTier), bestPoi.getX(), bestPoi.getY(), bestPoi.getZ());
            player.sendSystemMessage(Component.translatable("message.basenexus.outpost.triangulation_report",
                    activeCount, bestBiomass, bestHordes, poiText));

            if (triangulateTicks > 0) {
                player.displayClientMessage(Component.translatable("message.basenexus.outpost.synthesizing"), true);
            } else if (codeCooldownTicks <= 0) {
                triangulateTicks = 40;
                triangulatePlayerUuid = player.getUUID();
                setChanged();
                sl.playSound(null, worldPosition, SoundEvents.BEACON_AMBIENT, SoundSource.BLOCKS, 1.0F, 1.2F);
                player.displayClientMessage(Component.translatable("message.basenexus.outpost.sync_started"), true);
            } else {
                int sec = Math.max(1, codeCooldownTicks / 20);
                player.displayClientMessage(Component.translatable("message.basenexus.outpost.cooldown", sec), true);
            }
        } else {
            if (activeCount == 1) {
                if (!bestPoi.equals(BlockPos.ZERO)) {
                    double dx = bestPoi.getX() - worldPosition.getX();
                    double dz = bestPoi.getZ() - worldPosition.getZ();
                    double deg = Math.toDegrees(Math.atan2(dx, -dz));
                    if (deg < 0.0D) deg += 360.0D;
                    int dirIdx = ((int) Math.round(deg / 45.0D)) & 7;
                    Component dirLabel = Component.translatable("message.basenexus.dir." + dirIdx);
                    int approxDist = Math.max(25, ((int) Math.round(Math.sqrt(dx * dx + dz * dz) / 25.0D)) * 25);
                    player.sendSystemMessage(Component.translatable("message.basenexus.outpost.bearing_found",
                            dirLabel, Math.round(deg), approxDist));
                } else {
                    player.sendSystemMessage(Component.translatable("message.basenexus.outpost.bearing_none"));
                }
            }
            int dropRemSec = getSupplyDropRemainingSeconds();
            Component reconStatus = Component.translatable(anyRecon
                    ? "message.basenexus.outpost.recon_ok"
                    : "message.basenexus.outpost.recon_missing");
            player.displayClientMessage(Component.translatable("message.basenexus.outpost.status",
                    activeCount, reconStatus, dropRemSec), true);
        }
    }

    private void awardLiquidationCode(ServerLevel sl) {
        ItemStack code = new ItemStack(BaseNexusMod.LIQUIDATION_CODE.get());
        Player target = triangulatePlayerUuid != null ? sl.getPlayerByUUID(triangulatePlayerUuid) : null;
        triangulatePlayerUuid = null;
        if (target != null) {
            if (!target.addItem(code)) {
                sl.addFreshEntity(new ItemEntity(sl,
                        worldPosition.getX() + 0.5D, worldPosition.getY() + 1.2D, worldPosition.getZ() + 0.5D, code));
            }
            target.displayClientMessage(Component.translatable("message.basenexus.outpost.code_awarded"), true);
        } else {
            sl.addFreshEntity(new ItemEntity(sl,
                    worldPosition.getX() + 0.5D, worldPosition.getY() + 1.2D, worldPosition.getZ() + 0.5D, code));
        }
        codeCooldownTicks = CODE_SYNTHESIS_COOLDOWN_TICKS;
        setChanged();
        sl.playSound(null, worldPosition, SoundEvents.BEACON_POWER_SELECT, SoundSource.BLOCKS, 1.1F, 1.4F);
        sl.sendParticles(ParticleTypes.END_ROD,
                worldPosition.getX() + 0.5D, worldPosition.getY() + 1.6D, worldPosition.getZ() + 0.5D,
                28, 0.4D, 0.8D, 0.4D, 0.08D);
    }

    private void spawnOrbitalSupplyPod(ServerLevel sl) {
        for (int attempt = 0; attempt < 8; attempt++) {
            double ang = sl.random.nextDouble() * Math.PI * 2.0D;
            double dist = 6.0D + sl.random.nextDouble() * 8.0D;
            int px = Mth.floor(worldPosition.getX() + 0.5D + Math.cos(ang) * dist);
            int pz = Mth.floor(worldPosition.getZ() + 0.5D + Math.sin(ang) * dist);
            int py = sl.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, px, pz);
            BlockPos dropPos = new BlockPos(px, py, pz);
            if (!sl.isLoaded(dropPos)) continue;
            if (sl.getBlockState(dropPos).canBeReplaced()) {
                sl.setBlock(dropPos, BaseNexusMod.ORBITAL_SUPPLY_POD_BLOCK.get().defaultBlockState(), Block.UPDATE_ALL);
                sl.playSound(null, dropPos.above(16), SoundEvents.FIREWORK_ROCKET_LAUNCH, SoundSource.BLOCKS, 1.6F, 0.7F);
                for (int dy = 48; dy >= 1; dy -= 2) {
                    sl.sendParticles(ParticleTypes.FLAME,
                            dropPos.getX() + 0.5D, dropPos.getY() + dy, dropPos.getZ() + 0.5D,
                            3, 0.18D, 0.3D, 0.18D, 0.02D);
                    sl.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE,
                            dropPos.getX() + 0.5D, dropPos.getY() + dy, dropPos.getZ() + 0.5D,
                            2, 0.22D, 0.3D, 0.22D, 0.02D);
                }
                sl.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE,
                        dropPos.getX() + 0.5D, dropPos.getY() + 1.0D, dropPos.getZ() + 0.5D,
                        28, 0.8D, 1.5D, 0.8D, 0.04D);
                sl.sendParticles(ParticleTypes.FLAME,
                        dropPos.getX() + 0.5D, dropPos.getY() + 0.6D, dropPos.getZ() + 0.5D,
                        20, 0.6D, 0.4D, 0.6D, 0.08D);
                sl.sendParticles(ParticleTypes.EXPLOSION,
                        dropPos.getX() + 0.5D, dropPos.getY() + 0.5D, dropPos.getZ() + 0.5D,
                        3, 0.3D, 0.3D, 0.3D, 0.02D);
                sl.playSound(null, dropPos, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 1.5F, 0.85F);
                sl.playSound(null, dropPos, SoundEvents.ANVIL_LAND, SoundSource.BLOCKS, 1.3F, 0.65F);
                sl.playSound(null, dropPos, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 1.2F, 0.9F);

                if (ownerUuid != null) {
                    Player owner = sl.getPlayerByUUID(ownerUuid);
                    if (owner instanceof ServerPlayer sp) {
                        sp.displayClientMessage(Component.translatable("message.basenexus.outpost.pod_dropped",
                                dropPos.getX(), dropPos.getY(), dropPos.getZ()), false);
                    }
                }
                return;
            }
        }
    }

    public void markDirtyAndSync() {
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (ownerUuid != null) tag.putUUID("Owner", ownerUuid);
        tag.putString("OwnerName", ownerName);
        tag.putBoolean("Active", active);
        tag.putBoolean("Corrupted", corrupted);
        tag.putInt("Energy", energyStored);
        tag.putFloat("MiniShieldHp", miniShieldHp);
        tag.putBoolean("MiniShieldActive", miniShieldActive);
        tag.putInt("LinkedRelics", linkedRelicCount);
        tag.putInt("LinkedTurrets", linkedTurretCount);

        ListTag rList = new ListTag();
        for (BlockPos p : linkedRelicPositions) {
            CompoundTag pt = new CompoundTag();
            pt.putLong("P", p.asLong());
            rList.add(pt);
        }
        tag.put("RelicPos", rList);

        ListTag tList = new ListTag();
        for (BlockPos p : linkedTurretPositions) {
            CompoundTag pt = new CompoundTag();
            pt.putLong("P", p.asLong());
            tList.add(pt);
        }
        tag.put("TurretPos", tList);

        tag.putBoolean("HasReconData", hasReconData);
        tag.putInt("ReconBiomass", reconBiomass);
        tag.putInt("ReconHordes", reconHordes);
        tag.putLong("ReconPoiPos", reconPoiPos.asLong());
        tag.putInt("ReconPoiTier", reconPoiTier);
        tag.putLong("LastReconGameTime", lastReconGameTime);
        tag.putInt("SupplyDropTicks", supplyDropTicks);
        tag.putInt("CodeCooldownTicks", codeCooldownTicks);
        tag.putInt("TriangulateTicks", triangulateTicks);
        if (triangulatePlayerUuid != null) tag.putUUID("TriangulatePlayer", triangulatePlayerUuid);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        ownerUuid = tag.hasUUID("Owner") ? tag.getUUID("Owner") : null;
        ownerName = tag.getString("OwnerName");
        active = tag.getBoolean("Active");
        corrupted = tag.getBoolean("Corrupted");
        energyStored = tag.contains("Energy") ? Mth.clamp(tag.getInt("Energy"), 0, MAX_MINI_ENERGY) : 20_000;
        miniShieldHp = tag.contains("MiniShieldHp") ? Mth.clamp(tag.getFloat("MiniShieldHp"), 0.0F, MAX_MINI_SHIELD_HP) : MAX_MINI_SHIELD_HP;
        miniShieldActive = tag.getBoolean("MiniShieldActive");
        linkedRelicCount = tag.getInt("LinkedRelics");
        linkedTurretCount = tag.getInt("LinkedTurrets");

        linkedRelicPositions.clear();
        ListTag rList = tag.getList("RelicPos", Tag.TAG_COMPOUND);
        for (int i = 0; i < rList.size(); i++) {
            linkedRelicPositions.add(BlockPos.of(rList.getCompound(i).getLong("P")));
        }
        linkedTurretPositions.clear();
        ListTag tList = tag.getList("TurretPos", Tag.TAG_COMPOUND);
        for (int i = 0; i < tList.size(); i++) {
            linkedTurretPositions.add(BlockPos.of(tList.getCompound(i).getLong("P")));
        }

        hasReconData = tag.getBoolean("HasReconData");
        reconBiomass = tag.getInt("ReconBiomass");
        reconHordes = tag.getInt("ReconHordes");
        reconPoiPos = tag.contains("ReconPoiPos") ? BlockPos.of(tag.getLong("ReconPoiPos")) : BlockPos.ZERO;
        reconPoiTier = tag.getInt("ReconPoiTier");
        lastReconGameTime = tag.getLong("LastReconGameTime");
        supplyDropTicks = tag.getInt("SupplyDropTicks");
        codeCooldownTicks = tag.getInt("CodeCooldownTicks");
        triangulateTicks = Math.max(0, tag.getInt("TriangulateTicks"));
        triangulatePlayerUuid = tag.hasUUID("TriangulatePlayer") ? tag.getUUID("TriangulatePlayer") : null;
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
        controllers.add(new AnimationController<>(this, "outpost_node_ctrl", 4, state -> {
            if (corrupted) {
                return state.setAndContinue(active ? CORRUPTED_ACTIVE_ANIM : CORRUPTED_IDLE_ANIM);
            }
            return state.setAndContinue(active ? ACTIVE_ANIM : IDLE_ANIM);
        }));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }
}
