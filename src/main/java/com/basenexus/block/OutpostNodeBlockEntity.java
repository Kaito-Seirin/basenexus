package com.basenexus.block;

import com.basenexus.BaseNexusMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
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
import software.bernie.geckolib.animatable.GeoBlockEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

import javax.annotation.Nullable;
import java.util.List;
import java.util.UUID;

/**
 * Outpost Node (non-upgradeable relay/outpost):
 * - Capturable/claimable by players.
 * - Connects with Scout Drones (NexusDroneEntity in SCOUT mode) to survey Spore biomass, Hordes, and POIs.
 * - 2+ active Outpost Nodes + Scout Recon data triangulate & synthesize liquidation_code + report Infected Core coords/tier.
 * - Once per in-game day (24000 ticks), intercepts a dead transponder and drops an orbital_supply_pod nearby.
 */
public class OutpostNodeBlockEntity extends BlockEntity implements GeoBlockEntity {
    public static final int ORBITAL_DROP_INTERVAL_TICKS = 24000;
    public static final int CODE_SYNTHESIS_COOLDOWN_TICKS = 6000;

    private static final RawAnimation IDLE_ANIM = RawAnimation.begin().thenLoop("animation.outpost_node.idle");
    private static final RawAnimation ACTIVE_ANIM = RawAnimation.begin().thenLoop("animation.outpost_node.active");

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    @Nullable
    private UUID ownerUuid;
    private String ownerName = "";
    private boolean active = false;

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

    public boolean isActive() {
        return active && ownerUuid != null;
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

    public static void tickServer(Level level, BlockPos pos, BlockState state, OutpostNodeBlockEntity node) {
        if (!(level instanceof ServerLevel sl)) return;
        node.tickCounter++;

        if (node.codeCooldownTicks > 0) {
            node.codeCooldownTicks--;
        }

        if (!node.isActive()) return;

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
    }

    public void onPlayerInteract(Player player) {
        if (!(level instanceof ServerLevel sl)) return;

        if (!isActive() || (ownerUuid != null && !ownerUuid.equals(player.getUUID()) && player.isShiftKeyDown())) {
            this.ownerUuid = player.getUUID();
            this.ownerName = player.getGameProfile().getName();
            this.active = true;
            // First drop ready ~60s after claiming, then once every 24000 ticks
            if (this.supplyDropTicks == 0) {
                this.supplyDropTicks = ORBITAL_DROP_INTERVAL_TICKS - 1200;
            }
            setChanged();
            sl.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
            sl.playSound(null, worldPosition, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 1.0F, 1.3F);
            sl.sendParticles(ParticleTypes.ELECTRIC_SPARK,
                    worldPosition.getX() + 0.5D, worldPosition.getY() + 1.2D, worldPosition.getZ() + 0.5D,
                    18, 0.4D, 0.5D, 0.4D, 0.05D);
            player.displayClientMessage(Component.literal("§b[Аванпост]: §aУзел захвачен и активирован! Подключите Дрона-разведчика."), true);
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
            String poiText = bestPoi.equals(BlockPos.ZERO)
                    ? "Заражённое Ядро не обнаружено в радиусе 512м"
                    : "Заражённое Ядро T" + Math.max(1, bestTier) + " @ [" + bestPoi.getX() + ", " + bestPoi.getY() + ", " + bestPoi.getZ() + "]";
            player.sendSystemMessage(Component.literal("§b[Триангуляция аванпоста]: §fУзлов: §a" + activeCount
                    + " §7| §fБиомасса: §c" + bestBiomass + " §7| §fОрды: §6" + bestHordes + " §7| §d" + poiText));

            if (triangulateTicks > 0) {
                player.displayClientMessage(Component.literal("§b[Триангуляция]: §eСинтез кода ликвидации..."), true);
            } else if (codeCooldownTicks <= 0) {
                triangulateTicks = 40;
                triangulatePlayerUuid = player.getUUID();
                setChanged();
                sl.playSound(null, worldPosition, SoundEvents.BEACON_AMBIENT, SoundSource.BLOCKS, 1.0F, 1.2F);
                player.displayClientMessage(Component.literal("§b[Триангуляция]: §eЗапущена синхронизация узлов..."), true);
            } else {
                int sec = Math.max(1, codeCooldownTicks / 20);
                player.displayClientMessage(Component.literal("§e[Триангуляция]: §7Повторный синтез кода через " + sec + "с."), true);
            }
        } else {
            if (activeCount == 1) {
                if (!bestPoi.equals(BlockPos.ZERO)) {
                    double dx = bestPoi.getX() - worldPosition.getX();
                    double dz = bestPoi.getZ() - worldPosition.getZ();
                    double deg = Math.toDegrees(Math.atan2(dx, -dz));
                    if (deg < 0.0D) deg += 360.0D;
                    String[] dirs = {"С", "СВ", "В", "ЮВ", "Ю", "ЮЗ", "З", "СЗ"};
                    String dirLabel = dirs[((int) Math.round(deg / 45.0D)) & 7];
                    int approxDist = Math.max(25, ((int) Math.round(Math.sqrt(dx * dx + dz * dz) / 25.0D)) * 25);
                    player.sendSystemMessage(Component.literal("§b[Пеленг аванпоста (1/2)]: §7Слабый сигнал Заражённого Ядра: §e"
                            + dirLabel + " (" + Math.round(deg) + "°)§7, дистанция ~§f" + approxDist + "м§7. Нужен 2-й узел для триангуляции."));
                } else {
                    player.sendSystemMessage(Component.literal("§b[Пеленг аванпоста (1/2)]: §7Сигнал Заражённого Ядра не зафиксирован в радиусе 512м."));
                }
            }
            int dropRemSec = Math.max(0, (ORBITAL_DROP_INTERVAL_TICKS - supplyDropTicks) / 20);
            player.displayClientMessage(Component.literal(
                    "§b[Аванпост]: §fАктивных узлов: §e" + activeCount + "/2 §7| Разведка: "
                            + (anyRecon ? "§aОК" : "§cНет данных Дрона-разведчика")
                            + " §7| Сброс капсулы: §b" + dropRemSec + "с"), true);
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
            target.displayClientMessage(Component.literal("§a[Триангуляция завершена]: §fСинтезирован §dКод ликвидации§f!"), true);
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
                        sp.displayClientMessage(Component.literal(
                                "§b[Перехват транспондера]: §aОрбитальная капсула снабжения сброшена у ["
                                        + dropPos.getX() + ", " + dropPos.getY() + ", " + dropPos.getZ() + "]!"), false);
                    }
                }
                return;
            }
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (ownerUuid != null) tag.putUUID("Owner", ownerUuid);
        tag.putString("OwnerName", ownerName);
        tag.putBoolean("Active", active);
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
        controllers.add(new AnimationController<>(this, "outpost_node_ctrl", 4, state ->
                state.setAndContinue(active ? ACTIVE_ANIM : IDLE_ANIM)));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }
}
