package com.basenexus.block;

import com.basenexus.BaseNexusMod;
import com.basenexus.menu.PrototypeAssemblyMenu;
import com.basenexus.network.NexusPackets;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.energy.EnergyStorage;
import net.neoforged.neoforge.energy.IEnergyStorage;
import net.neoforged.neoforge.network.PacketDistributor;
import software.bernie.geckolib.animatable.GeoBlockEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

import javax.annotation.Nullable;
import java.util.List;
import java.util.UUID;

public class PrototypeAssemblyBenchBlockEntity extends BlockEntity implements GeoBlockEntity, MenuProvider {
    public static final int OVERHEAT_COOLDOWN_TICKS = 160; // 8 seconds
    private static final double CORE_LINK_RADIUS = 24.0D;

    private static final RawAnimation ANIM_IDLE = RawAnimation.begin().thenLoop("idle");

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private int overheatCooldownTicks = 0;

    private final EnergyStorage storage = new EnergyStorage(100_000, 5_000, 5_000) {
        @Override
        public int receiveEnergy(int maxReceive, boolean simulate) {
            int res = super.receiveEnergy(maxReceive, simulate);
            if (!simulate && res > 0) setChanged();
            return res;
        }

        @Override
        public int extractEnergy(int maxExtract, boolean simulate) {
            int res = super.extractEnergy(maxExtract, simulate);
            if (!simulate && res > 0) setChanged();
            return res;
        }
    };

    public final ContainerData dataAccess = new ContainerData() {
        @Override
        public int get(int index) {
            return switch (index) {
                case 0 -> overheatCooldownTicks;
                case 1 -> (level instanceof ServerLevel sl && findLinkedCore(sl) != null) ? 1 : 0;
                case 2 -> (level instanceof ServerLevel sl && !SupplyDepotBlockEntity.findDepotsNear(sl, worldPosition, 24.0D).isEmpty()) ? 1 : 0;
                default -> 0;
            };
        }

        @Override
        public void set(int index, int value) {
            if (index == 0) overheatCooldownTicks = value;
        }

        @Override
        public int getCount() {
            return 3;
        }
    };

    public PrototypeAssemblyBenchBlockEntity(BlockPos pos, BlockState state) {
        super(BaseNexusMod.PROTOTYPE_ASSEMBLY_BENCH_BE.get(), pos, state);
    }

    public IEnergyStorage getEnergyStorage() {
        return storage;
    }

    public int getOverheatCooldownTicks() {
        return overheatCooldownTicks;
    }

    @Nullable
    public BaseCoreBlockEntity findLinkedCore(ServerLevel sl) {
        return BaseCoreRegistry.findNearestCore(sl, worldPosition, CORE_LINK_RADIUS);
    }

    private UUID getMemoryCoreId(ServerLevel sl) {
        BaseCoreBlockEntity core = findLinkedCore(sl);
        return core != null ? core.getCoreId() : NexusAiMemoryData.STANDALONE_CORE_ID;
    }

    public int getTotalAvailableFe(ServerLevel sl) {
        int fe = storage.getEnergyStored();
        BaseCoreBlockEntity core = findLinkedCore(sl);
        if (core != null) {
            long sum = (long) fe + core.getEnergyStored();
            return (int) Math.min(Integer.MAX_VALUE, sum);
        }
        return fe;
    }

    private void consumeFe(ServerLevel sl, int amount) {
        int fromBench = Math.min(amount, storage.getEnergyStored());
        if (fromBench > 0) {
            storage.extractEnergy(fromBench, false);
            amount -= fromBench;
        }
        if (amount > 0) {
            BaseCoreBlockEntity core = findLinkedCore(sl);
            if (core != null) {
                core.drawEnergy(amount);
            }
        }
        setChanged();
    }

