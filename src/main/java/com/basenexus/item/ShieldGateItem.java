package com.basenexus.item;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.BaseCoreBlockEntity;
import com.basenexus.block.BaseCoreRegistry;
import com.basenexus.block.ShieldGateBlock;
import com.basenexus.block.ShieldGateBlockEntity;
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
    public ShieldGateItem(Block block, Properties props) {
        super(block, props);
    }

    @Override
    public InteractionResult useOn(UseOnContext ctx) {
        Level level = ctx.getLevel();
        Player player = ctx.getPlayer();
        if (player != null && tryPlaceOnShieldSurface(level, player, ctx.getItemInHand())) {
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
        if (tryPlaceOnShieldSurface(level, player, stack)) {
            return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
        }
        if (!level.isClientSide) {
            player.displayClientMessage(Component.literal("§eПодойдите к границе активного щита или поставьте ворота на твёрдый блок."), true);
        }
        return InteractionResultHolder.pass(stack);
    }

    private static boolean tryPlaceOnShieldSurface(Level level, Player player, ItemStack stack) {
        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle().normalize();

        BaseCoreBlockEntity hitCore = null;
        Vec3 hitPoint = null;
        double bestT = 9.0D;

        for (BaseCoreBlockEntity core : BaseCoreRegistry.getCores(level)) {
            if (core.isBroken() || !core.isShieldActive()) continue;
            Vec3 center = Vec3.atCenterOf(core.getBlockPos());
            double r = core.getShieldRadius();

            Double t = intersectRaySphere(eye, look, center, r);
            if (t != null && t >= 0.5D && t <= bestT) {
                bestT = t;
                hitCore = core;
                hitPoint = eye.add(look.scale(t));
            }
        }

        if (hitCore == null || hitPoint == null) return false;
        if (!hitCore.isOwnerOrAlly(player.getUUID()) && !player.isCreative()) {
            if (!level.isClientSide) {
                player.displayClientMessage(Component.literal("§cВы не являетесь союзником этого Ядра!"), true);
            }
            return true;
        }

        BlockPos targetPos = new BlockPos((int) Math.round(hitPoint.x - 0.5D), (int) Math.floor(hitPoint.y), (int) Math.round(hitPoint.z - 0.5D));
        // Find air/replaceable spot vertically near hitPoint
        if (!level.getBlockState(targetPos).canBeReplaced()) {
            if (level.getBlockState(targetPos.above()).canBeReplaced()) targetPos = targetPos.above();
            else return false;
        }

        if (!level.isClientSide) {
            Vec3 outward = hitPoint.subtract(Vec3.atCenterOf(hitCore.getBlockPos()));
            Direction facing = Direction.getNearest(outward.x, 0.0D, outward.z);
            if (facing.getAxis().isVertical()) facing = player.getDirection().getOpposite();

            BlockState state = BaseNexusMod.SHIELD_GATE_BLOCK.get().defaultBlockState()
                    .setValue(ShieldGateBlock.FACING, facing);
            level.setBlock(targetPos, state, Block.UPDATE_ALL);
            if (level.getBlockEntity(targetPos) instanceof ShieldGateBlockEntity gate) {
                gate.linkToCore(hitCore);
            }
            if (!player.isCreative()) {
                stack.shrink(1);
            }
            level.playSound(null, targetPos, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 0.85F, 1.3F);
            player.displayClientMessage(Component.literal("§b[Ворота щита] §aУстановлены на границе купола (R=" + hitCore.getShieldRadius() + ")."), true);
        }
        return true;
    }

    private static void linkIfGate(Level level, BlockPos pos) {
        if (level.getBlockEntity(pos) instanceof ShieldGateBlockEntity gate) {
            BaseCoreBlockEntity nearest = ShieldGateBlockEntity.findNearestCore(level, pos, 64.0D);
            if (nearest != null) {
                gate.linkToCore(nearest);
            }
        }
    }

    @Nullable
    private static Double intersectRaySphere(Vec3 orig, Vec3 dir, Vec3 center, double r) {
        Vec3 oc = orig.subtract(center);
        double b = oc.dot(dir);
        double c = oc.dot(oc) - r * r;
        double disc = b * b - c;
        if (disc < 0.0D) return null;
        double sqrtD = Math.sqrt(disc);
        double t1 = -b - sqrtD;
        double t2 = -b + sqrtD;
        if (t1 >= 0.5D && t1 <= 9.0D) return t1;
        if (t2 >= 0.5D && t2 <= 9.0D) return t2;
        return null;
    }
}
