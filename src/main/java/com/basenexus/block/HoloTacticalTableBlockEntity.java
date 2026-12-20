package com.basenexus.block;

import com.basenexus.BaseNexusMod;
import com.basenexus.menu.TacticalTableMenu;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import software.bernie.geckolib.animatable.GeoBlockEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

public class HoloTacticalTableBlockEntity extends BlockEntity implements GeoBlockEntity, MenuProvider, IMultiblockMaster {
    private static final RawAnimation ANIM_IDLE = RawAnimation.begin().thenLoop("animation.holo_tactical_table.idle");
    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    private final List<BlockPos> dummyPositions = new ArrayList<>();
    private boolean disassembling = false;

    public final ContainerData dataAccess = new ContainerData() {
        @Override
        public int get(int idx) {
            BaseCoreBlockEntity core = findLinkedCore();
            return switch (idx) {
                case 0 -> core != null ? 1 : 0;
                case 1 -> core != null ? core.getTier() : 0;
                case 2 -> core != null ? Math.round(core.getShieldHp()) : 0;
                case 3 -> core != null ? Math.round(core.getMaxShieldHp()) : 1;
                case 4 -> core != null ? core.getEnergyStored() : 0;
                case 5 -> core != null ? core.getShieldRadius() : 0;
                case 6 -> core != null ? core.getShieldShapeMode() : 0;
                case 7 -> core != null && core.isStealthActive() ? 1 : 0;
                case 8 -> core != null && core.isShieldActive() ? 1 : 0;
                case 9 -> core != null && core.isMiniDomeActive() ? 1 : 0;
                case 10 -> countLinkedGates(core);
                default -> 0;
            };
        }

        @Override
        public void set(int idx, int val) {}

        @Override
        public int getCount() { return 11; }
    };

    public HoloTacticalTableBlockEntity(BlockPos pos, BlockState state) {
        super(BaseNexusMod.HOLO_TABLE_BE.get(), pos, state);
    }

    public void assembleMultiblock() {
        if (!(level instanceof ServerLevel sl)) return;
        MultiblockHelper.assembleBox(sl, worldPosition, dummyPositions, 1, 0, 0, 1);
        setChanged();
    }

    public void disassembleMultiblock() {
        if (!(level instanceof ServerLevel sl) || disassembling) return;
        disassembling = true;
        try {
            MultiblockHelper.disassembleBox(sl, dummyPositions);
        } finally {
            disassembling = false;
        }
    }

    @Override
    public InteractionResult onDummyUseWithoutItem(Player player, BlockHitResult hit) {
        if (!level.isClientSide && player instanceof ServerPlayer sp) {
            sp.openMenu(this, worldPosition);
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public void onDummyBroken(BlockPos dummyPos) {
        if (disassembling || !(level instanceof ServerLevel sl)) return;
        if (dummyPositions.contains(dummyPos)) {
            disassembleMultiblock();
            sl.destroyBlock(worldPosition, true);
        }
    }

    @Nullable
    public BaseCoreBlockEntity findLinkedCore() {
        if (level == null) return null;
        return PowerPylonBlockEntity.findReachableCore(level, worldPosition);
    }

    private int countLinkedGates(@Nullable BaseCoreBlockEntity core) {
        if (level == null || core == null) return 0;
        int c = 0;
        for (ShieldGateBlockEntity gate : BaseCoreRegistry.getGates(level)) {
            if (core.getBlockPos().equals(gate.getCorePos())) c++;
        }
        return c;
    }

    public void handleTacticalAction(ServerPlayer sp, int actionId) {
        BaseCoreBlockEntity core = findLinkedCore();
        if (core == null) {
            sp.displayClientMessage(Component.literal("§c[Тактический стол] Ядро не найдено в радиусе действия!"), true);
            return;
        }
        if (!core.isOwnerOrAlly(sp.getUUID()) && !sp.isCreative()) {
            sp.displayClientMessage(Component.literal("§cДоступ запрещён: вы не союзник этого Ядра!"), true);
            return;
        }

        switch (actionId) {
            case 1 -> { core.setShieldShapeMode(0); sp.displayClientMessage(Component.literal("§b[Стол] Режим щита: §fСфера"), true); }
            case 2 -> { core.setShieldShapeMode(1); sp.displayClientMessage(Component.literal("§b[Стол] Режим щита: §fКуб"), true); }
            case 3 -> { core.setShieldShapeMode(2); sp.displayClientMessage(Component.literal("§b[Стол] Режим щита: §fКонтур"), true); }
            case 4 -> core.handleAction(sp, 5); // Stealth toggle
            case 5 -> setAllGates(core, true, true, sp, "§aВсе шлюзы открыты");
            case 6 -> setAllGates(core, false, true, sp, "§eВсе шлюзы закрыты");
            case 7 -> setAllGates(core, false, false, sp, "§cВсе шлюзы заблокированы (ручной режим)");
            case 8 -> core.handleAction(sp, 2); // Overdrive
            case 9 -> core.handleAction(sp, 1); // Emergency Mini-Dome
            case 10 -> core.handleAction(sp, 0); // Toggle main shield
        }
    }

    private void setAllGates(BaseCoreBlockEntity core, boolean open, boolean auto, ServerPlayer sp, String msg) {
        if (level == null) return;
        int count = 0;
        for (ShieldGateBlockEntity gate : BaseCoreRegistry.getGates(level)) {
            if (core.getBlockPos().equals(gate.getCorePos())) {
                gate.setAutoModeRemote(auto);
                gate.setOpenRemote(open);
                count++;
            }
        }
        sp.displayClientMessage(Component.literal("§b[Стол] " + msg + " §7(" + count + ")"), true);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        MultiblockHelper.saveDummies(tag, dummyPositions);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        MultiblockHelper.loadDummies(tag, dummyPositions);
    }

    @Override
    public void registerControllers(AnimatableManager.ControllerRegistrar controllers) {
        controllers.add(new AnimationController<>(this, "ctrl", 5, s -> s.setAndContinue(ANIM_IDLE)));
    }

    @Override
    public AnimatableInstanceCache getAnimatableInstanceCache() {
        return cache;
    }

    @Override
    public Component getDisplayName() {
        return Component.translatable("block.basenexus.holo_tactical_table");
    }

    @Nullable
    @Override
    public AbstractContainerMenu createMenu(int id, Inventory inv, Player player) {
        return new TacticalTableMenu(id, inv, this);
    }
}
