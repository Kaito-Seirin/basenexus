package com.basenexus.compat.jade;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.BaseCoreBlock;
import com.basenexus.block.BaseCoreBlockEntity;
import com.basenexus.block.CoreCoolingUnitBlock;
import com.basenexus.block.CoreCoolingUnitBlockEntity;
import com.basenexus.block.DieselAtsControllerBlock;
import com.basenexus.block.DieselAtsControllerBlockEntity;
import com.basenexus.block.NexusDummyBlock;
import com.basenexus.block.NexusDummyBlockEntity;
import com.basenexus.block.OutpostNodeBlock;
import com.basenexus.block.OutpostNodeBlockEntity;
import com.basenexus.block.OutpostTeleporterBlock;
import com.basenexus.block.OutpostTeleporterBlockEntity;
import com.basenexus.block.PowerCircuit;
import com.basenexus.block.PowerRelayPoleBlock;
import com.basenexus.block.PowerRelayPoleBlockEntity;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.energy.IEnergyStorage;
import net.neoforged.neoforge.fluids.FluidStack;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.IBlockComponentProvider;
import snownee.jade.api.IServerDataProvider;
import snownee.jade.api.ITooltip;
import snownee.jade.api.IWailaClientRegistration;
import snownee.jade.api.IWailaCommonRegistration;
import snownee.jade.api.IWailaPlugin;
import snownee.jade.api.WailaPlugin;
import snownee.jade.api.config.IPluginConfig;

/**
 * Optional Jade (15.11.0+neoforge) HUD tooltip plugin for BaseNexus.
 * Loaded automatically by Jade when present; zero hard runtime dependency or client-only imports.
 */
