package com.basenexus.item;

import com.basenexus.block.BaseCoreBlockEntity;
import com.basenexus.block.BaseCoreRegistry;
import com.basenexus.block.ControlTerminalBlockEntity;
import com.basenexus.menu.ControlTerminalMenu;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import software.bernie.geckolib.animatable.GeoItem;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.util.GeckoLibUtil;

import javax.annotation.Nullable;
import java.util.List;

public class NexusPdaItem extends Item implements GeoItem {
    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    public NexusPdaItem() {
        super(new Properties().stacksTo(1));
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {}

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        Level level = ctx.getLevel();
        Player player = ctx.getPlayer();
        if (player == null) return InteractionResult.PASS;
        BlockPos clicked = ctx.getClickedPos();
        BaseCoreBlockEntity core = CoreRepairKitItem.resolveCore(level, clicked);
        if (core == null && level.getBlockEntity(clicked) instanceof ControlTerminalBlockEntity term) {
            core = term.findLinkedCore();
        }
        if (core != null && player.isShiftKeyDown()) {
            if (!level.isClientSide && level instanceof ServerLevel sl) {
                if (core.isFacilityLocked()) {
                    sl.playSound(null, player.getX(), player.getY(), player.getZ(),
                            SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS, 0.55F, 0.5F);
                    player.displayClientMessage(Component.translatable("message.basenexus.core.facility_locked"), true);
                    return InteractionResult.FAIL;
                }
                if (!core.isOwnerOrAlly(player.getUUID()) && !player.isCreative()) {
                    sl.playSound(null, player.getX(), player.getY(), player.getZ(),
                            SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS, 0.55F, 0.58F);
                    player.displayClientMessage(Component.translatable("message.basenexus.pda.denied"), true);
                    return InteractionResult.FAIL;
                }
                CompoundTag tag = ctx.getItemInHand().getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
                BlockPos cp = core.getBlockPos();
                tag.putInt("CoreX", cp.getX());
                tag.putInt("CoreY", cp.getY());
                tag.putInt("CoreZ", cp.getZ());
                tag.putString("CoreDim", level.dimension().location().toString());
                ctx.getItemInHand().set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
                sl.playSound(null, player.getX(), player.getY(), player.getZ(),
                        SoundEvents.NOTE_BLOCK_BIT.value(), SoundSource.PLAYERS, 0.45F, 1.55F);
                sl.sendParticles(ParticleTypes.ELECTRIC_SPARK,
                        cp.getX() + 0.5D, cp.getY() + 1.0D, cp.getZ() + 0.5D,
                        8, 0.3D, 0.3D, 0.3D, 0.04D);
                player.displayClientMessage(Component.translatable("message.basenexus.pda.linked", cp.toShortString()), true);
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        return super.useOn(ctx);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!level.isClientSide && player instanceof ServerPlayer sp && level instanceof ServerLevel sl) {
            // V16.1 Dormant PDA AI mode until player deploys Base Core T0!
            if (com.basenexus.prologue.PrologueSavedData.isPdaAiDormant(sl)) {
                com.basenexus.prologue.PrologueMeltdownDirector.emitPdaDormant(sl, sp, true);
                sp.displayClientMessage(Component.translatable("message.basenexus.pda.dormant"), true);
                return InteractionResultHolder.fail(stack);
            }
            BaseCoreBlockEntity core = resolveBoundOrOwnedCore(sl, sp, stack);
            if (core != null && core.isFacilityLocked()) {
                sp.displayClientMessage(Component.translatable("message.basenexus.core.facility_locked"), true);
                return InteractionResultHolder.fail(stack);
            }
            if (core == null) {
                sl.playSound(null, sp.getX(), sp.getY(), sp.getZ(),
                        SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS, 0.55F, 0.55F);
                sp.displayClientMessage(Component.translatable("message.basenexus.pda.no_link"), true);
                return InteractionResultHolder.fail(stack);
            }
            if (!core.isOwnerOrAlly(sp.getUUID()) && !sp.isCreative()) {
                sl.playSound(null, sp.getX(), sp.getY(), sp.getZ(),
                        SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.PLAYERS, 0.55F, 0.55F);
                sp.displayClientMessage(Component.translatable("message.basenexus.pda.denied"), true);
                return InteractionResultHolder.fail(stack);
            }
            sl.playSound(null, sp.getX(), sp.getY(), sp.getZ(),
                    SoundEvents.NOTE_BLOCK_BIT.value(), SoundSource.PLAYERS, 0.28F, 1.65F);
            Vec3 look = sp.getLookAngle();
            sl.sendParticles(ParticleTypes.GLOW,
                    sp.getX() + look.x * 0.65D,
                    sp.getEyeY() - 0.15D + look.y * 0.45D,
                    sp.getZ() + look.z * 0.65D,
                    5, 0.08D, 0.08D, 0.08D, 0.01D);
            final BaseCoreBlockEntity targetCore = core;
            sp.openMenu(new MenuProvider() {
                @Override
                public Component getDisplayName() {
                    return Component.translatable("item.basenexus.nexus_pda");
                }

                @Nullable
                @Override
                public AbstractContainerMenu createMenu(int id, Inventory inv, Player p) {
                    return new ControlTerminalMenu(id, inv, targetCore, true);
                }
            }, buf -> {
                buf.writeBlockPos(targetCore.getBlockPos());
                buf.writeBoolean(true);
            });
            targetCore.sendTerminalSync(sp);
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    @Nullable
    private static BaseCoreBlockEntity resolveBoundOrOwnedCore(ServerLevel level, ServerPlayer player, ItemStack stack) {
        CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        if (tag.contains("CoreX")) {
            String dim = tag.getString("CoreDim");
            if (dim.isEmpty() || dim.equals(level.dimension().location().toString())) {
                BlockPos bp = new BlockPos(tag.getInt("CoreX"), tag.getInt("CoreY"), tag.getInt("CoreZ"));
                if (level.isLoaded(bp) && level.getBlockEntity(bp) instanceof BaseCoreBlockEntity c
                        && !c.isRemoved() && !c.isFacilityLocked()) {
                    return c;
                }
            }
        }
        BaseCoreBlockEntity best = null;
        double bestDist = Double.MAX_VALUE;
        for (BaseCoreBlockEntity c : BaseCoreRegistry.getCores(level)) {
            if (!c.isFacilityLocked() && c.isOwnerOrAlly(player.getUUID())) {
                double d = c.getBlockPos().distSqr(player.blockPosition());
                if (d < bestDist) {
                    bestDist = d;
                    best = c;
                }
            }
        }
        return best;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("tooltip.basenexus.nexus_pda.remote"));
        tooltip.add(Component.translatable("tooltip.basenexus.nexus_pda.rts_moved"));
        CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        if (tag.contains("CoreX")) {
            tooltip.add(Component.translatable("tooltip.basenexus.nexus_pda.bound",
                    tag.getInt("CoreX"), tag.getInt("CoreY"), tag.getInt("CoreZ")));
        }
    }
}