    public static void tickServer(Level level, BlockPos pos, BlockState state, PrototypeAssemblyBenchBlockEntity bench) {
        if (!(level instanceof ServerLevel sl)) return;
        if (bench.overheatCooldownTicks > 0) {
            int bonus = SporeVivariumBlockEntity.getBioDataBonusLevel(sl, pos, 24.0D);
            int step = bonus >= 2 ? 3 : (bonus == 1 ? 2 : 1);
            bench.overheatCooldownTicks = Math.max(0, bench.overheatCooldownTicks - step);
            if (bench.overheatCooldownTicks % 10 == 0) {
                double cx = pos.getX() + 0.5D;
                double cy = pos.getY() + 1.0D;
                double cz = pos.getZ() + 0.5D;
                sl.sendParticles(ParticleTypes.SMOKE, cx, cy, cz, 3, 0.25, 0.15, 0.25, 0.02);
                sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, cx, cy, cz, 2, 0.3, 0.2, 0.3, 0.05);
            }
            if (bench.overheatCooldownTicks == 0) {
                bench.setChanged();
            }
        }
    }

    public void onInteract(Player player) {
        if (!(level instanceof ServerLevel sl) || !(player instanceof ServerPlayer sp)) return;
        BaseCoreBlockEntity core = findLinkedCore(sl);
        if (core != null && !core.isOwnerOrAlly(sp.getUUID()) && !sp.isCreative()) {
            sp.displayClientMessage(Component.translatable("message.basenexus.no_core_access"), true);
            return;
        }
        sp.openMenu(this, buf -> buf.writeBlockPos(worldPosition));
        syncToPlayer(sp);
    }

    public void syncToPlayer(ServerPlayer sp) {
        if (!(level instanceof ServerLevel sl)) return;
        BaseCoreBlockEntity core = findLinkedCore(sl);
        UUID coreId = core != null ? core.getCoreId() : NexusAiMemoryData.STANDALONE_CORE_ID;
        List<String> unlocked = NexusAiMemoryData.get(sl).getUnlockedList(coreId);
        boolean depotLinked = !SupplyDepotBlockEntity.findDepotsNear(sl, worldPosition, 24.0D).isEmpty();
        PacketDistributor.sendToPlayer(sp, new NexusPackets.PrototypeSyncPayload(
                worldPosition,
                overheatCooldownTicks,
                getTotalAvailableFe(sl),
                core != null,
                depotLinked,
                unlocked
        ));
    }

    public void handleCraft(ServerPlayer sp, String recipeId, boolean autoCraft, boolean minigamePassed) {
        if (!(level instanceof ServerLevel sl)) return;
        BaseCoreBlockEntity core = findLinkedCore(sl);
        if (core != null && !core.isOwnerOrAlly(sp.getUUID()) && !sp.isCreative()) {
            sp.displayClientMessage(Component.translatable("message.basenexus.no_core_access"), true);
            return;
        }
        if (overheatCooldownTicks > 0) {
            sp.displayClientMessage(Component.translatable("message.basenexus.bench.overheated", (overheatCooldownTicks + 19) / 20), true);
            syncToPlayer(sp);
            return;
        }
        PrototypeRecipes.PrototypeRecipe recipe = PrototypeRecipes.get(recipeId);
        if (recipe == null) return;

        UUID coreId = getMemoryCoreId(sl);
        NexusAiMemoryData memory = NexusAiMemoryData.get(sl);
        boolean unlocked = memory.isUnlocked(coreId, recipeId);

        if (autoCraft) {
            if (!unlocked && !sp.isCreative()) {
                sp.displayClientMessage(Component.translatable("message.basenexus.bench.not_unlocked"), true);
                syncToPlayer(sp);
                return;
            }
        } else if (!minigamePassed) {
            return;
        }

        if (!sp.isCreative()) {
            if (getTotalAvailableFe(sl) < recipe.feCost()) {
                sp.displayClientMessage(Component.translatable("message.basenexus.bench.no_fe", recipe.feCost()), true);
                syncToPlayer(sp);
                return;
            }
            if (!PrototypeRecipes.hasAllIngredients(sl, worldPosition, sp, recipe)) {
                sp.displayClientMessage(Component.translatable("message.basenexus.bench.missing_ingredients"), true);
                syncToPlayer(sp);
                return;
            }
            int bioBonus = SporeVivariumBlockEntity.getBioDataBonusLevel(sl, worldPosition, 24.0D);
            int effectiveFeCost = bioBonus >= 2 ? Math.round(recipe.feCost() * 0.75F)
                    : (bioBonus == 1 ? Math.round(recipe.feCost() * 0.85F) : recipe.feCost());
            consumeFe(sl, effectiveFeCost);
            PrototypeRecipes.consumeIngredients(sl, worldPosition, sp, recipe);
        }

        if (!unlocked) {
            memory.unlock(coreId, recipeId);
            sp.displayClientMessage(Component.translatable("message.basenexus.bench.ai_unlocked", recipe.createResult().getHoverName()), false);
        }

        sp.getInventory().placeItemBackInInventory(recipe.createResult());
        double cx = worldPosition.getX() + 0.5D;
        double cy = worldPosition.getY() + 1.1D;
        double cz = worldPosition.getZ() + 0.5D;
        sl.sendParticles(ParticleTypes.END_ROD, cx, cy, cz, 14, 0.3, 0.25, 0.3, 0.04);
        sl.sendParticles(ParticleTypes.HAPPY_VILLAGER, cx, cy, cz, 8, 0.3, 0.2, 0.3, 0.05);
        sl.playSound(null, worldPosition, SoundEvents.ANVIL_USE, SoundSource.BLOCKS, 0.8F, 1.35F);
        setChanged();
        syncToPlayer(sp);
    }

    public void handleMinigameFail(ServerPlayer sp) {
        if (!(level instanceof ServerLevel sl)) return;
        BaseCoreBlockEntity core = findLinkedCore(sl);
        if (core != null && !core.isOwnerOrAlly(sp.getUUID()) && !sp.isCreative()) {
            return;
        }
        // Failure does NOT destroy rare ingredients: only drains ~12% FE from connected Core/buffer + 8s cooldown + sparks
        if (storage.getEnergyStored() > 0) {
            int benchDrain = Math.max(1, Math.round(storage.getEnergyStored() * 0.12F));
            storage.extractEnergy(benchDrain, false);
        }
        if (core != null && core.getEnergyStored() > 0) {
            int coreDrain = Math.max(1, Math.round(core.getEnergyStored() * 0.12F));
            core.drawEnergy(coreDrain);
        }
        overheatCooldownTicks = OVERHEAT_COOLDOWN_TICKS;

        double cx = worldPosition.getX() + 0.5D;
        double cy = worldPosition.getY() + 1.0D;
        double cz = worldPosition.getZ() + 0.5D;
        sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, cx, cy, cz, 28, 0.45, 0.35, 0.45, 0.15);
        sl.sendParticles(ParticleTypes.LARGE_SMOKE, cx, cy, cz, 10, 0.3, 0.25, 0.3, 0.03);
        sl.playSound(null, worldPosition, SoundEvents.BEACON_DEACTIVATE, SoundSource.BLOCKS, 1.0F, 0.65F);
        sp.displayClientMessage(Component.translatable("message.basenexus.bench.fail_overheat"), true);
        setChanged();
        syncToPlayer(sp);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putInt("Energy", storage.getEnergyStored());
        tag.putInt("OverheatCooldown", overheatCooldownTicks);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        int e = tag.getInt("Energy");
        if (e > 0) {
            // Restore full stored FE without TRANSFER_RATE clamping
            while (storage.getEnergyStored() < Math.min(e, storage.getMaxEnergyStored())) {
                int added = storage.receiveEnergy(e - storage.getEnergyStored(), false);
                if (added <= 0) break;
            }
        }
        overheatCooldownTicks = tag.getInt("OverheatCooldown");
    }

    @Override
    public Component getDisplayName() {
        return Component.translatable("container.basenexus.prototype_assembly_bench");
    }

    @Nullable
    @Override
    public AbstractContainerMenu createMenu(int id, Inventory inv, Player player) {
        return new PrototypeAssemblyMenu(id, inv, this);
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "main", 5, state -> state.setAndContinue(ANIM_IDLE)));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }
}
