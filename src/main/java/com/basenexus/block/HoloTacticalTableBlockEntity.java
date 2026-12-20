package com.basenexus.block;

import com.basenexus.BaseNexusMod;
import com.basenexus.entity.NexusDroneEntity;
import com.basenexus.menu.TacticalTableMenu;
import com.basenexus.network.NexusPackets;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.network.PacketDistributor;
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

    // JTAC artillery telemetry
    private boolean jtacActive = false;
    private BlockPos jtacTargetPos = BlockPos.ZERO;
    private float jtacAzimuth = 0.0F;
    private float jtacPitch = 0.0F;
    private int jtacDistance = 0;
    private int jtacDeltaY = 0;
    private String jtacLabel = "";

    public final ContainerData dataAccess = new ContainerData() {
        @Override
        public int get(int idx) {
            BaseCoreBlockEntity core = findLinkedCore();
            return switch (idx) {
                case 0 -> core != null ? 1 : 0;
                case 1 -> core != null ? core.getTier() : 0;
                case 2 -> core != null ? Math.round(core.getShieldHp()) & 0xFFFF : 0;
                case 3 -> core != null ? Math.round(core.getMaxShieldHp()) & 0xFFFF : 1;
                case 4 -> core != null ? core.getEnergyStored() & 0xFFFF : 0;
                case 5 -> core != null ? core.getShieldRadius() : 0;
                case 6 -> core != null ? core.getShieldShapeMode() : 0;
                case 7 -> core != null && core.isStealthActive() ? 1 : 0;
                case 8 -> core != null && core.isShieldActive() ? 1 : 0;
                case 9 -> core != null && core.isMiniDomeActive() ? 1 : 0;
                case 10 -> countLinkedGates(core);
                case 11 -> core != null ? Math.round(core.getShieldHp()) >>> 16 : 0;
                case 12 -> core != null ? Math.round(core.getMaxShieldHp()) >>> 16 : 0;
                case 13 -> core != null ? core.getEnergyStored() >>> 16 : 0;
                default -> 0;
            };
        }

        @Override
        public void set(int idx, int val) {}

        @Override
        public int getCount() { return 14; }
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
            BaseCoreBlockEntity core = findLinkedCore();
            if (core != null && !core.isOwnerOrAlly(sp.getUUID()) && !sp.isCreative()) {
                sp.displayClientMessage(Component.literal("§cДоступ запрещён: вы не союзник этого Ядра!"), true);
                return InteractionResult.FAIL;
            }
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
            case 4 -> core.handleAction(sp, 4); // Stealth toggle
            case 5 -> setAllGates(core, true, true, sp, "§aВсе шлюзы открыты");
            case 6 -> setAllGates(core, false, true, sp, "§eВсе шлюзы закрыты");
            case 7 -> setAllGates(core, false, false, sp, "§cВсе шлюзы заблокированы (ручной режим)");
            case 8 -> core.handleAction(sp, 5); // Overdrive
            case 9 -> core.handleAction(sp, 7); // Emergency Mini-Dome
            case 10 -> core.handleAction(sp, 0); // Toggle main shield
            case 11 -> enterOverwatchMode(sp, core);
        }
    }

    private void enterOverwatchMode(ServerPlayer sp, BaseCoreBlockEntity core) {
        if (!(level instanceof ServerLevel sl)) return;
        double scanR = Math.max(128.0D, core.getShieldRadius() + 96.0D);
        AABB box = new AABB(core.getBlockPos()).inflate(scanR);
        List<NexusDroneEntity> drones = sl.getEntitiesOfClass(NexusDroneEntity.class, box,
                d -> d.isAlive() && !d.isArkEvacActive()
                        && (!d.isOverwatchControlled() || sp.getUUID().equals(d.getOverwatchOperator())));
        if (drones.isEmpty()) {
            sp.displayClientMessage(Component.translatable("message.basenexus.overwatch.no_drone"), true);
            return;
        }
        NexusDroneEntity chosen = drones.stream()
                .min((a, b) -> Double.compare(a.distanceToSqr(worldPosition.getCenter()), b.distanceToSqr(worldPosition.getCenter())))
                .orElse(drones.get(0));
        chosen.setOverwatchOperator(sp.getUUID(), worldPosition);
        PacketDistributor.sendToPlayer(sp, new NexusPackets.OverwatchSyncPayload(
                true, chosen.getId(), core.getBlockPos(), worldPosition,
                chosen.getSpotlightCooldown(), chosen.getDropCooldown(), chosen.getPulseCooldown()
        ));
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

    public boolean isJtacActive() { return jtacActive; }
    public BlockPos getJtacTargetPos() { return jtacTargetPos; }
    public float getJtacAzimuth() { return jtacAzimuth; }
    public float getJtacPitch() { return jtacPitch; }
    public int getJtacDistance() { return jtacDistance; }
    public int getJtacDeltaY() { return jtacDeltaY; }
    public String getJtacLabel() { return jtacLabel; }

    public void setJtacSolution(BlockPos targetPos, float azimuth, float pitch, int distance, int deltaY, String label) {
        this.jtacActive = true;
        this.jtacTargetPos = targetPos.immutable();
        this.jtacAzimuth = azimuth;
        this.jtacPitch = pitch;
        this.jtacDistance = distance;
        this.jtacDeltaY = deltaY;
        this.jtacLabel = label != null ? label : "";
        setChanged();
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        MultiblockHelper.saveDummies(tag, dummyPositions);
        tag.putBoolean("JtacActive", jtacActive);
        if (jtacActive) {
            tag.putLong("JtacPos", jtacTargetPos.asLong());
            tag.putFloat("JtacAz", jtacAzimuth);
            tag.putFloat("JtacPit", jtacPitch);
            tag.putInt("JtacDist", jtacDistance);
            tag.putInt("JtacDy", jtacDeltaY);
            tag.putString("JtacLbl", jtacLabel);
        }
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        MultiblockHelper.loadDummies(tag, dummyPositions);
        jtacActive = tag.getBoolean("JtacActive");
        if (jtacActive) {
            jtacTargetPos = BlockPos.of(tag.getLong("JtacPos"));
            jtacAzimuth = tag.getFloat("JtacAz");
            jtacPitch = tag.getFloat("JtacPit");
            jtacDistance = tag.getInt("JtacDist");
            jtacDeltaY = tag.getInt("JtacDy");
            jtacLabel = tag.getString("JtacLbl");
        }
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