@WailaPlugin
public class BaseNexusJadePlugin implements IWailaPlugin {
    private static final ResourceLocation UID_CORE = ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "jade_core");
    private static final ResourceLocation UID_DUMMY = ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "jade_dummy");
    private static final ResourceLocation UID_OUTPOST = ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "jade_outpost");
    private static final ResourceLocation UID_TELEPORTER = ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "jade_teleporter");
    private static final ResourceLocation UID_POLE = ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "jade_pole");
    private static final ResourceLocation UID_COOLING = ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "jade_cooling");
    private static final ResourceLocation UID_ATS = ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "jade_ats");

    @Override
    public void register(IWailaCommonRegistration reg) {
        reg.registerBlockDataProvider(CoreProvider.INSTANCE, BaseCoreBlockEntity.class);
        reg.registerBlockDataProvider(DummyProvider.INSTANCE, NexusDummyBlockEntity.class);
        reg.registerBlockDataProvider(OutpostProvider.INSTANCE, OutpostNodeBlockEntity.class);
        reg.registerBlockDataProvider(TeleporterProvider.INSTANCE, OutpostTeleporterBlockEntity.class);
        reg.registerBlockDataProvider(PoleProvider.INSTANCE, PowerRelayPoleBlockEntity.class);
        reg.registerBlockDataProvider(CoolingProvider.INSTANCE, CoreCoolingUnitBlockEntity.class);
        reg.registerBlockDataProvider(AtsProvider.INSTANCE, DieselAtsControllerBlockEntity.class);
    }

    @Override
    public void registerClient(IWailaClientRegistration reg) {
        reg.registerBlockComponent(CoreProvider.INSTANCE, BaseCoreBlock.class);
        reg.registerBlockComponent(DummyProvider.INSTANCE, NexusDummyBlock.class);
        reg.registerBlockComponent(OutpostProvider.INSTANCE, OutpostNodeBlock.class);
        reg.registerBlockComponent(TeleporterProvider.INSTANCE, OutpostTeleporterBlock.class);
        reg.registerBlockComponent(PoleProvider.INSTANCE, PowerRelayPoleBlock.class);
        reg.registerBlockComponent(CoolingProvider.INSTANCE, CoreCoolingUnitBlock.class);
        reg.registerBlockComponent(AtsProvider.INSTANCE, DieselAtsControllerBlock.class);
    }

    private static void writeCoreData(CompoundTag tag, BaseCoreBlockEntity core) {
        tag.putString("UnifiedKind", "CORE");
        tag.putInt("Tier", core.getTier());
        tag.putInt("Hp", Math.round(core.getCoreHp()));
        tag.putInt("MaxHp", Math.round(core.getMaxCoreHp()));
        tag.putInt("Shield", Math.round(core.getShieldHp()));
        tag.putInt("MaxShield", Math.round(core.getMaxShieldHp()));
        tag.putInt("Fe", core.getEnergyStored());
        tag.putInt("MaxFe", core.getMaxEnergy());
        tag.putInt("Heat", Math.round(core.getOverheatProgress()));
        tag.putInt("Load", core.getLoadPercent());
        tag.putBoolean("Blackout", core.isBlackoutActive());
        tag.putBoolean("Broken", core.isBroken());
        tag.putBoolean("Destroyed", core.isDestroyed());
        tag.putBoolean("Siege", core.isSiegeMode());
        tag.putBoolean("Overdrive", core.isOverdriveSiege());
        tag.putBoolean("Stealth", core.isStealthActive());
        tag.putBoolean("ClimateOn", core.isCircuitEnabled(PowerCircuit.CLIMATE));
    }

    private static void appendCoreTooltip(ITooltip tooltip, CompoundTag d) {
        if (!d.contains("Tier")) return;
        int tier = d.getInt("Tier");
        String stateKey = d.getBoolean("Destroyed") ? "tooltip.basenexus.jade.state.destroyed"
                : d.getBoolean("Broken") ? "tooltip.basenexus.jade.state.broken"
                : d.getBoolean("Blackout") ? "tooltip.basenexus.jade.state.blackout"
                : d.getBoolean("Overdrive") ? "tooltip.basenexus.jade.state.overdrive"
                : d.getBoolean("Siege") ? "tooltip.basenexus.jade.state.siege"
                : d.getBoolean("Stealth") ? "tooltip.basenexus.jade.state.stealth"
                : "tooltip.basenexus.jade.state.online";
        tooltip.add(Component.translatable("block.basenexus.base_core.tier", tier));
        tooltip.add(Component.translatable("tooltip.basenexus.jade.core_header",
                tier, Component.translatable(stateKey), d.getInt("Hp"), d.getInt("MaxHp")));
        tooltip.add(Component.translatable("tooltip.basenexus.jade.core_stats",
                d.getInt("Shield"), d.getInt("MaxShield"), d.getInt("Fe"), d.getInt("MaxFe")));
        int heat = d.getInt("Heat");
        int load = d.getInt("Load");
        if (heat > 0 || load > 0) {
            tooltip.add(Component.translatable("tooltip.basenexus.jade.core_thermal", heat, load));
        }
        if (!d.getBoolean("ClimateOn")) {
            tooltip.add(Component.translatable("tooltip.basenexus.jade.climate_off"));
        }
    }

    private static void writeOutpostData(CompoundTag tag, OutpostNodeBlockEntity node) {
        tag.putString("UnifiedKind", "OUTPOST");
        tag.putBoolean("Corrupted", node.isCorrupted());
        tag.putBoolean("Active", node.isActive());
        tag.putString("Owner", node.getOwnerName());
        tag.putInt("MiniR", node.getMiniShieldRadius());
        tag.putBoolean("MiniShieldOn", node.isMiniShieldActive());
        tag.putInt("MiniShieldHp", Math.round(node.getMiniShieldHp()));
        tag.putInt("MiniShieldMax", Math.round(node.getMaxMiniShieldHp()));
        tag.putInt("Fe", node.getEnergyStored());
        tag.putInt("MaxFe", node.getMaxEnergy());
        tag.putInt("Relics", node.getLinkedRelicCount());
        tag.putInt("Turrets", node.getLinkedTurretCount());
        tag.putInt("DropSec", node.getSupplyDropRemainingSeconds());
    }

    private static void appendOutpostTooltip(ITooltip tooltip, CompoundTag d) {
        if (!d.contains("MiniR")) return;
        boolean corrupted = d.getBoolean("Corrupted");
        tooltip.add(Component.translatable(corrupted
                ? "block.basenexus.outpost_node.corrupted"
                : "block.basenexus.outpost_node"));
        if (corrupted) {
            tooltip.add(Component.translatable("tooltip.basenexus.jade.outpost_corrupted"));
            return;
        }
        String statusKey = d.getBoolean("Active")
                ? "tooltip.basenexus.jade.outpost_active"
                : "tooltip.basenexus.jade.outpost_unclaimed";
        tooltip.add(Component.translatable(statusKey, d.getString("Owner")));
        tooltip.add(Component.translatable("tooltip.basenexus.jade.outpost_shield",
                d.getInt("MiniR"), d.getInt("MiniShieldHp"), d.getInt("MiniShieldMax"),
                d.getInt("Fe"), d.getInt("MaxFe")));
        tooltip.add(Component.translatable("tooltip.basenexus.jade.outpost_links",
                d.getInt("Relics"), d.getInt("Turrets"), d.getInt("DropSec")));
    }

    private enum CoreProvider implements IBlockComponentProvider, IServerDataProvider<BlockAccessor> {
        INSTANCE;

        @Override
        public ResourceLocation getUid() {
            return UID_CORE;
        }

        @Override
        public void appendServerData(CompoundTag tag, BlockAccessor acc) {
            if (acc.getBlockEntity() instanceof BaseCoreBlockEntity core) {
                writeCoreData(tag, core);
            }
        }

        @Override
        public void appendTooltip(ITooltip tooltip, BlockAccessor acc, IPluginConfig cfg) {
            appendCoreTooltip(tooltip, acc.getServerData());
        }
    }

    private enum DummyProvider implements IBlockComponentProvider, IServerDataProvider<BlockAccessor> {
        INSTANCE;

        @Override
        public ResourceLocation getUid() {
            return UID_DUMMY;
        }

        @Override
        public void appendServerData(CompoundTag tag, BlockAccessor acc) {
            if (!(acc.getBlockEntity() instanceof NexusDummyBlockEntity dummy)) return;
            tag.putString("DummyRole", dummy.getRole().name());
            tag.putString("DummyFacing", dummy.getPortFacing().getSerializedName());
            BlockEntity master = dummy.getMasterBlockEntity();
            if (master instanceof BaseCoreBlockEntity core) {
                writeCoreData(tag, core);
            } else if (master instanceof OutpostNodeBlockEntity node) {
                writeOutpostData(tag, node);
            } else if (master instanceof PowerRelayPoleBlockEntity pole) {
                tag.putString("UnifiedKind", "POLE");
                IEnergyStorage es = pole.getEnergyStorage();
                tag.putString("PoleTier", pole.getTier().name());
                tag.putInt("Fe", es.getEnergyStored());
                tag.putInt("MaxFe", es.getMaxEnergyStored());
                tag.putInt("Overload", pole.getOverloadPct());
                tag.putInt("TripCd", (pole.getTrippedCooldownTicks() + 19) / 20);
            }
        }

        @Override
        public void appendTooltip(ITooltip tooltip, BlockAccessor acc, IPluginConfig cfg) {
            CompoundTag d = acc.getServerData();
            String kind = d.getString("UnifiedKind");
            if ("CORE".equals(kind)) {
                appendCoreTooltip(tooltip, d);
            } else if ("OUTPOST".equals(kind)) {
                appendOutpostTooltip(tooltip, d);
            } else if ("POLE".equals(kind)) {
                tooltip.add(Component.literal("§e" + d.getString("PoleTier") + " §7| §fFE: §e"
                        + d.getInt("Fe") + "/" + d.getInt("MaxFe")));
            }
            if (d.contains("DummyRole")) {
                NexusDummyBlockEntity.DummyRole role = NexusDummyBlockEntity.DummyRole.fromString(d.getString("DummyRole"));
                tooltip.add(Component.translatable("tooltip.basenexus.jade.dummy_port",
                        Component.translatable(role.getTranslationKey()),
                        d.getString("DummyFacing").toUpperCase()));
            }
        }
    }

    private enum OutpostProvider implements IBlockComponentProvider, IServerDataProvider<BlockAccessor> {
        INSTANCE;

        @Override
        public ResourceLocation getUid() {
            return UID_OUTPOST;
        }

        @Override
        public void appendServerData(CompoundTag tag, BlockAccessor acc) {
            if (acc.getBlockEntity() instanceof OutpostNodeBlockEntity node) {
                writeOutpostData(tag, node);
            }
        }

        @Override
        public void appendTooltip(ITooltip tooltip, BlockAccessor acc, IPluginConfig cfg) {
            appendOutpostTooltip(tooltip, acc.getServerData());
        }
    }

    private enum TeleporterProvider implements IBlockComponentProvider, IServerDataProvider<BlockAccessor> {
        INSTANCE;

        @Override
        public ResourceLocation getUid() {
            return UID_TELEPORTER;
        }

        @Override
        public void appendServerData(CompoundTag tag, BlockAccessor acc) {
            if (acc.getBlockEntity() instanceof OutpostTeleporterBlockEntity tp) {
                tag.putString("NetId", tp.getNetworkId());
                tag.putBoolean("Paired", tp.isPaired());
                tag.putInt("Fe", tp.getEnergyStored());
                tag.putInt("MaxFe", tp.getMaxEnergy());
                tag.putInt("SpinSec", (tp.getSpinupTicks() + 19) / 20);
                tag.putInt("CdSec", (tp.getCooldownTicks() + 19) / 20);
            }
        }

        @Override
        public void appendTooltip(ITooltip tooltip, BlockAccessor acc, IPluginConfig cfg) {
            CompoundTag d = acc.getServerData();
            if (!d.contains("NetId")) return;
            Component pair = Component.translatable(d.getBoolean("Paired")
                    ? "tooltip.basenexus.jade.teleporter_paired"
                    : "tooltip.basenexus.jade.teleporter_unpaired");
            tooltip.add(Component.translatable("tooltip.basenexus.jade.teleporter_header",
                    d.getString("NetId"), pair));
            tooltip.add(Component.translatable("tooltip.basenexus.jade.teleporter_fe",
                    d.getInt("Fe"), d.getInt("MaxFe")));
            int spin = d.getInt("SpinSec");
            int cd = d.getInt("CdSec");
            if (spin > 0) {
                tooltip.add(Component.translatable("tooltip.basenexus.jade.teleporter_spinup", spin));
            } else if (cd > 0) {
                tooltip.add(Component.translatable("tooltip.basenexus.jade.teleporter_cd", cd));
            }
        }
    }

    private enum PoleProvider implements IBlockComponentProvider, IServerDataProvider<BlockAccessor> {
        INSTANCE;

        @Override
        public ResourceLocation getUid() {
            return UID_POLE;
        }

        @Override
        public void appendServerData(CompoundTag tag, BlockAccessor acc) {
            if (acc.getBlockEntity() instanceof PowerRelayPoleBlockEntity pole) {
                IEnergyStorage es = pole.getEnergyStorage();
                tag.putString("PoleTier", pole.getTier().name());
                tag.putInt("Fe", es.getEnergyStored());
                tag.putInt("MaxFe", es.getMaxEnergyStored());
                tag.putInt("Overload", pole.getOverloadPct());
                tag.putInt("TripCd", (pole.getTrippedCooldownTicks() + 19) / 20);
            }
        }

        @Override
        public void appendTooltip(ITooltip tooltip, BlockAccessor acc, IPluginConfig cfg) {
            CompoundTag d = acc.getServerData();
            if (!d.contains("PoleTier")) return;
            tooltip.add(Component.literal("§e" + d.getString("PoleTier") + " §7| §fFE: §e"
                    + d.getInt("Fe") + "/" + d.getInt("MaxFe")));
            int trip = d.getInt("TripCd");
            if (trip > 0) {
                tooltip.add(Component.literal("§cTRIPPED (" + trip + "s)"));
            } else if (d.getInt("Overload") > 0) {
                tooltip.add(Component.literal("§6Overload: §c" + d.getInt("Overload") + "%"));
            }
        }
    }

    private enum CoolingProvider implements IBlockComponentProvider, IServerDataProvider<BlockAccessor> {
        INSTANCE;

        @Override
        public ResourceLocation getUid() {
            return UID_COOLING;
        }

        @Override
        public void appendServerData(CompoundTag tag, BlockAccessor acc) {
            if (acc.getBlockEntity() instanceof CoreCoolingUnitBlockEntity unit) {
                FluidStack fs = unit.getFluidHandler().getFluidInTank(0);
                tag.putInt("FluidMb", fs.getAmount());
                tag.putInt("CapMb", unit.getFluidHandler().getTankCapacity(0));
                tag.putInt("Kind", unit.getFluidKind());
            }
        }

        @Override
        public void appendTooltip(ITooltip tooltip, BlockAccessor acc, IPluginConfig cfg) {
            CompoundTag d = acc.getServerData();
            if (!d.contains("CapMb")) return;
            String kind = switch (d.getInt("Kind")) {
                case 2 -> "§bTFMG Coolant";
                case 1 -> "§9Water";
                default -> "§7Empty";
            };
            tooltip.add(Component.literal(kind + " §7| §f" + d.getInt("FluidMb") + "/" + d.getInt("CapMb") + " mB"));
        }
    }

    private enum AtsProvider implements IBlockComponentProvider, IServerDataProvider<BlockAccessor> {
        INSTANCE;

        @Override
        public ResourceLocation getUid() {
            return UID_ATS;
        }

        @Override
        public void appendServerData(CompoundTag tag, BlockAccessor acc) {
            if (acc.getBlockEntity() instanceof DieselAtsControllerBlockEntity ats) {
                tag.putBoolean("Active", ats.isEmergencyActive());
                tag.putInt("Threshold", ats.getThresholdPct());
                tag.putString("Polarity", ats.getPolarity().name());
            }
        }

        @Override
        public void appendTooltip(ITooltip tooltip, BlockAccessor acc, IPluginConfig cfg) {
            CompoundTag d = acc.getServerData();
            if (!d.contains("Threshold")) return;
            String st = d.getBoolean("Active") ? "§cEMERGENCY" : "§aSTANDBY";
            tooltip.add(Component.literal("§bATS §7| " + st + " §7| §e≤" + d.getInt("Threshold")
                    + "% §7(" + d.getString("Polarity") + ")"));
        }
    }
}
