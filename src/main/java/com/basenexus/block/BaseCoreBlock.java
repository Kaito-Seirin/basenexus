package com.basenexus.block;

import com.basenexus.BaseNexusMod;
import com.basenexus.item.AllyLinkerItem;
import com.basenexus.item.CoreRepairKitItem;
import com.basenexus.item.CoreUpgraderItem;
import com.basenexus.item.IKineticLinkItem;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import javax.annotation.Nullable;

public class BaseCoreBlock extends BaseEntityBlock {
    public static final MapCodec<BaseCoreBlock> CODEC = simpleCodec(BaseCoreBlock::new);
    private static final VoxelShape T0_SHAPE = Block.box(1, 0, 1, 15, 16, 15);
    private static final VoxelShape T1_SHAPE = Block.box(0, 0, 0, 16, 14, 16);

    public BaseCoreBlock(Properties props) {
        super(props);
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    protected float getDestroyProgress(BlockState state, Player player, BlockGetter level, BlockPos pos) {
        if (level.getBlockEntity(pos) instanceof BaseCoreBlockEntity core) {
            if (core.isFacilityLocked()) {
                return 0.0F;
            }
            if (!player.isCreative() && core.getSelfDestruct().isActive()) {
                return 0.0F;
            }
        }
        return super.getDestroyProgress(state, player, level, pos);
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.ENTITYBLOCK_ANIMATED;
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        if (level.getBlockEntity(pos) instanceof BaseCoreBlockEntity core) {
            if (core.getTier() == 0) return T0_SHAPE;
            if (core.getTier() == 1) return T1_SHAPE;
        }
        return Shapes.block();
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        return getShape(state, level, pos, ctx);
    }

    @Override
    protected VoxelShape getInteractionShape(BlockState state, BlockGetter level, BlockPos pos) {
        return getShape(state, level, pos, CollisionContext.empty());
    }

    @Override
    public void animateTick(BlockState state, Level level, BlockPos pos, RandomSource random) {
        if (!(level.getBlockEntity(pos) instanceof BaseCoreBlockEntity core) || core.isInoperable()) return;
        int tier = core.getTier();
        double cx = pos.getX() + 0.5D;
        double cy = pos.getY() + 1.05D;
        double cz = pos.getZ() + 0.5D;

        if (core.isEmergencyBlackoutMode()) {
            if (random.nextInt(4) == 0) {
                level.addParticle(ParticleTypes.SMOKE, cx + (random.nextDouble() - 0.5D), cy, cz + (random.nextDouble() - 0.5D), 0.0D, 0.02D, 0.0D);
            }
            return;
        }

        if (random.nextInt(2) == 0) {
            double ang = random.nextDouble() * Math.PI * 2.0D;
            double r = 1.25D + random.nextDouble() * 0.8D;
            double rx = Math.cos(ang) * r;
            double rz = Math.sin(ang) * r;
            double ry = (random.nextDouble() - 0.5D) * 1.1D;
            level.addParticle(ParticleTypes.ENCHANT, cx, cy + 0.25D, cz, rx, ry, rz);
        }
        if (core.isShieldActive() && random.nextInt(5) == 0) {
            double ang = random.nextDouble() * Math.PI * 2.0D;
            double r = 1.15D + random.nextDouble() * 0.45D;
            level.addParticle(ParticleTypes.ELECTRIC_SPARK,
                    cx + Math.cos(ang) * r,
                    cy + (random.nextDouble() - 0.5D) * 0.8D,
                    cz + Math.sin(ang) * r,
                    0.0D, 0.015D, 0.0D);
        }
        if (core.isOverloadArcActive() && random.nextInt(3) == 0) {
            level.addParticle(ParticleTypes.ELECTRIC_SPARK,
                    cx + (random.nextDouble() - 0.5D) * (1.2D + tier * 0.25D),
                    cy + random.nextDouble() * (0.8D + tier * 0.25D),
                    cz + (random.nextDouble() - 0.5D) * (1.2D + tier * 0.25D),
                    0.0D, 0.04D, 0.0D);
        }
    }

    @Nullable
    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new BaseCoreBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide) return null;
        return createTickerHelper(type, BaseNexusMod.BASE_CORE_BE.get(), BaseCoreBlockEntity::tickServer);
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, @Nullable LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!level.isClientSide && level.getBlockEntity(pos) instanceof BaseCoreBlockEntity core) {
            if (placer instanceof Player player) {
                core.setOwnerUuid(player.getUUID());
            }
            CompoundTag custom = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
            if (custom.contains("RelocatedCore")) {
                core.loadRelocationData(custom.getCompound("RelocatedCore"), level.registryAccess());
            }
            core.assembleMultiblock();
            BaseCoreRegistry.register(level, pos);
            // V16.1 A.R.I.A. transfer when player deploys Base Core T0 post-prologue!
            if (level instanceof net.minecraft.server.level.ServerLevel sl
                    && placer instanceof ServerPlayer sp
                    && core.getTier() == 0
                    && !core.isFacilityLocked()) {
                com.basenexus.prologue.PrologueEvents.onBaseCoreT0Placed(sl, sp, pos);
            }
        }
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (level.getBlockEntity(pos) instanceof BaseCoreBlockEntity core && core.isFacilityLocked()) {
            if (!level.isClientSide) {
                player.displayClientMessage(Component.translatable("message.basenexus.core.facility_locked"), true);
            }
            return ItemInteractionResult.CONSUME;
        }
        if (stack.getItem() instanceof IKineticLinkItem) {
            InteractionResult res = stack.useOn(new UseOnContext(player, hand, hit));
            return res.consumesAction() ? ItemInteractionResult.sidedSuccess(level.isClientSide) : ItemInteractionResult.CONSUME;
        }
        if (stack.getItem() instanceof CoreUpgraderItem
                || stack.getItem() instanceof CoreRepairKitItem
                || stack.getItem() instanceof AllyLinkerItem) {
            return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        }
        return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!level.isClientSide && player instanceof ServerPlayer sp && level.getBlockEntity(pos) instanceof BaseCoreBlockEntity core) {
            if (core.isFacilityLocked()) {
                sp.displayClientMessage(Component.translatable("message.basenexus.core.facility_locked"), true);
                return InteractionResult.CONSUME;
            }
            if (core.getTier() == 0) {
                sp.displayClientMessage(Component.translatable("message.basenexus.core.t0_blind"), true);
            } else {
                core.openControlTerminal(sp);
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && !level.isClientSide) {
            if (level.getBlockEntity(pos) instanceof BaseCoreBlockEntity core) {
                BaseCoreRegistry.unregister(level, pos);
                if (!core.isUpgradingMove()) {
                    core.disassembleMultiblock();
                    for (int i = 0; i < core.getModules().getContainerSize(); i++) {
                        ItemStack mod = core.getModules().getItem(i);
                        if (!mod.isEmpty()) {
                            Containers.dropItemStack(level, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, mod);
                        }
                    }
                }
            }
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }
}
