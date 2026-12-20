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
            alertNearbyHostiles(sl, player, 32.0D);
            spawnDefenseWave(sl, player, 2 + sl.random.nextInt(2));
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
                for (ServerPlayer sp : sl.getEntitiesOfClass(ServerPlayer.class, new AABB(pos).inflate(16.0D))) {
                    sp.displayClientMessage(Component.literal("§e[Чёрный ящик] Расшифровка: §f" + sec + "с"), true);
                }
                if (box.extractionTicks == 140) {
                    ServerPlayer target = box.findExtractor(sl);
                    box.spawnDefenseWave(sl, target, 2);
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

    private void alertNearbyHostiles(ServerLevel sl, @Nullable ServerPlayer target, double radius) {
        if (target == null) return;
        for (Mob mob : sl.getEntitiesOfClass(Mob.class, new AABB(worldPosition).inflate(radius))) {
            if (mob instanceof Monster || ModIntegrations.isHostileThreat(mob)) {
                mob.setTarget(target);
                mob.getNavigation().moveTo(worldPosition.getX() + 0.5, worldPosition.getY(), worldPosition.getZ() + 0.5, 1.2D);
            }
        }
    }

    private void spawnDefenseWave(ServerLevel sl, @Nullable ServerPlayer target, int count) {
        double baseAngle = sl.random.nextDouble() * Math.PI * 2.0D;
        for (int i = 0; i < count; i++) {
            double angle = baseAngle + (i - (count - 1) * 0.5D) * 0.35D + (sl.random.nextDouble() - 0.5D) * 0.25D;
            double dist = 20.0D + sl.random.nextDouble() * 10.0D;
            int sx = (int) Math.round(worldPosition.getX() + Math.cos(angle) * dist);
            int sz = (int) Math.round(worldPosition.getZ() + Math.sin(angle) * dist);
            int sy = sl.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, sx, sz);
            BlockPos spawnPos = new BlockPos(sx, sy, sz);

            // Form a small Spore/mycelium mound at the emergence site with ground-break particles
            spawnEmergenceMound(sl, spawnPos);

            Mob mob = createThreatMob(sl);
            if (mob != null) {
                mob.moveTo(sx + 0.5, sy + 0.1, sz + 0.5, sl.random.nextFloat() * 360.0F, 0.0F);
                mob.finalizeSpawn(sl, sl.getCurrentDifficultyAt(mob.blockPosition()), MobSpawnType.EVENT, null);
                if (target != null) mob.setTarget(target);
                mob.getNavigation().moveTo(worldPosition.getX() + 0.5, worldPosition.getY(), worldPosition.getZ() + 0.5, 1.25D);
                sl.addFreshEntity(mob);
            }
        }
        if (count > 0) {
            for (ServerPlayer sp : sl.getEntitiesOfClass(ServerPlayer.class, new AABB(worldPosition).inflate(32.0D))) {
                sp.displayClientMessage(Component.literal("§c[Тревога] §eИз спорового бугра прорываются враги (" + count + ")!"), false);
            }
        }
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
    private static Mob createThreatMob(ServerLevel sl) {
        if (ModIntegrations.hasSpore() || ModIntegrations.hasHordes()) {
            List<EntityType<?>> candidates = new ArrayList<>();
            String[] preferred = {
                    "spore:inf_human", "spore:inf_villager", "spore:inf_wanderer",
                    "spore:knight", "spore:griefer", "spore:scamper",
                    "hordes:zombie_player", "hordes:husk_player", "hordes:drowned_player"
            };
            for (String id : preferred) {
                ResourceLocation rl = ResourceLocation.tryParse(id);
                if (rl != null && BuiltInRegistries.ENTITY_TYPE.containsKey(rl)) {
                    candidates.add(BuiltInRegistries.ENTITY_TYPE.get(rl));
                }
            }
            if (candidates.isEmpty()) {
                for (EntityType<?> type : BuiltInRegistries.ENTITY_TYPE) {
                    if (type.getCategory() != MobCategory.MONSTER) continue;
                    ResourceLocation key = BuiltInRegistries.ENTITY_TYPE.getKey(type);
                    String ns = key.getNamespace();
                    String path = key.getPath();
                    if ((ns.equals("spore") || ns.equals("sporewithin") || ns.equals("hordes") || ns.equals("thehordes"))
                            && !path.contains("nest") && !path.contains("mound") && !path.contains("organ")
                            && !path.contains("tumor") && !path.contains("proto") && !path.contains("calamity")
                            && !path.contains("sieger") && !path.contains("howitzer")) {
                        candidates.add(type);
                    }
                }
            }
            if (!candidates.isEmpty()) {
                EntityType<?> chosen = candidates.get(sl.random.nextInt(candidates.size()));
                if (chosen.create(sl) instanceof Mob m) {
                    return m;
                }
            }
        }
        float r = sl.random.nextFloat();
        if (r < 0.30F) return EntityType.SKELETON.create(sl);
        if (r < 0.55F) return EntityType.HUSK.create(sl);
        return EntityType.ZOMBIE.create(sl);
    }

    private void finishExtraction(ServerLevel sl) {
        extracting = false;
        decrypted = true;

        boolean anyLoot = false;
        for (int i = 0; i < salvageLoot.size(); i++) {
            ItemStack st = salvageLoot.get(i);
            if (!st.isEmpty()) {
                Containers.dropItemStack(sl, worldPosition.getX() + 0.5, worldPosition.getY() + 0.6, worldPosition.getZ() + 0.5, st.copy());
                salvageLoot.set(i, ItemStack.EMPTY);
                anyLoot = true;
            }
        }
        if (!anyLoot) {
            Containers.dropItemStack(sl, worldPosition.getX() + 0.5, worldPosition.getY() + 0.6, worldPosition.getZ() + 0.5,
                    new ItemStack(Items.IRON_INGOT, 4));
        }

        sl.playSound(null, worldPosition, SoundEvents.PLAYER_LEVELUP, SoundSource.BLOCKS, 0.95F, 1.2F);
        sl.playSound(null, worldPosition, SoundEvents.NOTE_BLOCK_CHIME.value(), SoundSource.BLOCKS, 1.0F, 1.5F);
        sl.sendParticles(ParticleTypes.TOTEM_OF_UNDYING,
                worldPosition.getX() + 0.5, worldPosition.getY() + 0.8, worldPosition.getZ() + 0.5,
                20, 0.4, 0.5, 0.4, 0.1);

        int nearbyThreats = sl.getEntitiesOfClass(Mob.class, new AABB(worldPosition).inflate(48.0D),
                m -> m.isAlive() && (m instanceof Monster || ModIntegrations.isHostileThreat(m))).size();
        for (ServerPlayer sp : sl.getEntitiesOfClass(ServerPlayer.class, new AABB(worldPosition).inflate(24.0D))) {
            sp.displayClientMessage(Component.literal(
                    "§a[Чёрный ящик] Расшифровка завершена! Груз извлечён. §bРазведка: §e" + nearbyThreats + " §7врагов в радиусе 48м."), false);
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
