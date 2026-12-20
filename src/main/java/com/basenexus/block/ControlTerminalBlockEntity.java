package com.basenexus.block;

import com.basenexus.BaseNexusMod;
import com.basenexus.item.BaseModuleItem;
import com.basenexus.menu.ControlTerminalMenu;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import software.bernie.geckolib.animatable.GeoBlockEntity;
import software.bernie.geckolib.animatable.instance.AnimatableInstanceCache;
import software.bernie.geckolib.animation.AnimatableManager;
import software.bernie.geckolib.animation.AnimationController;
import software.bernie.geckolib.animation.RawAnimation;
import software.bernie.geckolib.util.GeckoLibUtil;

import javax.annotation.Nullable;

public class ControlTerminalBlockEntity extends BlockEntity implements GeoBlockEntity, MenuProvider {
    public static final double LINK_RADIUS = 5.5D;
    private static final RawAnimation ANIM_IDLE = RawAnimation.begin().thenLoop("animation.control_terminal.idle");
    private final AnimatableInstanceCache cache = GeckoLibUtil.createInstanceCache(this);

    public ControlTerminalBlockEntity(BlockPos pos, BlockState state) {
        super(BaseNexusMod.CONTROL_TERMINAL_BE.get(), pos, state);
    }

    @Nullable
    public BaseCoreBlockEntity findLinkedCore() {
        if (level == null) return null;
        return BaseCoreRegistry.findNearestCore(level, worldPosition, LINK_RADIUS);
    }

    public void handleTerminalAction(ServerPlayer sp, int actionId) {
        BaseCoreBlockEntity core = findLinkedCore();
        if (core == null) {
            sp.displayClientMessage(Component.literal("§c[Терминал] Ядро не найдено в радиусе 5 блоков!"), true);
            return;
        }
        handleCoreAction(sp, core, actionId);
    }

    public static void handleCoreAction(ServerPlayer sp, BaseCoreBlockEntity core, int actionId) {
        if (!core.isOwnerOrAlly(sp.getUUID()) && !sp.isCreative()) {
            sp.displayClientMessage(Component.literal("§cДоступ запрещён: вы не союзник этого Ядра!"), true);
            return;
        }

        switch (actionId) {
            case 1 -> { core.setShieldShapeMode(0); sp.displayClientMessage(Component.literal("§b[Терминал] Режим щита: §fСфера"), true); }
            case 2 -> { core.setShieldShapeMode(1); sp.displayClientMessage(Component.literal("§b[Терминал] Режим щита: §fКуб"), true); }
            case 3 -> { core.setShieldShapeMode(2); sp.displayClientMessage(Component.literal("§b[Терминал] Режим щита: §fКонтур"), true); }
            case 5 -> setAllLinkedGates(sp, core, true, false);
            case 6 -> setAllLinkedGates(sp, core, false, false);
            case 7 -> setAllLinkedGates(sp, core, false, true);
            case 8 -> core.handleAction(sp, 6); // Strict wall toggle
            case 10 -> core.handleAction(sp, 0); // Shield On/Off
            case 11 -> {
                if (sp.level() instanceof ServerLevel sl) {
                    int moved = core.expelNonAllies(sl);
                    core.sendTerminalSync(sp);
                    sp.displayClientMessage(Component.literal("§b[Периметр] §fВыброшено врагов из купола: §e" + moved), true);
                }
            }
            case 12 -> core.sendTerminalSync(sp); // Refresh tactical radar
            case 15 -> sp.displayClientMessage(Component.literal("§c[Терминал] Ручной ремонт отключён — используйте Ремкомплект Ядра или модуль Нано-ремонта."), true);
            case 16 -> {
                core.setSiegeMode(!core.isSiegeMode());
                if (core.isSiegeMode()) {
                    sp.displayClientMessage(Component.literal(core.hasModule(BaseModuleItem.ModuleType.OVERDRIVE)
                            ? "§c[Осада: Овердрайв] §aВКЛ (+80% реген, +40% скоростр. турелей, скачок FE, нагрев реактора!)"
                            : "§6[Осадный режим] §aВКЛ (+35% броня щита, шлюзы заблокированы, без перегрева)"), true);
                } else {
                    sp.displayClientMessage(Component.literal("§6[Осадный режим] §7ВЫКЛ"), true);
                }
            }
            case 17 -> {
                if (sp.level() instanceof ServerLevel sl) {
                    core.triggerBioPurge(sl, sp);
                }
            }
            case 18 -> {
                // #6 SOS Evacuator extraction via PDA/Terminal
                if (sp.level() instanceof ServerLevel sl) {
                    boolean rescued = com.basenexus.block.DroneHangarBlockEntity.dispatchSosEvacuator(sl, core, sp);
                    if (!rescued) {
                        sp.displayClientMessage(Component.literal("§e[SOS] Нет активного Ангара T3 с дроном-Эвакуатором!"), true);
                    }
                }
            }
            case 19 -> {
                core.setSarcophagusActive(!core.isSarcophagusActive());
            }
            case 40 -> core.triggerSelfDestruct(sp);
            case 41 -> core.abortSelfDestruct(sp);
            case 50 -> core.toggleCircuit(PowerCircuit.SHIELD, sp);
            case 51 -> core.toggleCircuit(PowerCircuit.DEFENSE, sp);
            case 52 -> core.toggleCircuit(PowerCircuit.CLIMATE, sp);
            case 53 -> core.toggleCircuit(PowerCircuit.INDUSTRY, sp);
            case 54 -> core.flipBreaker(1, sp);
            case 55 -> core.flipBreaker(2, sp);
            case 56 -> {
                core.setSilentRunningActive(!core.isSilentRunningActive());
                sp.displayClientMessage(Component.literal(core.isSilentRunningActive()
                        ? "§b[Тихий ход] §aВКЛ (снижена сигнатура щита, -20% реген щита)"
                        : "§b[Тихий ход] §7ВЫКЛ"), true);
            }
            default -> {
                BaseModuleItem.ModuleType[] types = BaseModuleItem.ModuleType.values();
                if (actionId >= 20 && actionId < 20 + types.length) {
                    core.toggleModule(types[actionId - 20], sp);
                }
            }
        }
    }

    private static void setAllLinkedGates(ServerPlayer sp, BaseCoreBlockEntity core, boolean open, boolean lock) {
        if (sp.level() == null) return;
        int count = 0;
        for (ShieldGateBlockEntity gate : BaseCoreRegistry.getGates(sp.level())) {
            if (core.getBlockPos().equals(gate.getCorePos())) {
                gate.setAutoModeRemote(!lock && !open);
                gate.setOpenRemote(open);
                count++;
            }
        }
        String label = lock ? "§cЗАБЛОКИРОВАНЫ" : (open ? "§aОТКРЫТЫ" : "§eАВТО-РЕЖИМ");
        sp.displayClientMessage(Component.literal("§b[Терминал] Шлюзы (" + count + "): " + label), true);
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
    public Component getDisplayName() {
        return Component.translatable("container.basenexus.control_terminal");
    }

    @Nullable
    @Override
    public AbstractContainerMenu createMenu(int id, Inventory inv, Player player) {
        BaseCoreBlockEntity core = findLinkedCore();
        return new ControlTerminalMenu(id, inv, core, false);
    }
}
