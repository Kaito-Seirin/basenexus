package com.basenexus.block;

import com.basenexus.BaseNexusMod;
import com.basenexus.compat.ModIntegrations;
import com.basenexus.entity.NexusDroneEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.NonNullList;
import net.minecraft.core.particles.BlockParticleOption;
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
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.Containers;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import software.bernie.geckolib.animatable.GeoBlockEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Чёрный ящик сбитого дрона.
 * Излучает маячок-пинг, при активации запускает 15-секундный таймер расшифровки
 * с атакой волны врагов, после чего выдаёт груз и разведданные.
 */
public class DroneBlackBoxBlockEntity extends BlockEntity implements GeoBlockEntity {
    public static final int EXTRACTION_DURATION = 300; // 15 seconds
    private static final double PATROL_MIN_DIST = 14.0D;
    private static final double PATROL_MAX_DIST = 22.0D;
    private static final double MIN_PLAYER_CLEARANCE_SQ = 10.0D * 10.0D;
    private static final RawAnimation ANIM_IDLE = RawAnimation.begin().thenLoop("animation.drone_black_box.idle");
    private static final RawAnimation ANIM_EXTRACT = RawAnimation.begin().thenLoop("animation.drone_black_box.extract");

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private final NonNullList<ItemStack> salvageLoot = NonNullList.withSize(6, ItemStack.EMPTY);

    private boolean extracting = false;
    private int extractionTicks = 0;
    private boolean decrypted = false;
    @Nullable
    private UUID extractorUuid;

    public DroneBlackBoxBlockEntity(BlockPos pos, BlockState state) {
        super(BaseNexusMod.DRONE_BLACK_BOX_BE.get(), pos, state);
    }

    public boolean isExtracting() {
        return extracting;
    }

    public void populateDefaultLoot(NexusDroneEntity.Role role, RandomSource rng) {
        salvageLoot.clear();
        salvageLoot.set(0, switch (role) {
            case BUILDER -> new ItemStack(BaseNexusMod.DRONE_CORE_BUILDER.get());
            case LOGISTICS -> new ItemStack(BaseNexusMod.DRONE_CORE_LOGISTICS.get());
            case EVACUATOR -> new ItemStack(BaseNexusMod.DRONE_CORE_EVACUATOR.get());
            case SCOUT -> new ItemStack(BaseNexusMod.DRONE_CORE_SCOUT.get());
        });
        salvageLoot.set(1, new ItemStack(Items.IRON_INGOT, 3 + rng.nextInt(5)));
        salvageLoot.set(2, new ItemStack(Items.REDSTONE, 4 + rng.nextInt(6)));
        salvageLoot.set(3, new ItemStack(Items.COPPER_INGOT, 2 + rng.nextInt(4)));
        if (rng.nextFloat() < 0.65F) {
            salvageLoot.set(4, new ItemStack(BaseNexusMod.LORE_DATA_PAD.get()));
        } else {
            salvageLoot.set(4, new ItemStack(Items.ENDER_PEARL, 1 + rng.nextInt(2)));
        }
        if (rng.nextFloat() < 0.35F) {
            salvageLoot.set(5, new ItemStack(Items.DIAMOND, 1 + rng.nextInt(2)));
        }
        setChanged();
    }

