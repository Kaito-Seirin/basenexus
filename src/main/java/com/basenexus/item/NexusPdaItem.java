package com.basenexus.item;

import com.basenexus.block.BaseCoreBlockEntity;
import com.basenexus.block.BaseCoreRegistry;
import com.basenexus.block.ControlTerminalBlockEntity;
import com.basenexus.menu.ControlTerminalMenu;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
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
            if (!level.isClientSide) {
                if (!core.isOwnerOrAlly(player.getUUID()) && !player.isCreative()) {
                    player.displayClientMessage(Component.literal("§cНет прав доступа к этому Ядру!"), true);
                    return InteractionResult.FAIL;
                }
                CompoundTag tag = ctx.getItemInHand().getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
                BlockPos cp = core.getBlockPos();
                tag.putInt("CoreX", cp.getX());
                tag.putInt("CoreY", cp.getY());
                tag.putInt("CoreZ", cp.getZ());
                tag.putString("CoreDim", level.dimension().location().toString());
                ctx.getItemInHand().set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
                player.displayClientMessage(Component.literal("§b[Nexus PDA] §aПривязан к Ядру на " + cp.toShortString()), true);
            }
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        return super.useOn(ctx);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!level.isClientSide && player instanceof ServerPlayer sp && level instanceof ServerLevel sl) {
            BaseCoreBlockEntity core = resolveBoundOrOwnedCore(sl, sp, stack);
            if (core == null) {
                sp.displayClientMessage(Component.literal("§c[Nexus PDA] Ядро не найдено! Привяжите КПК (Shift+ПКМ по Ядру/Терминалу) или поставьте Ядро в этом измерении."), true);
                return InteractionResultHolder.fail(stack);
            }
            if (!core.isOwnerOrAlly(sp.getUUID()) && !sp.isCreative()) {
                sp.displayClientMessage(Component.literal("§c[Nexus PDA] Доступ запрещён!"), true);
                return InteractionResultHolder.fail(stack);
            }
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
            BlockPos bp = new BlockPos(tag.getInt("CoreX"), tag.getInt("CoreY"), tag.getInt("CoreZ"));
            if (level.isLoaded(bp) && level.getBlockEntity(bp) instanceof BaseCoreBlockEntity c && !c.isRemoved()) {
                return c;
            }
        }
        BaseCoreBlockEntity best = null;
        double bestDist = Double.MAX_VALUE;
        for (BaseCoreBlockEntity c : BaseCoreRegistry.getCores(level)) {
            if (c.isOwnerOrAlly(player.getUUID())) {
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
        tooltip.add(Component.literal("Удалённый доступ к Терминалу управления из любой точки").withStyle(ChatFormatting.AQUA));
        tooltip.add(Component.literal("Shift+ПКМ по Ядру или Терминалу — привязать").withStyle(ChatFormatting.GRAY));
        CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        if (tag.contains("CoreX")) {
            tooltip.add(Component.literal("Привязан: " + tag.getInt("CoreX") + ", " + tag.getInt("CoreY") + ", " + tag.getInt("CoreZ")).withStyle(ChatFormatting.GREEN));
        }
    }
}
