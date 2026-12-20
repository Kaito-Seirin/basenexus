package com.basenexus.item;

import com.basenexus.block.BaseCoreBlockEntity;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import software.bernie.geckolib.animatable.GeoItem;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

import javax.annotation.Nullable;
import java.util.List;

/**
 * Пульт активации режима строителя RTS с видом сверху (как в Reign of Nether RTS).
 * ПКМ — переключить камеру RTS.
 * Shift + ПКМ по Ядру — привязать пульт к Ядру для очереди дронов-строителей.
 */
public class RtsBuilderToolItem extends Item implements GeoItem {
    private static final RawAnimation ANIM_IDLE = RawAnimation.begin().thenLoop("animation.rts_builder_tool.idle");
    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);
    private static Runnable clientToggleHandler = () -> {};

    public static void setClientToggleHandler(Runnable handler) {
        clientToggleHandler = handler != null ? handler : () -> {};
    }

    public RtsBuilderToolItem() {
        super(new Item.Properties().stacksTo(1).rarity(Rarity.RARE));
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "ctrl", 5, state -> state.setAndContinue(ANIM_IDLE)));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        Level level = ctx.getLevel();
        BlockPos pos = ctx.getClickedPos();
        Player player = ctx.getPlayer();
        if (player != null && player.isShiftKeyDown()) {
            BaseCoreBlockEntity core = CoreRepairKitItem.resolveCore(level, pos);
            if (core != null) {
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
                    player.displayClientMessage(Component.literal(
                            "§b[RTS-Пульт] §aПривязан к Ядру §f(" + cp.toShortString()
                                    + ") | В очереди дронов: §e" + core.getDroneBuildQueue().size()
                    ), true);
                }
                return InteractionResult.sidedSuccess(level.isClientSide);
            }
        }
        return super.useOn(ctx);
    }

    @Nullable
    public static BlockPos getBoundCorePos(ItemStack stack, Level level) {
        CustomData cd = stack.get(DataComponents.CUSTOM_DATA);
        if (cd == null) return null;
        CompoundTag tag = cd.copyTag();
        if (!tag.contains("CoreX") || !tag.contains("CoreDim")) return null;
        if (!level.dimension().location().toString().equals(tag.getString("CoreDim"))) return null;
        return new BlockPos(tag.getInt("CoreX"), tag.getInt("CoreY"), tag.getInt("CoreZ"));
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level.isClientSide) {
            clientToggleHandler.run();
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.literal("ПКМ — режим вида сверху (RTS Builder)").withStyle(ChatFormatting.AQUA));
        tooltip.add(Component.literal("Shift + ПКМ по Ядру — привязка к дронам").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.literal("Q/E — поворот, колёсико — зум, ESC — выход").withStyle(ChatFormatting.DARK_GRAY));
    }
}