    public void startExtraction(ServerPlayer player) {
        if (decrypted) {
            player.displayClientMessage(Component.literal("§7[Чёрный ящик] Данные уже извлечены."), true);
            return;
        }
        if (extracting) {
            int sec = (extractionTicks + 19) / 20;
            player.displayClientMessage(Component.literal("§e[Чёрный ящик] Расшифровка в процессе: §f" + sec + "с"), true);
            return;
        }
        extracting = true;
        extractionTicks = EXTRACTION_DURATION;
        extractorUuid = player.getUUID();
        markDirtyAndSync();

        if (level instanceof ServerLevel sl) {
            sl.playSound(null, worldPosition, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 1.0F, 1.25F);
            emitDistressFlare(sl, true);
            int alerted = alertNearbyHostiles(sl, player, 32.0D);
            int threatTier = computeThreatTier(sl);
            if (threatTier == 0) {
                player.displayClientMessage(Component.literal(
                        "§a[Чёрный ящик] §7Дневное окно безопасно: паразитическая активность поблизости отсутствует. Сигнал привлёк только ближайших врагов (§f" + alerted + "§7)."), false);
            } else {
                String extra = alerted > 0 ? " (§f+" + alerted + " §eпоблизости)" : "";
                player.displayClientMessage(Component.literal(
                        "§c[Сигнал бедствия] §eУровень угрозы §fT" + threatTier + "§e: шум и дымовая ракета привлекли врагов" + extra + " — обороняйте периметр!"), false);
                int initialCount = threatTier == 1 ? 1 : (threatTier == 2 ? 2 : (2 + sl.random.nextInt(2)));
                spawnDefenseWave(sl, player, initialCount, threatTier);
            }
        }
        player.displayClientMessage(Component.literal("§6[Чёрный ящик] §eЗапущена расшифровка (15с)! Защищайте точку!"), true);
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, DroneBlackBoxBlockEntity box) {
        if (!(level instanceof ServerLevel sl)) return;

        if (!box.extracting && !box.decrypted) {
            if (sl.getGameTime() % 30L == 0L) {
                sl.sendParticles(ParticleTypes.END_ROD,
                        pos.getX() + 0.5, pos.getY() + 0.65, pos.getZ() + 0.5,
                        3, 0.15, 0.9, 0.15, 0.02);
                sl.sendParticles(ParticleTypes.ELECTRIC_SPARK,
                        pos.getX() + 0.5, pos.getY() + 0.4, pos.getZ() + 0.5,
                        2, 0.2, 0.15, 0.2, 0.02);
                if (sl.getGameTime() % 60L == 0L) {
                    sl.playSound(null, pos, SoundEvents.NOTE_BLOCK_CHIME.value(), SoundSource.BLOCKS, 0.6F, 1.65F);
                }
            }
            return;
        }

        if (box.extracting) {
            box.extractionTicks--;
            if (box.extractionTicks % 5 == 0) {
                sl.sendParticles(ParticleTypes.ELECTRIC_SPARK,
                        pos.getX() + 0.5, pos.getY() + 0.55, pos.getZ() + 0.5,
                        4, 0.25, 0.25, 0.25, 0.04);
            }
            if (box.extractionTicks % 20 == 0 && box.extractionTicks > 0) {
                int sec = (box.extractionTicks + 19) / 20;
                float pitch = 0.85F + (1.0F - (box.extractionTicks / (float) EXTRACTION_DURATION)) * 0.75F;
                sl.playSound(null, pos, SoundEvents.NOTE_BLOCK_BIT.value(), SoundSource.BLOCKS, 0.75F, pitch);
                box.emitDistressFlare(sl, false);
                if (box.extractionTicks % 60 == 0) {
                    sl.playSound(null, pos, SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.BLOCKS, 0.7F, 1.75F);
                }
                for (ServerPlayer sp : sl.getEntitiesOfClass(ServerPlayer.class, new AABB(pos).inflate(16.0D))) {
                    sp.displayClientMessage(Component.literal("§e[Чёрный ящик] Расшифровка: §f" + sec + "с"), true);
                }
                if (box.extractionTicks == 140) {
                    int threatTier = box.computeThreatTier(sl);
                    if (threatTier >= 2) {
                        ServerPlayer target = box.findExtractor(sl);
                        box.spawnDefenseWave(sl, target, threatTier >= 3 ? 2 : 1, threatTier);
                    }
                }
            }
            if (box.extractionTicks <= 0) {
                box.finishExtraction(sl);
            }
        }
    }

