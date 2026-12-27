package com.basenexus.block;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.TacticalLockerBlock.LockerRole;
import com.basenexus.compat.ModIntegrations;
import com.basenexus.prologue.PrologueEvents;
import com.basenexus.prologue.PrologueMeltdownDirector;
import com.basenexus.prologue.PrologueSavedData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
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
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import software.bernie.geckolib.animatable.GeoBlockEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

import javax.annotation.Nullable;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * GeckoLib BlockEntity for Tactical Lockers.
 * IMPORTANT: SITE_SECURITY NEVER equips an opaque helmet/chestplate so the player's
 * custom skin (black/white + lime visor) remains 100% visible!
 * RESEARCH_LEAD similarly avoids bulky chest/head armor that clips PubertyMod/slim arms.
 * V16.1: triggers a 2.2s fade-to-black dressing sequence (NO inventory GUI!) and clears cryo-suit.
 *
 * Animations match assets/basenexus/animations/block/tactical_locker.animation.json:
 *   - animation.tactical_locker.closed
 *   - animation.tactical_locker.open
 */
public class TacticalLockerBlockEntity extends BlockEntity implements GeoBlockEntity {
    private static final RawAnimation ANIM_CLOSED = RawAnimation.begin().thenLoop("animation.tactical_locker.closed");
    private static final RawAnimation ANIM_OPEN = RawAnimation.begin().thenPlayAndHold("animation.tactical_locker.open");
    private static final ResourceLocation LOCKER_OPEN_ID = ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "locker_open");

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    private LockerRole role = LockerRole.SOLO_OVERRIDE;
    private boolean open = false;
    private final Set<UUID> claimedBy = new HashSet<>();

    public TacticalLockerBlockEntity(BlockPos pos, BlockState state) {
        super(BaseNexusMod.TACTICAL_LOCKER_BE.get(), pos, state);
        if (state.hasProperty(TacticalLockerBlock.ROLE)) {
            this.role = state.getValue(TacticalLockerBlock.ROLE);
        }
    }

    public boolean isOpen() { return open; }
    public LockerRole getRole() { return role; }

    public void setRole(LockerRole role) {
        this.role = role != null ? role : LockerRole.SOLO_OVERRIDE;
        if (level instanceof ServerLevel sl) {
            syncBlockStates(sl, open, this.role);
        }
        markDirtyAndSync();
    }

    public void interact(ServerPlayer player) {
        if (!(level instanceof ServerLevel sl)) return;
        UUID uid = player.getUUID();

        if (!open) {
            open = true;
            syncBlockStates(sl, true, role);
            SoundEvent sfx = BuiltInRegistries.SOUND_EVENT.getOptional(LOCKER_OPEN_ID).orElse(SoundEvents.IRON_DOOR_OPEN);
            sl.playSound(null, worldPosition, sfx, SoundSource.BLOCKS, 0.95F, 1.05F);
            sl.sendParticles(ParticleTypes.ELECTRIC_SPARK, worldPosition.getX() + 0.5D, worldPosition.getY() + 1.0D, worldPosition.getZ() + 0.5D,
                    8, 0.25, 0.35, 0.25, 0.03);
            PrologueMeltdownDirector.emitSfx(sl, player, "locker_open", worldPosition);
        }

        PrologueSavedData data = PrologueSavedData.get(sl);
        if (claimedBy.contains(uid) || (data.isActiveRun() && data.hasClaimedKit(uid))) {
            player.displayClientMessage(Component.translatable("message.basenexus.locker.already_claimed"), true);
            markDirtyAndSync();
            return;
        }

        grantRoleKit(player, role, data);
        claimedBy.add(uid);
        if (data.isActiveRun()) {
            PrologueSavedData.Role savedRole = switch (role) {
                case RESEARCH_LEAD -> PrologueSavedData.Role.RESEARCH_LEAD;
                case SITE_SECURITY -> PrologueSavedData.Role.SITE_SECURITY;
                case SOLO_OVERRIDE -> PrologueSavedData.Role.SOLO_OVERRIDE;
            };
            data.markKitClaimed(uid, savedRole);
            PrologueEvents.onKitClaimed(sl, player, data);
        }
        markDirtyAndSync();
    }

    /**
     * V18 Survival horror starter kit:
     * Grants ONLY nexus_pda + mycelium_oscilloscope (scanner/flashlight), zero guns/generators/10-min buffs!
     * First weapon (Glock 17) & tools (thermal_cutter, hacking_device) are scavenged in the Armory / Checkpoint Alpha.
     */
    public static void grantRoleKit(ServerPlayer player, LockerRole role, PrologueSavedData data) {
        giveItem(player, new ItemStack(BaseNexusMod.NEXUS_PDA.get()));
        giveItem(player, new ItemStack(BaseNexusMod.MYCELIUM_OSCILLOSCOPE.get()));
        String msgKey = switch (role) {
            case RESEARCH_LEAD -> "message.basenexus.locker.claimed.research_lead";
            case SITE_SECURITY -> "message.basenexus.locker.claimed.site_security";
            case SOLO_OVERRIDE -> "message.basenexus.locker.claimed.solo_override";
        };
        player.displayClientMessage(Component.translatable(msgKey), false);

        // Seed-Zero Case is collected at the Lab Vault Pedestal during prologue.
        if (data.isActiveRun() && !data.hasSeedZeroGranted(player.getUUID())
                && data.getSeedZeroPedestalPos().equals(net.minecraft.core.BlockPos.ZERO)) {
            PrologueEvents.ensureSeedZeroCase(player, data);
        }
    }

    public static ItemStack createOptionalTaczSidearm() {
        if (!ModIntegrations.hasTaCZ()) return ItemStack.EMPTY;
        try {
            Optional<Item> gunItem = BuiltInRegistries.ITEM.getOptional(
                    ResourceLocation.fromNamespaceAndPath("tacz", "modern_kinetic_gun"));
            if (gunItem.isEmpty()) return ItemStack.EMPTY;
            ItemStack gun = new ItemStack(gunItem.get());
            CompoundTag nbt = new CompoundTag();
            nbt.putString("GunId", "tacz:glock_17");
            nbt.putString("GunFireMode", "SEMI");
            nbt.putInt("GunCurrentAmmoCount", 17);
            nbt.putBoolean("HasBulletInBarrel", true);
            gun.set(DataComponents.CUSTOM_DATA, CustomData.of(nbt));
            return gun;
        } catch (Throwable ignored) {
            return ItemStack.EMPTY;
        }
    }

    private static void giveItem(ServerPlayer player, ItemStack stack) {
        if (!player.getInventory().add(stack)) {
            player.drop(stack, false);
        }
    }

    private void syncBlockStates(ServerLevel sl, boolean isOpen, LockerRole lockerRole) {
        BlockState lower = sl.getBlockState(worldPosition);
        if (lower.is(BaseNexusMod.TACTICAL_LOCKER_BLOCK.get())) {
            sl.setBlock(worldPosition, lower
                    .setValue(TacticalLockerBlock.OPEN, isOpen)
                    .setValue(TacticalLockerBlock.ROLE, lockerRole), Block.UPDATE_ALL);
        }
        BlockPos upperPos = worldPosition.above();
        BlockState upper = sl.getBlockState(upperPos);
        if (upper.is(BaseNexusMod.TACTICAL_LOCKER_BLOCK.get())
                && upper.getValue(TacticalLockerBlock.HALF) == DoubleBlockHalf.UPPER) {
            sl.setBlock(upperPos, upper
                    .setValue(TacticalLockerBlock.OPEN, isOpen)
                    .setValue(TacticalLockerBlock.ROLE, lockerRole), Block.UPDATE_ALL);
        }
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "tactical_locker_ctrl", 4, state ->
                state.setAndContinue(open ? ANIM_OPEN : ANIM_CLOSED)));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }

    public void markDirtyAndSync() {
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_ALL);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putString("Role", role.name());
        tag.putBoolean("Open", open);
        ListTag list = new ListTag();
        for (UUID u : claimedBy) {
            list.add(StringTag.valueOf(u.toString()));
        }
        tag.put("ClaimedBy", list);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("Role")) {
            try { role = LockerRole.valueOf(tag.getString("Role")); } catch (IllegalArgumentException ignored) {}
        }
        open = tag.getBoolean("Open");
        claimedBy.clear();
        ListTag list = tag.getList("ClaimedBy", Tag.TAG_STRING);
        for (int i = 0; i < list.size(); i++) {
            try { claimedBy.add(UUID.fromString(list.getString(i))); } catch (IllegalArgumentException ignored) {}
        }
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = super.getUpdateTag(registries);
        saveAdditional(tag, registries);
        return tag;
    }

    @Nullable
    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
