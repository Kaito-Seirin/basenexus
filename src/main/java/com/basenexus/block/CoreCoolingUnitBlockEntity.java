package com.basenexus.block;

import com.basenexus.BaseNexusMod;
import com.basenexus.menu.CoreCoolingUnitMenu;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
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
import net.minecraft.tags.FluidTags;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidActionResult;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.FluidUtil;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;
import software.bernie.geckolib.animatable.GeoBlockEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

public class CoreCoolingUnitBlockEntity extends BlockEntity implements GeoBlockEntity, MenuProvider, IMultiblockMaster {
    public static final int TANK_CAPACITY = 8000;
    private static final ResourceLocation TFMG_COOLING_FLUID = ResourceLocation.fromNamespaceAndPath("tfmg", "cooling_fluid");

    private static final RawAnimation ANIM_IDLE = RawAnimation.begin().thenLoop("animation.core_cooling_unit.idle");
    private static final RawAnimation ANIM_ACTIVE = RawAnimation.begin().thenLoop("animation.core_cooling_unit.active");

    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    private final FluidTank fluidTank = new FluidTank(TANK_CAPACITY, CoreCoolingUnitBlockEntity::isAcceptedFluid) {
        @Override
        protected void onContentsChanged() {
            markDirtyAndSync();
        }
    };

    private final SimpleContainer bucketSlots = new SimpleContainer(2) {
        @Override
        public void setChanged() {
            super.setChanged();
            CoreCoolingUnitBlockEntity.this.setChanged();
        }
    };

    @Nullable
    private BlockPos corePos;
    private boolean coolingActive = false;
    private boolean heatingMode = false;
    private final List<BlockPos> dummyPositions = new ArrayList<>();
    private boolean disassembling = false;

    public final ContainerData dataAccess = new ContainerData() {
        @Override
        public int get(int idx) {
            return switch (idx) {
                case 0 -> fluidTank.getFluidAmount();
                case 1 -> fluidTank.getCapacity();
                case 2 -> getFluidKind();
                case 3 -> {
                    BaseCoreBlockEntity core = getLinkedCore();
                    yield core != null ? Math.round(core.getOverheatProgress()) : 0;
                }
                case 4 -> {
                    BaseCoreBlockEntity core = getLinkedCore();
                    yield core != null ? (core.getOverheatCooldownTicks() + 19) / 20 : 0;
                }
                case 5 -> coolingActive ? 1 : 0;
                default -> 0;
            };
        }

        @Override
        public void set(int idx, int val) {}

        @Override
        public int getCount() {
            return 6;
        }
    };

    private transient long lastDryWarnTick = -2400L;

    public CoreCoolingUnitBlockEntity(BlockPos pos, BlockState state) {
        super(BaseNexusMod.CORE_COOLING_UNIT_BE.get(), pos, state);
    }

    public static boolean isAcceptedFluid(FluidStack stack) {
        if (stack.isEmpty()) return false;
        if (stack.getFluid() == Fluids.WATER || stack.is(FluidTags.WATER)) return true;
        ResourceLocation id = BuiltInRegistries.FLUID.getKey(stack.getFluid());
        return TFMG_COOLING_FLUID.equals(id);
    }

    public int getFluidKind() {
        FluidStack fs = fluidTank.getFluid();
        if (fs.isEmpty()) return 0;
        ResourceLocation id = BuiltInRegistries.FLUID.getKey(fs.getFluid());
        if (TFMG_COOLING_FLUID.equals(id)) return 2;
        return 1;
    }

    public IFluidHandler getFluidHandler() {
        return fluidTank;
    }

    public float getWaterLevelFraction() {
        return fluidTank.getFluidAmount() / (float) TANK_CAPACITY;
    }

    public boolean isCoolingActive() {
        return coolingActive;
    }

    public boolean isHeatingMode() {
        return heatingMode;
    }