    @Nullable
    private ServerPlayer findExtractor(ServerLevel sl) {
        if (extractorUuid != null && sl.getPlayerByUUID(extractorUuid) instanceof ServerPlayer sp) {
            return sp;
        }
        List<ServerPlayer> near = sl.getEntitiesOfClass(ServerPlayer.class, new AABB(worldPosition).inflate(24.0D));
        return near.isEmpty() ? null : near.get(0);
    }

    private void emitDistressFlare(ServerLevel sl, boolean initialBurst) {
        double cx = worldPosition.getX() + 0.5;
        double cy = worldPosition.getY() + 0.75;
        double cz = worldPosition.getZ() + 0.5;
        if (initialBurst) {
            sl.playSound(null, worldPosition, SoundEvents.NOTE_BLOCK_PLING.value(), SoundSource.BLOCKS, 1.3F, 1.8F);
            sl.playSound(null, worldPosition, SoundEvents.FIREWORK_ROCKET_LAUNCH, SoundSource.BLOCKS, 0.9F, 1.35F);
            sl.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, cx, cy + 0.4, cz, 12, 0.2, 0.8, 0.2, 0.04);
            sl.sendParticles(ParticleTypes.LARGE_SMOKE, cx, cy + 0.2, cz, 10, 0.25, 0.5, 0.25, 0.03);
            sl.sendParticles(ParticleTypes.FLAME, cx, cy + 0.15, cz, 8, 0.15, 0.35, 0.15, 0.03);
        } else {
            sl.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, cx, cy + 0.35, cz, 2, 0.1, 0.25, 0.1, 0.03);
            sl.sendParticles(ParticleTypes.FLAME, cx, cy + 0.1, cz, 1, 0.08, 0.1, 0.08, 0.01);
        }
    }

    private int alertNearbyHostiles(ServerLevel sl, @Nullable ServerPlayer target, double radius) {
        if (target == null) return 0;
        int alerted = 0;
        for (Mob mob : sl.getEntitiesOfClass(Mob.class, new AABB(worldPosition).inflate(radius))) {
            if (mob instanceof Monster || ModIntegrations.isHostileThreat(mob)) {
                mob.setTarget(target);
                mob.getNavigation().moveTo(worldPosition.getX() + 0.5, worldPosition.getY(), worldPosition.getZ() + 0.5, 1.2D);
                alerted++;
            }
        }
        return alerted;
    }

    private int computeThreatTier(ServerLevel sl) {
        long day = sl.getDayTime() / 24000L;
        boolean isDay = sl.isDay();
        boolean hasInfectedCore = InfectedCoreRegistry.findNearestInfectedCore(sl, worldPosition, 160.0D) != null;
        int nearbySporeMobs = 0;
        if (ModIntegrations.hasSpore()) {
            for (Mob mob : sl.getEntitiesOfClass(Mob.class, new AABB(worldPosition).inflate(64.0D))) {
                ResourceLocation key = BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType());
                String ns = key.getNamespace();
                if (ns.equals("spore") || ns.equals("sporewithin")) {
                    nearbySporeMobs++;
                    if (nearbySporeMobs >= 4) break;
                }
            }
        }
        if (hasInfectedCore || nearbySporeMobs >= 4 || (ModIntegrations.hasSpore() && day >= 7L)) {
            return 3; // Late game / active hive
        }
        if (nearbySporeMobs > 0 || (day >= 3L && !isDay) || day >= 5L) {
            return 2; // Mid game / early Spore activity
        }
        if (day < 2L && isDay && nearbySporeMobs == 0) {
            return 0; // Fresh world safe daylight extraction
        }
        return 1; // Early game night / low vanilla threat
    }

    private void spawnDefenseWave(ServerLevel sl, @Nullable ServerPlayer target, int count, int threatTier) {
        if (threatTier <= 0 || count <= 0) return;
        double baseAngle = sl.random.nextDouble() * Math.PI * 2.0D;
        int spawned = 0;
        for (int i = 0; i < count; i++) {
            BlockPos spawnPos = findSafePerimeterSpawn(sl, target, baseAngle + (i - (count - 1) * 0.5D) * 0.35D);
            if (spawnPos == null) continue;

            // Form a small Spore/mycelium mound at emergence site only when parasitic threat exists
            if (threatTier >= 2) {
                spawnEmergenceMound(sl, spawnPos);
            } else {
                sl.sendParticles(ParticleTypes.SMOKE, spawnPos.getX() + 0.5, spawnPos.getY() + 0.4, spawnPos.getZ() + 0.5,
                        10, 0.3, 0.3, 0.3, 0.03);
            }

            Mob mob = createThreatMob(sl, threatTier);
            if (mob != null) {
                mob.moveTo(spawnPos.getX() + 0.5, spawnPos.getY() + 0.1, spawnPos.getZ() + 0.5, sl.random.nextFloat() * 360.0F, 0.0F);
                mob.finalizeSpawn(sl, sl.getCurrentDifficultyAt(mob.blockPosition()), MobSpawnType.EVENT, null);
                if (target != null) mob.setTarget(target);
                mob.getNavigation().moveTo(worldPosition.getX() + 0.5, worldPosition.getY(), worldPosition.getZ() + 0.5, 1.25D);
                if (sl.addFreshEntity(mob)) {
                    spawned++;
                }
            }
        }
        if (spawned > 0) {
            String src = threatTier >= 2 ? "Из спорового бугра по периметру" : "Из тени по периметру";
            for (ServerPlayer sp : sl.getEntitiesOfClass(ServerPlayer.class, new AABB(worldPosition).inflate(32.0D))) {
                sp.displayClientMessage(Component.literal("§c[Тревога] §e" + src + " приближаются враги (" + spawned + ")!"), false);
            }
        }
    }

    @Nullable
    private BlockPos findSafePerimeterSpawn(ServerLevel sl, @Nullable ServerPlayer target, double preferredAngle) {
        BlockPos fallback = null;
        for (int attempt = 0; attempt < 6; attempt++) {
            double angle = preferredAngle + (attempt == 0 ? 0.0D : (sl.random.nextDouble() - 0.5D) * Math.PI);
            double dist = PATROL_MIN_DIST + sl.random.nextDouble() * (PATROL_MAX_DIST - PATROL_MIN_DIST);
            int sx = (int) Math.round(worldPosition.getX() + Math.cos(angle) * dist);
            int sz = (int) Math.round(worldPosition.getZ() + Math.sin(angle) * dist);
            BlockPos probe = new BlockPos(sx, worldPosition.getY(), sz);
            if (!sl.isLoaded(probe)) continue;

            int sy = sl.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, sx, sz);
            BlockPos candidate = new BlockPos(sx, sy, sz);
            if (sl.isOutsideBuildHeight(candidate)) continue;

            if (target != null) {
                double dx = (sx + 0.5) - target.getX();
                double dz = (sz + 0.5) - target.getZ();
                if (dx * dx + dz * dz < MIN_PLAYER_CLEARANCE_SQ) {
                    if (fallback == null) fallback = candidate;
                    continue;
                }
            }
            return candidate;
        }
        return fallback;
    }

    private static void spawnEmergenceMound(ServerLevel sl, BlockPos spawnPos) {
        BlockState mycelium = Blocks.MYCELIUM.defaultBlockState();
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (Math.abs(dx) + Math.abs(dz) > 1 && sl.random.nextFloat() < 0.5F) continue;
                BlockPos ground = spawnPos.offset(dx, -1, dz);
                if (!sl.isLoaded(ground) || sl.getBlockEntity(ground) != null) continue;
                BlockState gs = sl.getBlockState(ground);
                if (gs.is(Blocks.GRASS_BLOCK) || gs.is(Blocks.DIRT) || gs.is(Blocks.COARSE_DIRT)
                        || gs.is(Blocks.PODZOL) || gs.is(Blocks.SAND) || gs.is(Blocks.STONE)) {
                    sl.setBlock(ground, mycelium, Block.UPDATE_ALL);
                }
            }
        }
        sl.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, mycelium),
                spawnPos.getX() + 0.5, spawnPos.getY() + 0.2, spawnPos.getZ() + 0.5,
                18, 0.45, 0.25, 0.45, 0.08);
        sl.sendParticles(ParticleTypes.SPORE_BLOSSOM_AIR,
                spawnPos.getX() + 0.5, spawnPos.getY() + 0.5, spawnPos.getZ() + 0.5,
                10, 0.4, 0.4, 0.4, 0.02);
        sl.playSound(null, spawnPos, SoundEvents.GRAVEL_BREAK, SoundSource.BLOCKS, 0.85F, 0.75F);
    }

    @Nullable
    private static Mob createThreatMob(ServerLevel sl, int threatTier) {
        // NEVER spawn hordes:zombie_player / husk_player / drowned_player — Atlas-Lib 1.1.14
        // crashes offline clients with NPE in PlayerTextureRenderer.getSkinType().
        if (threatTier >= 2 && ModIntegrations.hasSpore()) {
            List<EntityType<?>> candidates = new ArrayList<>();
            String[] basicSpore = {
                    "spore:inf_human", "spore:inf_villager", "spore:inf_wanderer"
            };
            String[] evolvedSpore = {
                    "spore:knight", "spore:griefer", "spore:scamper"
            };
            for (String id : basicSpore) {
                ResourceLocation rl = ResourceLocation.tryParse(id);
                if (rl != null && BuiltInRegistries.ENTITY_TYPE.containsKey(rl)) {
                    candidates.add(BuiltInRegistries.ENTITY_TYPE.get(rl));
                }
            }
            if (threatTier >= 3) {
                for (String id : evolvedSpore) {
                    ResourceLocation rl = ResourceLocation.tryParse(id);
                    if (rl != null && BuiltInRegistries.ENTITY_TYPE.containsKey(rl)) {
                        candidates.add(BuiltInRegistries.ENTITY_TYPE.get(rl));
                    }
                }
            }
            if (candidates.isEmpty()) {
                for (EntityType<?> type : BuiltInRegistries.ENTITY_TYPE) {
                    if (type.getCategory() != MobCategory.MONSTER) continue;
                    ResourceLocation key = BuiltInRegistries.ENTITY_TYPE.getKey(type);
                    String ns = key.getNamespace();
                    String path = key.getPath();
                    if ((ns.equals("spore") || ns.equals("sporewithin"))
                            && !path.contains("player") && !path.contains("nest") && !path.contains("mound")
                            && !path.contains("organ") && !path.contains("tumor") && !path.contains("proto")
                            && !path.contains("calamity") && !path.contains("sieger") && !path.contains("howitzer")) {
                        candidates.add(type);
                    }
                }
            }
            if (!candidates.isEmpty() && (threatTier >= 3 || sl.random.nextFloat() < 0.55F)) {
                EntityType<?> chosen = candidates.get(sl.random.nextInt(candidates.size()));
                if (chosen.create(sl) instanceof Mob m) {
                    return m;
                }
            }
        }
        float r = sl.random.nextFloat();
        if (threatTier == 1) {
            return r < 0.25F ? EntityType.HUSK.create(sl) : EntityType.ZOMBIE.create(sl);
        }
        if (r < 0.30F) return EntityType.SKELETON.create(sl);
        if (r < 0.55F) return EntityType.HUSK.create(sl);
        return EntityType.ZOMBIE.create(sl);
    }

    private void finishExtraction(ServerLevel sl) {
        extracting = false;
        decrypted = true;

        boolean anyLoot = false;
        boolean hasBonusRare = false;
        for (int i = 0; i < salvageLoot.size(); i++) {
            ItemStack st = salvageLoot.get(i);
            if (!st.isEmpty()) {
                if (st.is(BaseNexusMod.PDA_BLUEPRINT.get())
                        || st.is(BaseNexusMod.CORE_REPAIR_KIT.get())
                        || st.is(BaseNexusMod.EMERGENCY_SPARK_CAPACITOR.get())) {
                    hasBonusRare = true;
                }
                Containers.dropItemStack(sl, worldPosition.getX() + 0.5, worldPosition.getY() + 0.6, worldPosition.getZ() + 0.5, st.copy());
                salvageLoot.set(i, ItemStack.EMPTY);
                anyLoot = true;
            }
        }
        if (!anyLoot) {
            Containers.dropItemStack(sl, worldPosition.getX() + 0.5, worldPosition.getY() + 0.6, worldPosition.getZ() + 0.5,
                    new ItemStack(Items.IRON_INGOT, 4));
        }
        ItemStack bonusDrop = ItemStack.EMPTY;
        if (!hasBonusRare) {
            float roll = sl.random.nextFloat();
            if (roll < 0.40F) {
                bonusDrop = new ItemStack(BaseNexusMod.CORE_REPAIR_KIT.get());
            } else if (roll < 0.75F) {
                bonusDrop = new ItemStack(BaseNexusMod.PDA_BLUEPRINT.get());
            } else {
                bonusDrop = new ItemStack(BaseNexusMod.EMERGENCY_SPARK_CAPACITOR.get());
            }
            Containers.dropItemStack(sl, worldPosition.getX() + 0.5, worldPosition.getY() + 0.6, worldPosition.getZ() + 0.5, bonusDrop);
        }

        sl.playSound(null, worldPosition, SoundEvents.PLAYER_LEVELUP, SoundSource.BLOCKS, 0.95F, 1.2F);
        sl.playSound(null, worldPosition, SoundEvents.NOTE_BLOCK_CHIME.value(), SoundSource.BLOCKS, 1.0F, 1.5F);
        sl.sendParticles(ParticleTypes.TOTEM_OF_UNDYING,
                worldPosition.getX() + 0.5, worldPosition.getY() + 0.8, worldPosition.getZ() + 0.5,
                20, 0.4, 0.5, 0.4, 0.1);

        int nearbyThreats = sl.getEntitiesOfClass(Mob.class, new AABB(worldPosition).inflate(48.0D),
                m -> m.isAlive() && (m instanceof Monster || ModIntegrations.isHostileThreat(m))).size();
        Component doneMsg = Component.literal("§a[Чёрный ящик] Расшифровка завершена! Груз извлечён.");
        if (!bonusDrop.isEmpty()) {
            doneMsg = doneMsg.copy()
                    .append(Component.literal(" §6Бонус: §e"))
                    .append(bonusDrop.getHoverName())
                    .append(Component.literal("§7."));
        }
        doneMsg = doneMsg.copy().append(Component.literal(" §bРазведка: §e" + nearbyThreats + " §7врагов в радиусе 48м."));
        for (ServerPlayer sp : sl.getEntitiesOfClass(ServerPlayer.class, new AABB(worldPosition).inflate(24.0D))) {
            sp.displayClientMessage(doneMsg, false);
        }
        sl.removeBlock(worldPosition, false);
    }

    private void markDirtyAndSync() {
        setChanged();
        if (level instanceof ServerLevel sl) {
            sl.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putBoolean("Extracting", extracting);
        tag.putInt("ExtractionTicks", extractionTicks);
        tag.putBoolean("Decrypted", decrypted);
        if (extractorUuid != null) tag.putUUID("Extractor", extractorUuid);
        ContainerHelper.saveAllItems(tag, salvageLoot, registries);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        extracting = tag.getBoolean("Extracting");
        extractionTicks = tag.getInt("ExtractionTicks");
        decrypted = tag.getBoolean("Decrypted");
        extractorUuid = tag.hasUUID("Extractor") ? tag.getUUID("Extractor") : null;
        salvageLoot.clear();
        ContainerHelper.loadAllItems(tag, salvageLoot, registries);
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
        controllers.add(new AnimationController<>(this, "black_box_ctrl", 4, state ->
                state.setAndContinue(extracting ? ANIM_EXTRACT : ANIM_IDLE)));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }
}
