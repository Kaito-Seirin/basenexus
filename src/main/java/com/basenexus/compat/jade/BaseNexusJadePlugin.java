package com.basenexus.compat.jade;

import com.basenexus.BaseNexusMod;
import com.basenexus.block.BaseCoreBlock;
import com.basenexus.block.BaseCoreBlockEntity;
import com.basenexus.block.CoreCoolingUnitBlock;
import com.basenexus.block.CoreCoolingUnitBlockEntity;
import com.basenexus.block.DieselAtsControllerBlock;
import com.basenexus.block.DieselAtsControllerBlockEntity;
import com.basenexus.block.PowerRelayPoleBlock;
import com.basenexus.block.PowerRelayPoleBlockEntity;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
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
    private static final ResourceLocation UID_POLE = ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "jade_pole");
    private static final ResourceLocation UID_COOLING = ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "jade_cooling");
    private static final ResourceLocation UID_ATS = ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "jade_ats");

    @Override
    public void register(IWailaCommonRegistration reg) {
        reg.registerBlockDataProvider(CoreProvider.INSTANCE, BaseCoreBlockEntity.class);
        reg.registerBlockDataProvider(PoleProvider.INSTANCE, PowerRelayPoleBlockEntity.class);
        reg.registerBlockDataProvider(CoolingProvider.INSTANCE, CoreCoolingUnitBlockEntity.class);
        reg.registerBlockDataProvider(AtsProvider.INSTANCE, DieselAtsControllerBlockEntity.class);
    }

    @Override
    public void registerClient(IWailaClientRegistration reg) {
        reg.registerBlockComponent(CoreProvider.INSTANCE, BaseCoreBlock.class);
        reg.registerBlockComponent(PoleProvider.INSTANCE, PowerRelayPoleBlock.class);
        reg.registerBlockComponent(CoolingProvider.INSTANCE, CoreCoolingUnitBlock.class);
        reg.registerBlockComponent(AtsProvider.INSTANCE, DieselAtsControllerBlock.class);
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
                tag.putInt("Tier", core.getTier());
                tag.putInt("Hp", Math.round(core.getCoreHp()));
                tag.putInt("MaxHp", Math.round(core.getMaxCoreHp()));
                tag.putInt("Shield", Math.round(core.getShieldHp()));
                tag.putInt("MaxShield", Math.round(core.getMaxShieldHp()));
                tag.putInt("Fe", core.getEnergyStored());
                tag.putInt("MaxFe", core.getMaxEnergy());
                tag.putInt("Heat", Math.round(core.getOverheatProgress()));
                tag.putBoolean("Blackout", core.isBlackoutActive());
                tag.putBoolean("Siege", core.isSiegeMode());
                tag.putBoolean("Overdrive", core.isOverdriveSiege());
            }
        }

        @Override
        public void appendTooltip(ITooltip tooltip, BlockAccessor acc, IPluginConfig cfg) {
            CompoundTag d = acc.getServerData();
            if (!d.contains("Tier")) return;
            String state = d.getBoolean("Blackout") ? "§4BLACKOUT"
                    : d.getBoolean("Overdrive") ? "§dOVERDRIVE"
                    : d.getBoolean("Siege") ? "§cSIEGE" : "§aONLINE";
            tooltip.add(Component.literal("§bT" + d.getInt("Tier") + " §7| " + state
                    + " §7| §fHP: §e" + d.getInt("Hp") + "/" + d.getInt("MaxHp")));
            tooltip.add(Component.literal("§bShield: §f" + d.getInt("Shield") + "/" + d.getInt("MaxShield")
                    + " §7| §eFE: §f" + d.getInt("Fe") + "/" + d.getInt("MaxFe")));
            int heat = d.getInt("Heat");
            if (heat > 0) {
                tooltip.add(Component.literal("§6Heat: §c" + heat + "%"));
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