    public void toggleHeatingMode(@Nullable Player player) {
        heatingMode = !heatingMode;
        markDirtyAndSync();
        if (level instanceof ServerLevel sl) {
            sl.playSound(null, worldPosition, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.8F, heatingMode ? 1.25F : 0.85F);
        }
        if (player != null) {
            player.displayClientMessage(Component.literal(
                    heatingMode
                            ? "§6[Узел охлаждения] §eРежим обогрева бункера ВКЛ §7(рекуперация тепла Ядра без топлива)"
                            : "§b[Узел охлаждения] §aКрио-режим ВКЛ §7(максимальное охлаждение жидкостью)"
            ), true);
        }
    }

    public SimpleContainer getBucketSlots() {
        return bucketSlots;
    }

    @Nullable
    public BlockPos getCorePos() {
        return corePos;
    }

    public void setCorePos(@Nullable BlockPos corePos) {
        this.corePos = corePos != null ? corePos.immutable() : null;
        markDirtyAndSync();
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level instanceof ServerLevel sl && !dummyPositions.isEmpty()) {
            sl.getServer().execute(() -> {
                if (!isRemoved() && sl.isLoaded(worldPosition)) {
                    rebuildIfLegacyLayout(sl);
                }
            });
        }
    }

    private void rebuildIfLegacyLayout(ServerLevel sl) {
        BlockState st = sl.getBlockState(worldPosition);
        if (!(st.getBlock() instanceof CoreCoolingUnitBlock)) return;
        Direction facing = st.getValue(CoreCoolingUnitBlock.FACING);
        Direction back = facing.getOpposite();
        boolean hasLegacyBackDummy = false;
        for (BlockPos dp : dummyPositions) {
            int relX = dp.getX() - worldPosition.getX();
            int relZ = dp.getZ() - worldPosition.getZ();
            int backDot = relX * back.getStepX() + relZ * back.getStepZ();
            if (backDot != 0) {
                hasLegacyBackDummy = true;
                break;
            }
        }
        if (hasLegacyBackDummy) {
            assembleMultiblock();
            markDirtyAndSync();
        }
    }

    @Nullable
    public BaseCoreBlockEntity getLinkedCore() {
        if (level == null || corePos == null || !level.isLoaded(corePos)) return null;
        if (level.getBlockEntity(corePos) instanceof BaseCoreBlockEntity core && !core.isRemoved()) {
            return core;
        }
        return null;
    }

    private static final VoxelShape TOP_ROW_SHAPE = Block.box(0, 0, 0, 16, 15, 16);

    public void assembleMultiblock() {
        if (!(level instanceof ServerLevel sl)) return;
        disassembleMultiblock();
        Direction facing = getBlockState().getValue(CoreCoolingUnitBlock.FACING);
        Direction right = facing.getClockWise();
        // 3x2x1 footprint: width (-1, 0, +1 along right), height (0, +1 along Y), depth 1
        for (int w = -1; w <= 1; w++) {
            for (int dy = 0; dy <= 1; dy++) {
                if (w == 0 && dy == 0) continue;
                BlockPos dp = worldPosition.relative(right, w).above(dy);
                BlockState bs = sl.getBlockState(dp);
                if (bs.isAir() || bs.canBeReplaced() || bs.getBlock() instanceof NexusDummyBlock) {
                    sl.setBlock(dp, BaseNexusMod.NEXUS_DUMMY_BLOCK.get().defaultBlockState(), Block.UPDATE_ALL);
                    if (sl.getBlockEntity(dp) instanceof NexusDummyBlockEntity dummy) {
                        dummy.setMasterPos(worldPosition);
                    }
                    sl.invalidateCapabilities(dp);
                    sl.updateNeighborsAt(dp, BaseNexusMod.NEXUS_DUMMY_BLOCK.get());
                    dummyPositions.add(dp.immutable());
                }
            }
        }
        setChanged();
    }

    public void disassembleMultiblock() {
        if (disassembling || !(level instanceof ServerLevel sl) || dummyPositions.isEmpty()) return;
        disassembling = true;
        try {
            MultiblockHelper.disassembleBox(sl, dummyPositions);
        } finally {
            disassembling = false;
        }
    }

    @Override
    public InteractionResult onDummyUseWithoutItem(Player player, BlockHitResult hit) {
        if (level == null) return InteractionResult.PASS;
        if (!level.isClientSide) {
            onInteract(player);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public void onDummyBroken(BlockPos dummyPos) {
        // Indestructible by breaking; only disassembled by owner via terminal
    }

    @Override
    public VoxelShape getDummyShape(BlockPos dummyPos, BlockState state, BlockGetter level, CollisionContext ctx) {
        if (dummyPos.getY() - worldPosition.getY() == 1) {
            return TOP_ROW_SHAPE;
        }
        return Shapes.block();
    }

    public void onInteract(Player player) {
        if (!(level instanceof ServerLevel sl)) return;
        BaseCoreBlockEntity core = getLinkedCore();
        if (core == null) {
            core = BaseCoreRegistry.findNearestCore(sl, worldPosition, 16.0D);
            if (core != null) setCorePos(core.getBlockPos());
        }
        if (core != null && !core.isOwnerOrAlly(player.getUUID()) && !player.isCreative()) {
            player.displayClientMessage(Component.literal("§cНет доступа к Узлу охлаждения!"), true);
            return;
        }
        if (player.isShiftKeyDown()) {
            toggleHeatingMode(player);
            return;
        }
        if (player instanceof ServerPlayer sp) {
            sp.openMenu(this, worldPosition);
        }
    }

    public void handleAction(ServerPlayer sp, int actionId) {
        BaseCoreBlockEntity core = getLinkedCore();
        if (core != null && !core.isOwnerOrAlly(sp.getUUID()) && !sp.isCreative()) {
            sp.displayClientMessage(Component.literal("§cНет прав доступа!"), true);
            return;
        }
        if (actionId == 1) {
            toggleHeatingMode(sp);
            return;
        }
        if (actionId == 0 && level instanceof ServerLevel sl) {
            // Dismantle indestructible unit via terminal
            sp.closeContainer();
            disassembleMultiblock();
            sl.removeBlock(worldPosition, false);
            sl.playSound(null, worldPosition, SoundEvents.BEACON_DEACTIVATE, SoundSource.BLOCKS, 0.9F, 1.2F);
            sp.displayClientMessage(Component.literal("§b[Узел охлаждения] §aДемонтирован."), true);
        }
    }

    public static void tickServer(Level level, BlockPos pos, BlockState state, CoreCoolingUnitBlockEntity unit) {
        if (!(level instanceof ServerLevel sl)) return;

        // Process fluid container in slot 0 -> output empty container to slot 1
        ItemStack in = unit.bucketSlots.getItem(0);
        if (!in.isEmpty() && unit.fluidTank.getSpace() > 0) {
            var itemFluid = in.getCapability(Capabilities.FluidHandler.ITEM);
            if (itemFluid != null) {
                FluidActionResult res = FluidUtil.tryEmptyContainer(in, unit.fluidTank, unit.fluidTank.getSpace(), null, true);
                if (res.isSuccess()) {
                    ItemStack resultStack = res.getResult();
                    ItemStack out = unit.bucketSlots.getItem(1);
                    if (out.isEmpty()) {
                        unit.bucketSlots.setItem(0, ItemStack.EMPTY);
                        unit.bucketSlots.setItem(1, resultStack);
                    } else if (ItemStack.isSameItemSameComponents(out, resultStack) && out.getCount() + resultStack.getCount() <= out.getMaxStackSize()) {
                        unit.bucketSlots.setItem(0, ItemStack.EMPTY);
                        out.grow(resultStack.getCount());
                    }
                    unit.markDirtyAndSync();
                }
            }
        }

        BaseCoreBlockEntity core = unit.getLinkedCore();
        if (core == null && sl.getGameTime() % 20L == 0L) {
            core = BaseCoreRegistry.findNearestCore(sl, pos, 16.0D);
            if (core != null) unit.setCorePos(core.getBlockPos());
        }

        boolean activeNow = false;
        if (unit.heatingMode) {
            // Bunker Heating Mode: recuperate excess Core heat to warm allied players inside the dome (zero extra fuel)
            if (core != null && core.isGeneratingHeat()) {
                activeNow = true;
                if (sl.getGameTime() % 10L == 0L) {
                    float heatStrength = Math.max(0.35F, Math.min(1.0F, core.getOverheatProgress() / 100.0F));
                    core.applyThermalRecuperation(sl, heatStrength);
                    sl.sendParticles(ParticleTypes.FLAME, pos.getX() + 0.5D, pos.getY() + 1.15D, pos.getZ() + 0.5D,
                            2, 0.25, 0.15, 0.25, 0.01);
                }
            }
        } else {
            // Cryo Mode: maximum cooling using water / tfmg:cooling_fluid
            boolean shouldCool = core != null && !core.isInoperable()
                    && (core.getOverheatProgress() > 0.0F || core.getOverheatCooldownTicks() > 0)
                    && unit.fluidTank.getFluidAmount() >= 5;

            if (core != null && !core.isInoperable()
                    && (core.getOverheatProgress() > 15.0F || core.getOverheatCooldownTicks() > 0)
                    && unit.fluidTank.getFluidAmount() < 5
                    && sl.getGameTime() - unit.lastDryWarnTick >= 1200L) {
                unit.lastDryWarnTick = sl.getGameTime();
                SelfDestructSequence.broadcastVoice(sl, pos, 64.0D, "basenexus.sd.voice.diag_coolant_dry");
            }

            if (shouldCool) {
                activeNow = true;
                if (sl.getGameTime() % 20L == 0L) {
                    com.basenexus.event.NexusAdvancements.grantNearby(sl, pos, 24.0D, "cooling_online");
                }
                int kind = unit.getFluidKind();
                unit.fluidTank.drain(5, IFluidHandler.FluidAction.EXECUTE);
                if (kind == 2) {
                    core.applyActiveCooling(0.45F, 2); // TFMG cooling_fluid: ~4x cooling
                } else {
                    core.applyActiveCooling(0.22F, 1); // Water: ~2.5x cooling
                }
                if (sl.getGameTime() % 8L == 0L) {
                    sl.sendParticles(ParticleTypes.CLOUD, pos.getX() + 0.5D, pos.getY() + 1.2D, pos.getZ() + 0.5D,
                            2, 0.35, 0.2, 0.35, 0.02);
                }
            }
        }

        if (unit.coolingActive != activeNow) {
            unit.coolingActive = activeNow;
            unit.markDirtyAndSync();
        }
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "cooling_ctrl", 4, state ->
                state.setAndContinue(coolingActive ? ANIM_ACTIVE : ANIM_IDLE)));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }

    public void markDirtyAndSync() {
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        fluidTank.writeToNBT(registries, tag);
        ContainerHelper.saveAllItems(tag, bucketSlots.getItems(), registries);
        if (corePos != null) {
            tag.putInt("CoreX", corePos.getX());
            tag.putInt("CoreY", corePos.getY());
            tag.putInt("CoreZ", corePos.getZ());
        }
        tag.putBoolean("CoolingActive", coolingActive);
        tag.putBoolean("HeatingMode", heatingMode);
        MultiblockHelper.saveDummies(tag, dummyPositions);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        fluidTank.readFromNBT(registries, tag);
        ContainerHelper.loadAllItems(tag, bucketSlots.getItems(), registries);
        if (tag.contains("CoreX")) {
            corePos = new BlockPos(tag.getInt("CoreX"), tag.getInt("CoreY"), tag.getInt("CoreZ"));
        } else {
            corePos = null;
        }
        coolingActive = tag.getBoolean("CoolingActive");
        heatingMode = tag.getBoolean("HeatingMode");
        MultiblockHelper.loadDummies(tag, dummyPositions);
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
    public Component getDisplayName() {
        return Component.translatable("container.basenexus.core_cooling_unit");
    }

    @Nullable
    @Override
    public AbstractContainerMenu createMenu(int id, Inventory inv, Player player) {
        return new CoreCoolingUnitMenu(id, inv, this);
    }
}
