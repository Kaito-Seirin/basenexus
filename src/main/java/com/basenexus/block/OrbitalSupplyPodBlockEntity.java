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
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import software.bernie.geckolib.animatable.GeoBlockEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * Orbital Supply Pod dropped by active Outpost Nodes once per in-game day.
 * Contains tactical artifacts and survival supplies (0 living NPCs).
 */
public class OrbitalSupplyPodBlockEntity extends BlockEntity implements GeoBlockEntity {
    private static final RawAnimation IDLE_ANIM = RawAnimation.begin().thenLoop("animation.orbital_supply_pod.idle");
    private static final RawAnimation OPENED_ANIM = RawAnimation.begin().thenLoop("animation.orbital_supply_pod.opened");

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private boolean looted = false;
    private int tickCounter = 0;

    public OrbitalSupplyPodBlockEntity(BlockPos pos, BlockState state) {
        super(BaseNexusMod.ORBITAL_SUPPLY_POD_BE.get(), pos, state);
    }

    public boolean isLooted() {
        return looted;
    }

    public static void tickServer(Level level, BlockPos pos, BlockState state, OrbitalSupplyPodBlockEntity pod) {
        if (!(level instanceof ServerLevel sl) || pod.looted) return;
        pod.tickCounter++;
        if (pod.tickCounter % 15 == 0) {
            sl.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE,
                    pos.getX() + 0.5D, pos.getY() + 1.1D, pos.getZ() + 0.5D,
                    2, 0.15D, 0.25D, 0.15D, 0.02D);
            for (int y = 1; y <= 14; y += 2) {
                sl.sendParticles(ParticleTypes.END_ROD,
                        pos.getX() + 0.5D, pos.getY() + 0.5D + y, pos.getZ() + 0.5D,
                        1, 0.06D, 0.2D, 0.06D, 0.005D);
            }
        }
        if (pod.tickCounter % 60 == 0) {
            sl.playSound(null, pos, SoundEvents.NOTE_BLOCK_CHIME.value(), SoundSource.BLOCKS, 0.45F, 1.5F);
        }
    }

    public void openAndLoot(Player player) {
        if (!(level instanceof ServerLevel sl)) return;
        if (looted) {
            player.displayClientMessage(Component.literal("§7[Орбитальная капсула]: §8Капсула уже разгружена."), true);
            return;
        }
        looted = true;
        setChanged();
        sl.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);

        List<ItemStack> rewards = generateSupplyLoot(sl);
        for (ItemStack stack : rewards) {
            if (!player.addItem(stack)) {
                ItemEntity ie = new ItemEntity(sl,
                        worldPosition.getX() + 0.5D, worldPosition.getY() + 1.1D, worldPosition.getZ() + 0.5D, stack);
                sl.addFreshEntity(ie);
            }
        }

        sl.playSound(null, worldPosition, SoundEvents.PISTON_EXTEND, SoundSource.BLOCKS, 1.0F, 0.85F);
        sl.playSound(null, worldPosition, SoundEvents.IRON_DOOR_OPEN, SoundSource.BLOCKS, 1.1F, 1.15F);
        sl.sendParticles(ParticleTypes.CLOUD,
                worldPosition.getX() + 0.5D, worldPosition.getY() + 1.0D, worldPosition.getZ() + 0.5D,
                18, 0.45D, 0.45D, 0.45D, 0.06D);
        sl.sendParticles(ParticleTypes.HAPPY_VILLAGER,
                worldPosition.getX() + 0.5D, worldPosition.getY() + 1.0D, worldPosition.getZ() + 0.5D,
                16, 0.4D, 0.4D, 0.4D, 0.05D);
        player.displayClientMessage(Component.literal("§b[Орбитальная капсула]: §aПолучены тактические артефакты и припасы!"), true);
    }

    private List<ItemStack> generateSupplyLoot(ServerLevel sl) {
        List<ItemStack> list = new ArrayList<>();
        // 1-2 tactical artifacts
        ItemStack[] artifacts = new ItemStack[]{
                new ItemStack(BaseNexusMod.EMP_DISRUPTOR.get()),
                new ItemStack(BaseNexusMod.CRYO_CHARGE.get()),
                new ItemStack(BaseNexusMod.POCKET_AEGIS_GENERATOR.get()),
                new ItemStack(BaseNexusMod.EMERGENCY_SPARK_CAPACITOR.get()),
                new ItemStack(BaseNexusMod.BIO_FILTER_MASK.get()),
                new ItemStack(BaseNexusMod.CORE_REPAIR_KIT.get())
        };
        list.add(artifacts[sl.random.nextInt(artifacts.length)]);
        if (sl.random.nextFloat() < 0.45F) {
            list.add(artifacts[sl.random.nextInt(artifacts.length)]);
        }

        // Survival & engineering supplies
        list.add(new ItemStack(Items.IRON_INGOT, 6 + sl.random.nextInt(7)));
        list.add(new ItemStack(Items.REDSTONE, 8 + sl.random.nextInt(9)));
        list.add(new ItemStack(Items.GOLD_INGOT, 3 + sl.random.nextInt(4)));
        if (sl.random.nextFloat() < 0.6F) {
            list.add(new ItemStack(Items.DIAMOND, 1 + sl.random.nextInt(3)));
        }
        list.add(new ItemStack(Items.GOLDEN_APPLE, 1 + sl.random.nextInt(2)));
        return list;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putBoolean("Looted", looted);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        looted = tag.getBoolean("Looted");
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
        controllers.add(new AnimationController<>(this, "orbital_pod_ctrl", 4, state ->
                state.setAndContinue(looted ? OPENED_ANIM : IDLE_ANIM)));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }
}
