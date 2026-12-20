package com.basenexus.item;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.BaseCoreBlockEntity;
import com.basenexus.block.BaseCoreRegistry;
import com.basenexus.block.ShieldGateBlock;
import com.basenexus.block.ShieldGateBlockEntity;
import com.basenexus.block.ShieldShapeHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import javax.annotation.Nullable;

public class ShieldGateItem extends NexusGeoBlockItem {
    private static final double AUTO_SNAP_MARGIN = 12.0D;

    public ShieldGateItem(Block block, Properties props) {
        super(block, props);
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        Level level = ctx.getLevel();
        Player player = ctx.getPlayer();
        Vec3 clickedHint = Vec3.atCenterOf(ctx.getClickedPos().relative(ctx.getClickedFace()));
        if (player != null && trySnapPlaceOnShield(level, player, ctx.getItemInHand(), clickedHint)) {
            return InteractionResult.sidedSuccess(level.isClientSide);
        }
        InteractionResult res = super.useOn(ctx);
        if (res.consumesAction() && !level.isClientSide) {
            BlockPos placed = ctx.getClickedPos().relative(ctx.getClickedFace());
            linkIfGate(level, placed);
        }
        return res;
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (trySnapPlaceOnShield(level, player, stack, null)) {
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
        }
        if (!level.isClientSide) {
            player.displayClientMessage(Component.literal("§eПодойдите ближе к границе активного щита (до 12 блоков) — ворота автоматически приклеятся к контуру."), true);
        }
        return InteractionResultHolder.pass(stack);
    }

    /**
     * Automatically snaps & glues a Shield Gate directly onto the nearest active shield perimeter
     * (Sphere, Cube, or Contour), aligning FACING outward and sealing into the shield mesh.
     */
    private static boolean trySnapPlaceOnShield(Level level, Player player, ItemStack stack, @Nullable Vec3 clickedHint) {
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle().normalize();

        BaseCoreBlockEntity bestCore = null;
        Vec3 bestSnapPoint = null;
        double bestScore = Double.MAX_VALUE;

        for (BaseCoreBlockEntity core : BaseCoreRegistry.getCores(level)) {
            if (core.isInoperable() || !core.isShieldActive()) continue;

            // 1. First try direct ray intersection along player's look vector (works for Sphere, Cube, and Contour)
            Vec3 rayHit = rayMarchShieldBoundary(core, eye, look, 10.0D);
            if (rayHit != null) {
                double dist = rayHit.distanceTo(eye);
                if (dist < bestScore) {
                    bestScore = dist;
                    bestCore = core;
                    bestSnapPoint = ShieldShapeHelper.snapToBoundary(core, rayHit);
                }
                continue;
            }

            // 2. Otherwise check proximity of clicked block (or player's feet) to the shield perimeter
            Vec3 ref = clickedHint != null ? clickedHint : player.position();
            double dBound = ShieldShapeHelper.distanceToBoundary(core, ref);
            if (dBound <= AUTO_SNAP_MARGIN) {
                if (dBound < bestScore) {
                    bestScore = dBound;
                    bestCore = core;
                    bestSnapPoint = ShieldShapeHelper.snapToBoundary(core, ref);
                }
            }
        }

        if (bestCore == null || bestSnapPoint == null) return false;
        if (!bestCore.isOwnerOrAlly(player.getUUID()) && !player.isCreative()) {
            if (!level.isClientSide) {
                player.displayClientMessage(Component.literal("§cВы не являетесь союзником этого Ядра!"), true);
            }
            return true;
        }

        BlockPos baseTarget = new BlockPos(
                (int) Math.floor(bestSnapPoint.x),
                (int) Math.floor(bestSnapPoint.y),
                (int) Math.floor(bestSnapPoint.z)
        );

        BlockPos targetPos = findReplaceableVertical(level, baseTarget);
        if (targetPos == null) {
            return false;
        }

        if (!level.isClientSide) {
            Direction facing = ShieldShapeHelper.outwardHorizontalFacing(bestCore, Vec3.atCenterOf(targetPos));
            BlockState state = BaseNexusMod.SHIELD_GATE_BLOCK.get().defaultBlockState()
                    .setValue(ShieldGateBlock.FACING, facing);
            level.setBlock(targetPos, state, Block.UPDATE_ALL);
            if (level.getBlockEntity(targetPos) instanceof ShieldGateBlockEntity gate) {
                gate.linkToCore(bestCore);
            }
            if (!player.isCreative()) {
                stack.shrink(1);
            }
            level.playSound(null, targetPos, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 0.9F, 1.3F);
            String modeName = switch (bestCore.getShieldShapeMode()) {
                case 1 -> "Куб";
                case 2 -> "Контур";
                default -> "Купол";
            };
            player.displayClientMessage(Component.literal(
                    "§b[Ворота щита] §aПриклеены к границе (" + modeName + ", R=" + bestCore.getShieldRadius() + ")."
            ), true);
        }
        return true;
    }

    @Nullable
    private static BlockPos findReplaceableVertical(Level level, BlockPos base) {
        int[] offsets = {0, 1, -1, 2, -2};
        for (int dy : offsets) {
            BlockPos p = base.offset(0, dy, 0);
            if (level.isInWorldBounds(p) && level.getBlockState(p).canBeReplaced()) {
                return p;
            }
        }
        return null;
    }

    @Nullable
    private static Vec3 rayMarchShieldBoundary(BaseCoreBlockEntity core, Vec3 orig, Vec3 dir, double maxDist) {
        boolean prevInside = ShieldShapeHelper.isInside(core, orig);
        double step = 0.25D;
        for (double t = 0.5D; t <= maxDist; t += step) {
            Vec3 p = orig.add(dir.scale(t));
            boolean curInside = ShieldShapeHelper.isInside(core, p);
            if (curInside != prevInside) {
                return orig.add(dir.scale(Math.max(0.5D, t - step * 0.5D)));
            }
        }
        return null;
    }

    private static void linkIfGate(Level level, BlockPos pos) {
        if (level.getBlockEntity(pos) instanceof ShieldGateBlockEntity gate) {
            BaseCoreBlockEntity nearest = ShieldGateBlockEntity.findNearestCore(level, pos, 64.0D);
            if (nearest != null) {
                gate.linkToCore(nearest);
            }
        }
    }
}
