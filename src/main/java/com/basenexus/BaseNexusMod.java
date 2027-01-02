package com.basenexus;

import com.basenexus.block.*;
import com.basenexus.compat.ModIntegrations;
import com.basenexus.compat.create.CreateCompat;
import com.basenexus.config.BaseNexusConfig;
import com.basenexus.effect.BioFilterMobEffect;
import com.basenexus.entity.ArkTurretEntity;
import com.basenexus.entity.NexusDroneEntity;
import com.basenexus.event.BaseProtectionEvents;
import com.basenexus.event.TacticalArtifactsAndPhoenixHandler;
import com.basenexus.item.*;
import com.basenexus.item.BaseModuleItem.ModuleType;
import com.basenexus.menu.ControlTerminalMenu;
import com.basenexus.menu.CoreCoolingUnitMenu;
import com.basenexus.menu.PrototypeAssemblyMenu;
import com.basenexus.menu.ShieldGateMenu;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.item.BlockItem;
import com.basenexus.menu.TacticalTableMenu;
import com.basenexus.menu.RadarMenu;
import com.basenexus.network.NexusPackets;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

@Mod(BaseNexusMod.MOD_ID)
public class BaseNexusMod {
    public static final String MOD_ID = "basenexus";
    public static final Logger LOGGER = LoggerFactory.getLogger("BaseNexus");

    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(MOD_ID);
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MOD_ID);
    public static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, MOD_ID);
    public static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, MOD_ID);
    public static final DeferredRegister<EntityType<?>> ENTITIES = DeferredRegister.create(Registries.ENTITY_TYPE, MOD_ID);
    public static final DeferredRegister<SoundEvent> SOUNDS = DeferredRegister.create(Registries.SOUND_EVENT, MOD_ID);
    public static final DeferredHolder<EntityType<?>, EntityType<NexusDroneEntity>> NEXUS_DRONE_ENTITY = ENTITIES.register("nexus_drone",
            () -> EntityType.Builder.of(NexusDroneEntity::new, MobCategory.MISC)
                    .sized(0.7F, 0.45F).clientTrackingRange(8).build("nexus_drone"));
    public static final DeferredHolder<EntityType<?>, EntityType<ArkTurretEntity>> ARK_TURRET_ENTITY = ENTITIES.register("ark_turret",
            () -> EntityType.Builder.of(ArkTurretEntity::new, MobCategory.MISC)
                    .sized(0.7F, 1.0F).clientTrackingRange(8).build("ark_turret"));
    public static final DeferredHolder<EntityType<?>, EntityType<com.basenexus.entity.DropPodEntity>> DROP_POD_ENTITY = ENTITIES.register("drop_pod",
            () -> EntityType.Builder.of(com.basenexus.entity.DropPodEntity::new, MobCategory.MISC)
                    .sized(1.4F, 2.8F).clientTrackingRange(10).updateInterval(1).build("drop_pod"));
    public static final DeferredRegister<CreativeModeTab> CREATIVE_TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, MOD_ID);
    public static final DeferredRegister<MobEffect> MOB_EFFECTS = DeferredRegister.create(Registries.MOB_EFFECT, MOD_ID);
    public static final DeferredRegister<com.mojang.serialization.MapCodec<? extends net.neoforged.neoforge.common.conditions.ICondition>> CONDITION_CODECS =
            DeferredRegister.create(net.neoforged.neoforge.registries.NeoForgeRegistries.Keys.CONDITION_CODECS, MOD_ID);
    public static final DeferredHolder<com.mojang.serialization.MapCodec<? extends net.neoforged.neoforge.common.conditions.ICondition>,
            com.mojang.serialization.MapCodec<com.basenexus.config.ConfigFlagCondition>> CONFIG_FLAG_CONDITION =
            CONDITION_CODECS.register("config_flag", () -> com.basenexus.config.ConfigFlagCondition.CODEC);
    public static final DeferredHolder<MobEffect, BioFilterMobEffect> BIO_FILTER_EFFECT =
            MOB_EFFECTS.register("bio_filter", BioFilterMobEffect::new);

    // Core, Terminal & Gate Blocks
    public static final DeferredBlock<BaseCoreBlock> BASE_CORE_BLOCK = BLOCKS.register("base_core",
            () -> new BaseCoreBlock(BlockBehaviour.Properties.of()
                    .strength(12.0F, 1200.0F).sound(SoundType.NETHERITE_BLOCK).noOcclusion().lightLevel(s -> 10)));

    public static final DeferredBlock<NexusDummyBlock> NEXUS_DUMMY_BLOCK = BLOCKS.register("nexus_dummy",
            () -> new NexusDummyBlock(BlockBehaviour.Properties.of()
                    .strength(12.0F, 1200.0F).sound(SoundType.NETHERITE_BLOCK).noOcclusion()));

    public static final DeferredBlock<ControlTerminalBlock> CONTROL_TERMINAL_BLOCK = BLOCKS.register("control_terminal",
            () -> new ControlTerminalBlock(BlockBehaviour.Properties.of()
                    .strength(4.0F, 150.0F).sound(SoundType.METAL).noOcclusion().lightLevel(s -> 8)));

    public static final DeferredBlock<ShieldGateBlock> SHIELD_GATE_BLOCK = BLOCKS.register("shield_gate",
            () -> new ShieldGateBlock(BlockBehaviour.Properties.of()
                    .strength(6.0F, 600.0F).sound(SoundType.NETHERITE_BLOCK).noOcclusion().lightLevel(s -> 8)));


    // Additional Multiblock & Network Infrastructure (v9.3)
    public static final DeferredBlock<EnergyCollectorBlock> ENERGY_COLLECTOR_BLOCK = BLOCKS.register("energy_collector",
            () -> new EnergyCollectorBlock(BlockBehaviour.Properties.of().strength(4.0F, 100.0F).sound(SoundType.METAL).lightLevel(s -> 5)));
    public static final DeferredBlock<NexusCapacitorBlock> NEXUS_CAPACITOR_BLOCK = BLOCKS.register("nexus_capacitor",
            () -> new NexusCapacitorBlock(BlockBehaviour.Properties.of().strength(5.0F, 200.0F).sound(SoundType.METAL).lightLevel(s -> 4)));
    public static final DeferredBlock<EnergyFloorPlateBlock> ENERGY_FLOOR_PLATE_BLOCK = BLOCKS.register("energy_floor_plate",
            () -> new EnergyFloorPlateBlock(BlockBehaviour.Properties.of().strength(3.0F, 50.0F).sound(SoundType.METAL).noOcclusion().lightLevel(s -> 6)));
    public static final DeferredBlock<SensorRadarBlock> SENSOR_RADAR_BLOCK = BLOCKS.register("sensor_radar",
            () -> new SensorRadarBlock(BlockBehaviour.Properties.of().strength(4.0F, 150.0F).sound(SoundType.METAL).noOcclusion().lightLevel(s -> 6)));
    public static final DeferredBlock<HoloTacticalTableBlock> HOLO_TABLE_BLOCK = BLOCKS.register("holo_tactical_table",
            () -> new HoloTacticalTableBlock(BlockBehaviour.Properties.of().strength(4.0F, 150.0F).sound(SoundType.METAL).noOcclusion().lightLevel(s -> 8)));
    public static final DeferredBlock<EnergyCableBlock> ENERGY_CABLE_BLOCK = BLOCKS.register("energy_cable",
            () -> new EnergyCableBlock(BlockBehaviour.Properties.of().strength(2.5F, 50.0F).sound(SoundType.METAL).noOcclusion()));
    public static final DeferredBlock<PowerPylonBlock> POWER_PYLON_BLOCK = BLOCKS.register("power_pylon",
            () -> new PowerPylonBlock(BlockBehaviour.Properties.of().strength(4.5F, 200.0F).sound(SoundType.METAL).noOcclusion().lightLevel(s -> 6)));

    // BaseNexus v8.0 ("Architect & Lore"): Relic Generators, Drone Hangar, Supply Depot, Kinetic Turret Pedestal
    public static final DeferredBlock<RelicGeneratorBlock> RELIC_SOLAR_ARRAY_BLOCK = BLOCKS.register("relic_solar_array",
            () -> new RelicGeneratorBlock(RelicGeneratorBlock.RelicType.SOLAR_ARRAY,
                    BlockBehaviour.Properties.of().strength(5.0F, 180.0F).sound(SoundType.METAL).noOcclusion().lightLevel(s -> 6)));
    public static final DeferredBlock<RelicGeneratorBlock> RELIC_RTG_CORE_BLOCK = BLOCKS.register("relic_rtg_core",
            () -> new RelicGeneratorBlock(RelicGeneratorBlock.RelicType.RTG_CORE,
                    BlockBehaviour.Properties.of().strength(8.0F, 400.0F).sound(SoundType.NETHERITE_BLOCK).noOcclusion().lightLevel(s -> 11)));
    public static final DeferredBlock<RelicGeneratorBlock> QUANTUM_CORE_TAP_BLOCK = BLOCKS.register("quantum_core_tap",
            () -> new RelicGeneratorBlock(RelicGeneratorBlock.RelicType.QUANTUM_TAP,
                    BlockBehaviour.Properties.of().strength(10.0F, 600.0F).sound(SoundType.NETHERITE_BLOCK).noOcclusion().lightLevel(s -> 13)));
    public static final DeferredBlock<DroneHangarBlock> DRONE_HANGAR_BLOCK = BLOCKS.register("drone_hangar",
            () -> new DroneHangarBlock(BlockBehaviour.Properties.of().strength(5.0F, 200.0F).sound(SoundType.METAL).noOcclusion().lightLevel(s -> 7)));
    public static final DeferredBlock<SupplyDepotBlock> SUPPLY_DEPOT_BLOCK = BLOCKS.register("supply_depot",
            () -> new SupplyDepotBlock(BlockBehaviour.Properties.of().strength(4.0F, 120.0F).sound(SoundType.METAL).lightLevel(s -> 5)));
    public static final DeferredBlock<net.minecraft.world.level.block.Block> KINETIC_TURRET_PEDESTAL_BLOCK = BLOCKS.register("kinetic_turret_pedestal",
            () -> {
                BlockBehaviour.Properties props = BlockBehaviour.Properties.of().strength(5.0F, 200.0F).sound(SoundType.METAL).noOcclusion().lightLevel(s -> 6);
                return ModIntegrations.hasCreate() ? CreateCompat.createPedestalBlock(props) : new TurretPedestalBlock(props);
            });
    public static final DeferredBlock<ConstructionScaffoldBlock> CONSTRUCTION_SCAFFOLD_BLOCK = BLOCKS.register("construction_scaffold",
            ConstructionScaffoldBlock::new);
    public static final DeferredBlock<UndergroundCableBlock> UNDERGROUND_CABLE_BLOCK = BLOCKS.register("underground_energy_cable",
            UndergroundCableBlock::new);
    public static final DeferredBlock<PowerRelayPoleBlock> POWER_POLE_WOODEN_BLOCK = BLOCKS.register("power_pole_wooden",
            () -> new PowerRelayPoleBlock(PoleTier.LV));
    public static final DeferredBlock<PowerRelayPoleBlock> POWER_RELAY_POLE_BLOCK = BLOCKS.register("power_relay_pole",
            () -> new PowerRelayPoleBlock(PoleTier.MV));
    public static final DeferredBlock<PowerRelayPoleBlock> HV_TRANSMISSION_TOWER_BLOCK = BLOCKS.register("hv_transmission_tower",
            () -> new PowerRelayPoleBlock(PoleTier.HV));
    public static final DeferredBlock<CoreCoolingUnitBlock> CORE_COOLING_UNIT_BLOCK = BLOCKS.register("core_cooling_unit",
            () -> new CoreCoolingUnitBlock(BlockBehaviour.Properties.of().strength(-1.0F, 3600000.0F).sound(SoundType.METAL).noOcclusion().lightLevel(s -> 6)));
    public static final DeferredBlock<DieselAtsControllerBlock> DIESEL_ATS_BLOCK = BLOCKS.register("diesel_ats_controller",
            DieselAtsControllerBlock::new);
    public static final DeferredBlock<DroneBlackBoxBlock> DRONE_BLACK_BOX_BLOCK = BLOCKS.register("drone_black_box",
            DroneBlackBoxBlock::new);
    public static final DeferredBlock<PrototypeAssemblyBenchBlock> PROTOTYPE_ASSEMBLY_BENCH_BLOCK = BLOCKS.register("prototype_assembly_bench",
            () -> new PrototypeAssemblyBenchBlock(BlockBehaviour.Properties.of().strength(4.0F, 150.0F).sound(SoundType.METAL).noOcclusion().lightLevel(s -> 6)));
    public static final DeferredBlock<DecontaminationChamberBlock> DECON_CHAMBER_BLOCK = BLOCKS.register("decon_chamber_controller",
            () -> new DecontaminationChamberBlock(BlockBehaviour.Properties.of().strength(5.0F, 150.0F).sound(SoundType.METAL).noOcclusion().lightLevel(s -> 8)));
    public static final DeferredBlock<DecoyBeaconBlock> DECOY_BEACON_BLOCK = BLOCKS.register("decoy_beacon",
            () -> new DecoyBeaconBlock(BlockBehaviour.Properties.of().strength(3.5F, 80.0F).sound(SoundType.METAL).noOcclusion().lightLevel(s -> 6)));
    public static final DeferredBlock<InfectedCoreBlock> INFECTED_CORE_BLOCK = BLOCKS.register("infected_core",
            () -> new InfectedCoreBlock(BlockBehaviour.Properties.of().strength(-1.0F, 3600000.0F).sound(SoundType.SLIME_BLOCK).noOcclusion().lightLevel(s -> 9)));
    public static final DeferredBlock<OutpostNodeBlock> OUTPOST_NODE_BLOCK = BLOCKS.register("outpost_node",
            () -> new OutpostNodeBlock(BlockBehaviour.Properties.of().strength(4.0F, 150.0F).sound(SoundType.METAL).noOcclusion().lightLevel(s -> 7)));
    public static final DeferredBlock<OutpostTeleporterBlock> OUTPOST_TELEPORTER_BLOCK = BLOCKS.register("outpost_teleporter",
            () -> new OutpostTeleporterBlock(BlockBehaviour.Properties.of().strength(4.0F, 12.0F).sound(SoundType.METAL).noOcclusion().lightLevel(s -> 6)));
    public static final DeferredBlock<OrbitalSupplyPodBlock> ORBITAL_SUPPLY_POD_BLOCK = BLOCKS.register("orbital_supply_pod",
            () -> new OrbitalSupplyPodBlock(BlockBehaviour.Properties.of().strength(3.5F, 120.0F).sound(SoundType.METAL).noOcclusion().lightLevel(s -> 8)));
    public static final DeferredBlock<ArkBeaconBlock> ARK_BEACON_BLOCK = BLOCKS.register("ark_beacon",
            () -> new ArkBeaconBlock(BlockBehaviour.Properties.of().strength(4.0F, 150.0F).sound(SoundType.METAL).noOcclusion().lightLevel(s -> 8)));
    public static final DeferredBlock<SkyGateControllerBlock> SKY_GATE_CONTROLLER_BLOCK = BLOCKS.register("sky_gate_controller",
            () -> new SkyGateControllerBlock(BlockBehaviour.Properties.of().strength(4.5F, 200.0F).sound(SoundType.METAL).noOcclusion().lightLevel(s -> 7)));
    public static final DeferredBlock<IffTransponderBlock> IFF_TRANSPONDER_BLOCK = BLOCKS.register("iff_transponder",
            () -> new IffTransponderBlock(BlockBehaviour.Properties.of().strength(3.0F, 100.0F).sound(SoundType.METAL).noOcclusion().lightLevel(s -> 5)));
    public static final DeferredBlock<SporeVivariumBlock> SPORE_VIVARIUM_BLOCK = BLOCKS.register("spore_vivarium",
            () -> new SporeVivariumBlock(BlockBehaviour.Properties.of().strength(4.5F, 150.0F).sound(SoundType.METAL).noOcclusion().lightLevel(s -> 7)));
    public static final DeferredBlock<CryoPodBlock> CRYO_POD_BLOCK = BLOCKS.register("cryo_pod",
            () -> new CryoPodBlock(BlockBehaviour.Properties.of()
                    .strength(4.0F, 120.0F).sound(SoundType.METAL).noOcclusion().lightLevel(s -> s.getValue(CryoPodBlock.OPEN) ? 8 : 4)));
    public static final DeferredBlock<TacticalLockerBlock> TACTICAL_LOCKER_BLOCK = BLOCKS.register("tactical_locker",
            () -> new TacticalLockerBlock(BlockBehaviour.Properties.of()
                    .strength(4.0F, 120.0F).sound(SoundType.METAL).noOcclusion().lightLevel(s -> 5)));
    public static final DeferredBlock<SeedZeroPedestalBlock> SEED_ZERO_PEDESTAL_BLOCK = BLOCKS.register("seed_zero_pedestal",
            () -> new SeedZeroPedestalBlock(BlockBehaviour.Properties.of()
                    .strength(6.0F, 200.0F).sound(SoundType.METAL).noOcclusion().lightLevel(s -> s.getValue(SeedZeroPedestalBlock.HAS_CASE) ? 9 : 3)));
    public static final DeferredBlock<PrologueBulkheadDoorBlock> PROLOGUE_BULKHEAD_DOOR_BLOCK = BLOCKS.register("prologue_bulkhead_door",
            () -> new PrologueBulkheadDoorBlock(BlockBehaviour.Properties.of()
                    .strength(12.0F, 1200.0F).sound(SoundType.METAL).noOcclusion()));
    public static final DeferredBlock<VirexSpecimenTankBlock> VIREX_SPECIMEN_TANK_BLOCK = BLOCKS.register("virex_specimen_tank",
            () -> new VirexSpecimenTankBlock(BlockBehaviour.Properties.of()
                    .strength(4.5F, 150.0F).sound(SoundType.GLASS).noOcclusion().lightLevel(s -> s.getValue(VirexSpecimenTankBlock.BREACHED) ? 4 : 8)));
    public static final DeferredBlock<AriaServerRackBlock> ARIA_SERVER_RACK_BLOCK = BLOCKS.register("aria_server_rack",
            () -> new AriaServerRackBlock(BlockBehaviour.Properties.of()
                    .strength(5.0F, 200.0F).sound(SoundType.METAL).noOcclusion().lightLevel(s -> s.getValue(AriaServerRackBlock.DAMAGED) ? 3 : 6)));
    public static final DeferredBlock<CryoManifoldConsoleBlock> CRYO_MANIFOLD_CONSOLE_BLOCK = BLOCKS.register("cryo_manifold_console",
            () -> new CryoManifoldConsoleBlock(BlockBehaviour.Properties.of()
                    .strength(4.0F, 150.0F).sound(SoundType.METAL).noOcclusion().lightLevel(s -> 6)));
    // V23 Site-01 Aftermath Blocks
    public static final DeferredBlock<net.minecraft.world.level.block.Block> VITRIFIED_CRATER_SLAG_BLOCK = BLOCKS.register("vitrified_crater_slag",
            () -> new net.minecraft.world.level.block.Block(BlockBehaviour.Properties.of()
                    .strength(4.0F, 30.0F).sound(SoundType.BASALT).lightLevel(s -> 5)));
    public static final DeferredBlock<net.minecraft.world.level.block.Block> SCORCHED_MYCELIUM_BLOCK = BLOCKS.register("scorched_mycelium",
            () -> new net.minecraft.world.level.block.Block(BlockBehaviour.Properties.of()
                    .strength(1.5F, 8.0F).sound(SoundType.NETHER_WART).lightLevel(s -> 2)));
    public static final DeferredBlock<net.minecraft.world.level.block.Block> CHARRED_FLESH_CRUST_BLOCK = BLOCKS.register("charred_flesh_crust",
            () -> new net.minecraft.world.level.block.Block(BlockBehaviour.Properties.of()
                    .strength(2.0F, 10.0F).sound(SoundType.NETHER_WART)));
    public static final DeferredBlock<net.minecraft.world.level.block.Block> EMBER_ASH_LAYER_BLOCK = BLOCKS.register("ember_ash_layer",
            () -> new net.minecraft.world.level.block.Block(BlockBehaviour.Properties.of()
                    .strength(0.5F, 2.0F).sound(SoundType.SAND).noOcclusion().noCollission()) {
                private static final net.minecraft.world.phys.shapes.VoxelShape ASH_SHAPE =
                        net.minecraft.world.level.block.Block.box(0, 0, 0, 16, 1, 16);
                @Override
                protected net.minecraft.world.phys.shapes.VoxelShape getShape(
                        net.minecraft.world.level.block.state.BlockState st,
                        net.minecraft.world.level.BlockGetter lvl,
                        net.minecraft.core.BlockPos p,
                        net.minecraft.world.phys.shapes.CollisionContext ctx) {
                    return ASH_SHAPE;
                }
            });
    public static final DeferredBlock<FallenSoldierBlock> FALLEN_SOLDIER_BLOCK = BLOCKS.register("fallen_soldier_block",
            () -> new FallenSoldierBlock(BlockBehaviour.Properties.of()
                    .strength(2.0F, 12.0F).sound(SoundType.METAL).noOcclusion().noCollission()));

    public static final DeferredItem<BlockItem> ENERGY_COLLECTOR_ITEM = ITEMS.register("energy_collector",
            () -> new BlockItem(ENERGY_COLLECTOR_BLOCK.get(), new Item.Properties()));
    public static final DeferredItem<BlockItem> NEXUS_CAPACITOR_ITEM = ITEMS.register("nexus_capacitor",
            () -> new BlockItem(NEXUS_CAPACITOR_BLOCK.get(), new Item.Properties()));
    public static final DeferredItem<BlockItem> ENERGY_FLOOR_PLATE_ITEM = ITEMS.register("energy_floor_plate",
            () -> new BlockItem(ENERGY_FLOOR_PLATE_BLOCK.get(), new Item.Properties()));
    public static final DeferredItem<NexusGeoBlockItem> SENSOR_RADAR_ITEM = ITEMS.register("sensor_radar",
            () -> new NexusGeoBlockItem(SENSOR_RADAR_BLOCK.get(), new Item.Properties()));
    public static final DeferredItem<NexusGeoBlockItem> HOLO_TABLE_ITEM = ITEMS.register("holo_tactical_table",
            () -> new NexusGeoBlockItem(HOLO_TABLE_BLOCK.get(), new Item.Properties()));
    public static final DeferredItem<BlockItem> ENERGY_CABLE_ITEM = ITEMS.register("energy_cable",
            () -> new BlockItem(ENERGY_CABLE_BLOCK.get(), new Item.Properties()));
    public static final DeferredItem<NexusGeoBlockItem> POWER_PYLON_ITEM = ITEMS.register("power_pylon",
            () -> new NexusGeoBlockItem(POWER_PYLON_BLOCK.get(), new Item.Properties()));

    public static final DeferredItem<NexusGeoBlockItem> RELIC_SOLAR_ARRAY_ITEM = ITEMS.register("relic_solar_array",
            () -> new NexusGeoBlockItem(RELIC_SOLAR_ARRAY_BLOCK.get(), new Item.Properties().rarity(net.minecraft.world.item.Rarity.RARE)));
    public static final DeferredItem<NexusGeoBlockItem> RELIC_RTG_CORE_ITEM = ITEMS.register("relic_rtg_core",
            () -> new NexusGeoBlockItem(RELIC_RTG_CORE_BLOCK.get(), new Item.Properties().rarity(net.minecraft.world.item.Rarity.EPIC)));
    public static final DeferredItem<NexusGeoBlockItem> QUANTUM_CORE_TAP_ITEM = ITEMS.register("quantum_core_tap",
            () -> new NexusGeoBlockItem(QUANTUM_CORE_TAP_BLOCK.get(), new Item.Properties().rarity(net.minecraft.world.item.Rarity.EPIC)));
    public static final DeferredItem<NexusGeoBlockItem> DRONE_HANGAR_ITEM = ITEMS.register("drone_hangar",
            () -> new NexusGeoBlockItem(DRONE_HANGAR_BLOCK.get(), new Item.Properties()));
    public static final DeferredItem<BlockItem> SUPPLY_DEPOT_ITEM = ITEMS.register("supply_depot",
            () -> new BlockItem(SUPPLY_DEPOT_BLOCK.get(), new Item.Properties()));
    public static final DeferredItem<BlockItem> KINETIC_TURRET_PEDESTAL_ITEM = ITEMS.register("kinetic_turret_pedestal",
            () -> new BlockItem(KINETIC_TURRET_PEDESTAL_BLOCK.get(), new Item.Properties()));
    public static final DeferredItem<BlockItem> UNDERGROUND_CABLE_ITEM = ITEMS.register("underground_energy_cable",
            () -> new BlockItem(UNDERGROUND_CABLE_BLOCK.get(), new Item.Properties()));
    public static final DeferredItem<NexusGeoBlockItem> POWER_POLE_WOODEN_ITEM = ITEMS.register("power_pole_wooden",
            () -> new NexusGeoBlockItem(POWER_POLE_WOODEN_BLOCK.get(), new Item.Properties()));
    public static final DeferredItem<NexusGeoBlockItem> POWER_RELAY_POLE_ITEM = ITEMS.register("power_relay_pole",
            () -> new NexusGeoBlockItem(POWER_RELAY_POLE_BLOCK.get(), new Item.Properties()));
    public static final DeferredItem<NexusGeoBlockItem> HV_TRANSMISSION_TOWER_ITEM = ITEMS.register("hv_transmission_tower",
            () -> new NexusGeoBlockItem(HV_TRANSMISSION_TOWER_BLOCK.get(), new Item.Properties()));

    public static final DeferredItem<DroneCoreItem> DRONE_CORE_BUILDER = ITEMS.register("drone_core_builder",
            () -> new DroneCoreItem(NexusDroneEntity.Role.BUILDER));
    public static final DeferredItem<DroneCoreItem> DRONE_CORE_LOGISTICS = ITEMS.register("drone_core_logistics",
            () -> new DroneCoreItem(NexusDroneEntity.Role.LOGISTICS));
    public static final DeferredItem<DroneCoreItem> DRONE_CORE_SCOUT = ITEMS.register("drone_core_scout",
            () -> new DroneCoreItem(NexusDroneEntity.Role.SCOUT));
    public static final DeferredItem<DroneCoreItem> DRONE_CORE_EVACUATOR = ITEMS.register("drone_core_evacuator",
            () -> new DroneCoreItem(NexusDroneEntity.Role.EVACUATOR));
    public static final DeferredItem<LoreDataPadItem> LORE_DATA_PAD = ITEMS.register("lore_data_pad", LoreDataPadItem::new);

    // Block Items
    public static final DeferredItem<NexusGeoBlockItem> BASE_CORE_ITEM = ITEMS.register("base_core",
            () -> new NexusGeoBlockItem(BASE_CORE_BLOCK.get(), new Item.Properties()));
    public static final DeferredItem<ControlTerminalItem> CONTROL_TERMINAL_ITEM = ITEMS.register("control_terminal",
            () -> new ControlTerminalItem(CONTROL_TERMINAL_BLOCK.get(), new Item.Properties()));
    public static final DeferredItem<ShieldGateItem> SHIELD_GATE_ITEM = ITEMS.register("shield_gate",
            () -> new ShieldGateItem(SHIELD_GATE_BLOCK.get(), new Item.Properties()));
    public static final DeferredItem<CoreCoolingUnitItem> CORE_COOLING_UNIT_ITEM = ITEMS.register("core_cooling_unit",
            () -> new CoreCoolingUnitItem(CORE_COOLING_UNIT_BLOCK.get(), new Item.Properties()));
    public static final DeferredItem<NexusGeoBlockItem> DIESEL_ATS_ITEM = ITEMS.register("diesel_ats_controller",
            () -> new NexusGeoBlockItem(DIESEL_ATS_BLOCK.get(), new Item.Properties()));
    public static final DeferredItem<NexusGeoBlockItem> DRONE_BLACK_BOX_ITEM = ITEMS.register("drone_black_box",
            () -> new NexusGeoBlockItem(DRONE_BLACK_BOX_BLOCK.get(), new Item.Properties()));
    public static final DeferredItem<NexusGeoBlockItem> PROTOTYPE_ASSEMBLY_BENCH_ITEM = ITEMS.register("prototype_assembly_bench",
            () -> new NexusGeoBlockItem(PROTOTYPE_ASSEMBLY_BENCH_BLOCK.get(), new Item.Properties()));
    public static final DeferredItem<NexusGeoBlockItem> DECON_CHAMBER_ITEM = ITEMS.register("decon_chamber_controller",
            () -> new NexusGeoBlockItem(DECON_CHAMBER_BLOCK.get(), new Item.Properties()));
    public static final DeferredItem<NexusGeoBlockItem> DECOY_BEACON_ITEM = ITEMS.register("decoy_beacon",
            () -> new NexusGeoBlockItem(DECOY_BEACON_BLOCK.get(), new Item.Properties()));
    public static final DeferredItem<NexusGeoBlockItem> INFECTED_CORE_ITEM = ITEMS.register("infected_core",
            () -> new NexusGeoBlockItem(INFECTED_CORE_BLOCK.get(), new Item.Properties().rarity(net.minecraft.world.item.Rarity.EPIC)));
    public static final DeferredItem<NexusGeoBlockItem> OUTPOST_NODE_ITEM = ITEMS.register("outpost_node",
            () -> new NexusGeoBlockItem(OUTPOST_NODE_BLOCK.get(), new Item.Properties().rarity(net.minecraft.world.item.Rarity.RARE)));
    public static final DeferredItem<NexusGeoBlockItem> OUTPOST_TELEPORTER_ITEM = ITEMS.register("outpost_teleporter",
            () -> new NexusGeoBlockItem(OUTPOST_TELEPORTER_BLOCK.get(), new Item.Properties().rarity(net.minecraft.world.item.Rarity.RARE)));
    public static final DeferredItem<NexusGeoBlockItem> ORBITAL_SUPPLY_POD_ITEM = ITEMS.register("orbital_supply_pod",
            () -> new NexusGeoBlockItem(ORBITAL_SUPPLY_POD_BLOCK.get(), new Item.Properties().rarity(net.minecraft.world.item.Rarity.RARE)));
    public static final DeferredItem<NexusGeoBlockItem> ARK_BEACON_ITEM = ITEMS.register("ark_beacon",
            () -> new NexusGeoBlockItem(ARK_BEACON_BLOCK.get(), new Item.Properties().rarity(net.minecraft.world.item.Rarity.RARE)));
    public static final DeferredItem<NexusGeoBlockItem> SKY_GATE_CONTROLLER_ITEM = ITEMS.register("sky_gate_controller",
            () -> new NexusGeoBlockItem(SKY_GATE_CONTROLLER_BLOCK.get(), new Item.Properties()));
    public static final DeferredItem<NexusGeoBlockItem> IFF_TRANSPONDER_ITEM = ITEMS.register("iff_transponder",
            () -> new NexusGeoBlockItem(IFF_TRANSPONDER_BLOCK.get(), new Item.Properties()));
    public static final DeferredItem<NexusGeoBlockItem> SPORE_VIVARIUM_ITEM = ITEMS.register("spore_vivarium",
            () -> new NexusGeoBlockItem(SPORE_VIVARIUM_BLOCK.get(), new Item.Properties().rarity(net.minecraft.world.item.Rarity.RARE)));
    public static final DeferredItem<NexusGeoBlockItem> CRYO_POD_ITEM = ITEMS.register("cryo_pod",
            () -> new NexusGeoBlockItem(CRYO_POD_BLOCK.get(), new Item.Properties().rarity(net.minecraft.world.item.Rarity.RARE)));
    public static final DeferredItem<NexusGeoBlockItem> TACTICAL_LOCKER_ITEM = ITEMS.register("tactical_locker",
            () -> new NexusGeoBlockItem(TACTICAL_LOCKER_BLOCK.get(), new Item.Properties().rarity(net.minecraft.world.item.Rarity.UNCOMMON)));
    public static final DeferredItem<NexusGeoBlockItem> SEED_ZERO_PEDESTAL_ITEM = ITEMS.register("seed_zero_pedestal",
            () -> new NexusGeoBlockItem(SEED_ZERO_PEDESTAL_BLOCK.get(), new Item.Properties().rarity(net.minecraft.world.item.Rarity.RARE)));
    public static final DeferredItem<BlockItem> PROLOGUE_BULKHEAD_DOOR_ITEM = ITEMS.register("prologue_bulkhead_door",
            () -> new BlockItem(PROLOGUE_BULKHEAD_DOOR_BLOCK.get(), new Item.Properties()));
    public static final DeferredItem<NexusGeoBlockItem> VIREX_SPECIMEN_TANK_ITEM = ITEMS.register("virex_specimen_tank",
            () -> new NexusGeoBlockItem(VIREX_SPECIMEN_TANK_BLOCK.get(), new Item.Properties().rarity(net.minecraft.world.item.Rarity.RARE)));
    public static final DeferredItem<NexusGeoBlockItem> ARIA_SERVER_RACK_ITEM = ITEMS.register("aria_server_rack",
            () -> new NexusGeoBlockItem(ARIA_SERVER_RACK_BLOCK.get(), new Item.Properties().rarity(net.minecraft.world.item.Rarity.UNCOMMON)));
    public static final DeferredItem<NexusGeoBlockItem> CRYO_MANIFOLD_CONSOLE_ITEM = ITEMS.register("cryo_manifold_console",
            () -> new NexusGeoBlockItem(CRYO_MANIFOLD_CONSOLE_BLOCK.get(), new Item.Properties().rarity(net.minecraft.world.item.Rarity.UNCOMMON)));
    // V23 Site-01 Aftermath Block Items & Loot Items
    public static final DeferredItem<BlockItem> VITRIFIED_CRATER_SLAG_ITEM = ITEMS.register("vitrified_crater_slag",
            () -> new BlockItem(VITRIFIED_CRATER_SLAG_BLOCK.get(), new Item.Properties()));
    public static final DeferredItem<BlockItem> SCORCHED_MYCELIUM_ITEM = ITEMS.register("scorched_mycelium",
            () -> new BlockItem(SCORCHED_MYCELIUM_BLOCK.get(), new Item.Properties()));
    public static final DeferredItem<BlockItem> CHARRED_FLESH_CRUST_ITEM = ITEMS.register("charred_flesh_crust",
            () -> new BlockItem(CHARRED_FLESH_CRUST_BLOCK.get(), new Item.Properties()));
    public static final DeferredItem<BlockItem> EMBER_ASH_LAYER_ITEM = ITEMS.register("ember_ash_layer",
            () -> new BlockItem(EMBER_ASH_LAYER_BLOCK.get(), new Item.Properties()));
    public static final DeferredItem<BlockItem> FALLEN_SOLDIER_ITEM = ITEMS.register("fallen_soldier_block",
            () -> new BlockItem(FALLEN_SOLDIER_BLOCK.get(), new Item.Properties()));
    public static final DeferredItem<Item> AEGIS_DOGTAG = ITEMS.register("aegis_dogtag",
            () -> new Item(new Item.Properties().stacksTo(16).rarity(net.minecraft.world.item.Rarity.UNCOMMON)));
    public static final DeferredItem<Item> BROKEN_RIFLE_PARTS = ITEMS.register("broken_rifle_parts",
            () -> new Item(new Item.Properties().stacksTo(16)));
    public static final DeferredItem<EncryptedLogDatapadItem> ENCRYPTED_LOG_DATAPAD = ITEMS.register("encrypted_log_datapad",
            () -> new EncryptedLogDatapadItem(new Item.Properties().stacksTo(1).rarity(net.minecraft.world.item.Rarity.RARE)));
    public static final DeferredItem<SeedZeroCaseItem> SEED_ZERO_CASE = ITEMS.register("seed_zero_case", SeedZeroCaseItem::new);

    // Tactical Artifacts & Protocol Phoenix
    public static final DeferredItem<EmpDisruptorItem> EMP_DISRUPTOR = ITEMS.register("emp_disruptor", EmpDisruptorItem::new);
    public static final DeferredItem<CryoChargeItem> CRYO_CHARGE = ITEMS.register("cryo_charge", CryoChargeItem::new);
    public static final DeferredItem<PocketAegisGeneratorItem> POCKET_AEGIS_GENERATOR = ITEMS.register("pocket_aegis_generator", PocketAegisGeneratorItem::new);
    public static final DeferredItem<EmergencySparkCapacitorItem> EMERGENCY_SPARK_CAPACITOR = ITEMS.register("emergency_spark_capacitor", EmergencySparkCapacitorItem::new);
    public static final DeferredItem<BioFilterMaskItem> BIO_FILTER_MASK = ITEMS.register("bio_filter_mask", BioFilterMaskItem::new);
    public static final DeferredItem<BioContainmentCapsuleItem> BIO_CONTAINMENT_CAPSULE = ITEMS.register("bio_containment_capsule",
            () -> new BioContainmentCapsuleItem(new Item.Properties().stacksTo(16)));
    public static final DeferredItem<CoreMemorySeedItem> CORE_MEMORY_SEED = ITEMS.register("core_memory_seed", CoreMemorySeedItem::new);

    // Tools, PDA & Upgraders
    public static final DeferredItem<NexusPdaItem> NEXUS_PDA = ITEMS.register("nexus_pda", NexusPdaItem::new);
    public static final DeferredItem<PdaBlueprintItem> PDA_BLUEPRINT = ITEMS.register("pda_blueprint", PdaBlueprintItem::new);
    public static final DeferredItem<CoreRepairKitItem> CORE_REPAIR_KIT = ITEMS.register("core_repair_kit", CoreRepairKitItem::new);
    public static final DeferredItem<CoreReconstructorItem> CORE_RECONSTRUCTOR = ITEMS.register("core_reconstructor", CoreReconstructorItem::new);
    public static final DeferredItem<AllyLinkerItem> ALLY_LINKER = ITEMS.register("ally_linker", AllyLinkerItem::new);
    public static final DeferredItem<CoreUpgraderItem> CORE_UPGRADER_T1 = ITEMS.register("core_upgrader_t1", () -> new CoreUpgraderItem(1));
    public static final DeferredItem<CoreUpgraderItem> CORE_UPGRADER_T2 = ITEMS.register("core_upgrader_t2", () -> new CoreUpgraderItem(2));
    public static final DeferredItem<CoreUpgraderItem> CORE_UPGRADER_T3 = ITEMS.register("core_upgrader_t3", () -> new CoreUpgraderItem(3));
    public static final DeferredItem<CoreUpgraderItem> CORE_UPGRADER_T4 = ITEMS.register("core_upgrader_t4", () -> new CoreUpgraderItem(4));
    public static final DeferredItem<CoreUpgraderItem> CORE_UPGRADER_T5 = ITEMS.register("core_upgrader_t5", () -> new CoreUpgraderItem(5));
    public static final DeferredItem<KineticInputUpgraderItem> KINETIC_EXPANDER_CARD = ITEMS.register("kinetic_expander_card", KineticInputUpgraderItem::new);
    public static final DeferredItem<Item> NEXUS_RELIC_KEY = ITEMS.register("nexus_relic_key", () -> new Item(new Item.Properties().stacksTo(16).rarity(net.minecraft.world.item.Rarity.EPIC)));
    public static final DeferredBlock<com.basenexus.block.TelemetryMonitorBlock> TELEMETRY_MONITOR = BLOCKS.register("telemetry_monitor", com.basenexus.block.TelemetryMonitorBlock::new);
    public static final DeferredItem<net.minecraft.world.item.BlockItem> TELEMETRY_MONITOR_ITEM = ITEMS.register("telemetry_monitor", () -> new net.minecraft.world.item.BlockItem(TELEMETRY_MONITOR.get(), new Item.Properties()));
    public static final DeferredItem<com.basenexus.item.RtsBuilderToolItem> RTS_BUILDER_TOOL = ITEMS.register("rts_builder_tool", com.basenexus.item.RtsBuilderToolItem::new);
    public static final DeferredItem<com.basenexus.item.JtacDesignatorItem> JTAC_DESIGNATOR = ITEMS.register("jtac_designator", com.basenexus.item.JtacDesignatorItem::new);
    public static final DeferredItem<com.basenexus.item.MyceliumOscilloscopeItem> MYCELIUM_OSCILLOSCOPE = ITEMS.register("mycelium_oscilloscope", com.basenexus.item.MyceliumOscilloscopeItem::new);
    public static final DeferredItem<com.basenexus.item.ThermalCutterItem> THERMAL_CUTTER = ITEMS.register("thermal_cutter", com.basenexus.item.ThermalCutterItem::new);
    public static final DeferredItem<com.basenexus.item.HackingDeviceItem> HACKING_DEVICE = ITEMS.register("hacking_device", com.basenexus.item.HackingDeviceItem::new);
    public static final DeferredItem<com.basenexus.item.LiquidationCodeItem> LIQUIDATION_CODE = ITEMS.register("liquidation_code", com.basenexus.item.LiquidationCodeItem::new);

    // 14 Core Modules
    public static final DeferredItem<BaseModuleItem> MODULE_OVERDRIVE = ITEMS.register("module_overdrive", () -> new BaseModuleItem(ModuleType.OVERDRIVE));
    public static final DeferredItem<BaseModuleItem> MODULE_CRYO = ITEMS.register("module_cryo", () -> new BaseModuleItem(ModuleType.CRYO));
    public static final DeferredItem<BaseModuleItem> MODULE_CLIMATE = ITEMS.register("module_climate", () -> new BaseModuleItem(ModuleType.CLIMATE));
    public static final DeferredItem<BaseModuleItem> MODULE_RANGE = ITEMS.register("module_range", () -> new BaseModuleItem(ModuleType.RANGE));
    public static final DeferredItem<BaseModuleItem> MODULE_BACKUP_CHARGE = ITEMS.register("module_backup_charge", () -> new BaseModuleItem(ModuleType.BACKUP_CHARGE));
    public static final DeferredItem<BaseModuleItem> MODULE_EMERGENCY = ITEMS.register("module_emergency", () -> new BaseModuleItem(ModuleType.EMERGENCY));
    public static final DeferredItem<BaseModuleItem> MODULE_AUTO_DESTRUCT = ITEMS.register("module_auto_destruct", () -> new BaseModuleItem(ModuleType.AUTO_DESTRUCT));
    public static final DeferredItem<BaseModuleItem> MODULE_STEALTH = ITEMS.register("module_stealth", () -> new BaseModuleItem(ModuleType.STEALTH));
    public static final DeferredItem<BaseModuleItem> MODULE_THORNS = ITEMS.register("module_thorns", () -> new BaseModuleItem(ModuleType.THORNS));
    public static final DeferredItem<BaseModuleItem> MODULE_NANOREPAIR = ITEMS.register("module_nanorepair", () -> new BaseModuleItem(ModuleType.NANOREPAIR));
    public static final DeferredItem<BaseModuleItem> MODULE_DRONE_BAY = ITEMS.register("module_drone_bay", () -> new BaseModuleItem(ModuleType.DRONE_BAY));
    public static final DeferredItem<BaseModuleItem> MODULE_SHIELD = ITEMS.register("module_shield", () -> new BaseModuleItem(ModuleType.SHIELD_CAP));
    public static final DeferredItem<BaseModuleItem> MODULE_ENERGY = ITEMS.register("module_energy", () -> new BaseModuleItem(ModuleType.ENERGY_OPT));
    public static final DeferredItem<BaseModuleItem> MODULE_WIRELESS_CHARGE = ITEMS.register("module_wireless_charge", () -> new BaseModuleItem(ModuleType.WIRELESS_CHARGE));

    // Block Entities
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<BaseCoreBlockEntity>> BASE_CORE_BE =
            BLOCK_ENTITIES.register("base_core", () -> BlockEntityType.Builder.of(BaseCoreBlockEntity::new, BASE_CORE_BLOCK.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<NexusDummyBlockEntity>> NEXUS_DUMMY_BE =
            BLOCK_ENTITIES.register("nexus_dummy", () -> BlockEntityType.Builder.of(NexusDummyBlockEntity::new, NEXUS_DUMMY_BLOCK.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<ControlTerminalBlockEntity>> CONTROL_TERMINAL_BE =
            BLOCK_ENTITIES.register("control_terminal", () -> BlockEntityType.Builder.of(ControlTerminalBlockEntity::new, CONTROL_TERMINAL_BLOCK.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<ShieldGateBlockEntity>> SHIELD_GATE_BE =
            BLOCK_ENTITIES.register("shield_gate", () -> BlockEntityType.Builder.of(ShieldGateBlockEntity::new, SHIELD_GATE_BLOCK.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<EnergyCollectorBlockEntity>> ENERGY_COLLECTOR_BE =
            BLOCK_ENTITIES.register("energy_collector", () -> BlockEntityType.Builder.of(EnergyCollectorBlockEntity::new, ENERGY_COLLECTOR_BLOCK.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<NexusCapacitorBlockEntity>> NEXUS_CAPACITOR_BE =
            BLOCK_ENTITIES.register("nexus_capacitor", () -> BlockEntityType.Builder.of(NexusCapacitorBlockEntity::new, NEXUS_CAPACITOR_BLOCK.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<EnergyFloorPlateBlockEntity>> ENERGY_FLOOR_PLATE_BE =
            BLOCK_ENTITIES.register("energy_floor_plate", () -> BlockEntityType.Builder.of(EnergyFloorPlateBlockEntity::new, ENERGY_FLOOR_PLATE_BLOCK.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SensorRadarBlockEntity>> SENSOR_RADAR_BE =
            BLOCK_ENTITIES.register("sensor_radar", () -> BlockEntityType.Builder.of(SensorRadarBlockEntity::new, SENSOR_RADAR_BLOCK.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<HoloTacticalTableBlockEntity>> HOLO_TABLE_BE =
            BLOCK_ENTITIES.register("holo_tactical_table", () -> BlockEntityType.Builder.of(HoloTacticalTableBlockEntity::new, HOLO_TABLE_BLOCK.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<EnergyCableBlockEntity>> ENERGY_CABLE_BE =
            BLOCK_ENTITIES.register("energy_cable", () -> BlockEntityType.Builder.of(
                    EnergyCableBlockEntity::new, ENERGY_CABLE_BLOCK.get(), UNDERGROUND_CABLE_BLOCK.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<PowerPylonBlockEntity>> POWER_PYLON_BE =
            BLOCK_ENTITIES.register("power_pylon", () -> BlockEntityType.Builder.of(PowerPylonBlockEntity::new, POWER_PYLON_BLOCK.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<TelemetryMonitorBlockEntity>> TELEMETRY_MONITOR_BE =
            BLOCK_ENTITIES.register("telemetry_monitor", () -> BlockEntityType.Builder.of(TelemetryMonitorBlockEntity::new, TELEMETRY_MONITOR.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<RelicGeneratorBlockEntity>> RELIC_GENERATOR_BE =
            BLOCK_ENTITIES.register("relic_generator", () -> BlockEntityType.Builder.of(
                    RelicGeneratorBlockEntity::new,
                    RELIC_SOLAR_ARRAY_BLOCK.get(), RELIC_RTG_CORE_BLOCK.get(), QUANTUM_CORE_TAP_BLOCK.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<DroneHangarBlockEntity>> DRONE_HANGAR_BE =
            BLOCK_ENTITIES.register("drone_hangar", () -> BlockEntityType.Builder.of(DroneHangarBlockEntity::new, DRONE_HANGAR_BLOCK.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SupplyDepotBlockEntity>> SUPPLY_DEPOT_BE =
            BLOCK_ENTITIES.register("supply_depot", () -> BlockEntityType.Builder.of(SupplyDepotBlockEntity::new, SUPPLY_DEPOT_BLOCK.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<PowerRelayPoleBlockEntity>> POWER_RELAY_POLE_BE =
            BLOCK_ENTITIES.register("power_relay_pole", () -> BlockEntityType.Builder.of(
                    PowerRelayPoleBlockEntity::new,
                    POWER_POLE_WOODEN_BLOCK.get(), POWER_RELAY_POLE_BLOCK.get(), HV_TRANSMISSION_TOWER_BLOCK.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<CoreCoolingUnitBlockEntity>> CORE_COOLING_UNIT_BE =
            BLOCK_ENTITIES.register("core_cooling_unit", () -> BlockEntityType.Builder.of(CoreCoolingUnitBlockEntity::new, CORE_COOLING_UNIT_BLOCK.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<DieselAtsControllerBlockEntity>> DIESEL_ATS_BE =
            BLOCK_ENTITIES.register("diesel_ats_controller", () -> BlockEntityType.Builder.of(DieselAtsControllerBlockEntity::new, DIESEL_ATS_BLOCK.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<DroneBlackBoxBlockEntity>> DRONE_BLACK_BOX_BE =
            BLOCK_ENTITIES.register("drone_black_box", () -> BlockEntityType.Builder.of(DroneBlackBoxBlockEntity::new, DRONE_BLACK_BOX_BLOCK.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<PrototypeAssemblyBenchBlockEntity>> PROTOTYPE_ASSEMBLY_BENCH_BE =
            BLOCK_ENTITIES.register("prototype_assembly_bench", () -> BlockEntityType.Builder.of(PrototypeAssemblyBenchBlockEntity::new, PROTOTYPE_ASSEMBLY_BENCH_BLOCK.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<DecontaminationChamberBlockEntity>> DECON_CHAMBER_BE =
            BLOCK_ENTITIES.register("decon_chamber_controller", () -> BlockEntityType.Builder.of(DecontaminationChamberBlockEntity::new, DECON_CHAMBER_BLOCK.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<DecoyBeaconBlockEntity>> DECOY_BEACON_BE =
            BLOCK_ENTITIES.register("decoy_beacon", () -> BlockEntityType.Builder.of(DecoyBeaconBlockEntity::new, DECOY_BEACON_BLOCK.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<InfectedCoreBlockEntity>> INFECTED_CORE_BE =
            BLOCK_ENTITIES.register("infected_core", () -> BlockEntityType.Builder.of(InfectedCoreBlockEntity::new, INFECTED_CORE_BLOCK.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<OutpostNodeBlockEntity>> OUTPOST_NODE_BE =
            BLOCK_ENTITIES.register("outpost_node", () -> BlockEntityType.Builder.of(OutpostNodeBlockEntity::new, OUTPOST_NODE_BLOCK.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<OutpostTeleporterBlockEntity>> OUTPOST_TELEPORTER_BE =
            BLOCK_ENTITIES.register("outpost_teleporter", () -> {
                BlockEntityType<OutpostTeleporterBlockEntity> t = BlockEntityType.Builder.of(
                        OutpostTeleporterBlockEntity::new, OUTPOST_TELEPORTER_BLOCK.get()).build(null);
                OutpostTeleporterBlockEntity.setRegisteredType(t);
                return t;
            });
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<OrbitalSupplyPodBlockEntity>> ORBITAL_SUPPLY_POD_BE =
            BLOCK_ENTITIES.register("orbital_supply_pod", () -> BlockEntityType.Builder.of(OrbitalSupplyPodBlockEntity::new, ORBITAL_SUPPLY_POD_BLOCK.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<ArkBeaconBlockEntity>> ARK_BEACON_BE =
            BLOCK_ENTITIES.register("ark_beacon", () -> BlockEntityType.Builder.of(ArkBeaconBlockEntity::new, ARK_BEACON_BLOCK.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SkyGateControllerBlockEntity>> SKY_GATE_CONTROLLER_BE =
            BLOCK_ENTITIES.register("sky_gate_controller", () -> BlockEntityType.Builder.of(SkyGateControllerBlockEntity::new, SKY_GATE_CONTROLLER_BLOCK.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<IffTransponderBlockEntity>> IFF_TRANSPONDER_BE =
            BLOCK_ENTITIES.register("iff_transponder", () -> BlockEntityType.Builder.of(IffTransponderBlockEntity::new, IFF_TRANSPONDER_BLOCK.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SporeVivariumBlockEntity>> SPORE_VIVARIUM_BE =
            BLOCK_ENTITIES.register("spore_vivarium", () -> BlockEntityType.Builder.of(SporeVivariumBlockEntity::new, SPORE_VIVARIUM_BLOCK.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<CryoPodBlockEntity>> CRYO_POD_BE =
            BLOCK_ENTITIES.register("cryo_pod", () -> BlockEntityType.Builder.of(CryoPodBlockEntity::new, CRYO_POD_BLOCK.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<TacticalLockerBlockEntity>> TACTICAL_LOCKER_BE =
            BLOCK_ENTITIES.register("tactical_locker", () -> BlockEntityType.Builder.of(TacticalLockerBlockEntity::new, TACTICAL_LOCKER_BLOCK.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<SeedZeroPedestalBlockEntity>> SEED_ZERO_PEDESTAL_BE =
            BLOCK_ENTITIES.register("seed_zero_pedestal", () -> BlockEntityType.Builder.of(SeedZeroPedestalBlockEntity::new, SEED_ZERO_PEDESTAL_BLOCK.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<PrologueBulkheadDoorBlockEntity>> PROLOGUE_BULKHEAD_DOOR_BE =
            BLOCK_ENTITIES.register("prologue_bulkhead_door", () -> BlockEntityType.Builder.of(PrologueBulkheadDoorBlockEntity::new, PROLOGUE_BULKHEAD_DOOR_BLOCK.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<VirexSpecimenTankBlockEntity>> VIREX_SPECIMEN_TANK_BE =
            BLOCK_ENTITIES.register("virex_specimen_tank", () -> BlockEntityType.Builder.of(VirexSpecimenTankBlockEntity::new, VIREX_SPECIMEN_TANK_BLOCK.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<AriaServerRackBlockEntity>> ARIA_SERVER_RACK_BE =
            BLOCK_ENTITIES.register("aria_server_rack", () -> BlockEntityType.Builder.of(AriaServerRackBlockEntity::new, ARIA_SERVER_RACK_BLOCK.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<CryoManifoldConsoleBlockEntity>> CRYO_MANIFOLD_CONSOLE_BE =
            BLOCK_ENTITIES.register("cryo_manifold_console", () -> BlockEntityType.Builder.of(CryoManifoldConsoleBlockEntity::new, CRYO_MANIFOLD_CONSOLE_BLOCK.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<FallenSoldierBlockEntity>> FALLEN_SOLDIER_BE =
            BLOCK_ENTITIES.register("fallen_soldier_block", () -> BlockEntityType.Builder.of(FallenSoldierBlockEntity::new, FALLEN_SOLDIER_BLOCK.get()).build(null));

    // Menus
    public static final DeferredHolder<MenuType<?>, MenuType<ControlTerminalMenu>> CONTROL_TERMINAL_MENU =
            MENUS.register("control_terminal", () -> IMenuTypeExtension.create(ControlTerminalMenu::new));
    public static final DeferredHolder<MenuType<?>, MenuType<ShieldGateMenu>> SHIELD_GATE_MENU =
            MENUS.register("shield_gate", () -> IMenuTypeExtension.create(ShieldGateMenu::new));
    public static final DeferredHolder<MenuType<?>, MenuType<CoreCoolingUnitMenu>> CORE_COOLING_UNIT_MENU =
            MENUS.register("core_cooling_unit", () -> IMenuTypeExtension.create(CoreCoolingUnitMenu::new));

    public static final DeferredHolder<MenuType<?>, MenuType<RadarMenu>> RADAR_MENU =
            MENUS.register("sensor_radar", () -> IMenuTypeExtension.create(RadarMenu::new));
    public static final DeferredHolder<MenuType<?>, MenuType<TacticalTableMenu>> TACTICAL_TABLE_MENU =
            MENUS.register("holo_tactical_table", () -> IMenuTypeExtension.create(TacticalTableMenu::new));
    public static final DeferredHolder<MenuType<?>, MenuType<PrototypeAssemblyMenu>> PROTOTYPE_ASSEMBLY_BENCH_MENU =
            MENUS.register("prototype_assembly_bench", () -> IMenuTypeExtension.create(PrototypeAssemblyMenu::new));

    // Sounds
    public static final DeferredHolder<SoundEvent, SoundEvent> SIREN_ALARM_SOUND = SOUNDS.register("siren_alarm",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(MOD_ID, "siren_alarm")));
    public static final DeferredHolder<SoundEvent, SoundEvent> SHIELD_HUM_SOUND = SOUNDS.register("shield_hum",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(MOD_ID, "shield_hum")));
    public static final DeferredHolder<SoundEvent, SoundEvent> MOB_TELEPORT_SOUND = SOUNDS.register("mob_teleport",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(MOD_ID, "mob_teleport")));
    public static final DeferredHolder<SoundEvent, SoundEvent> GATE_OPEN_SOUND = SOUNDS.register("gate_open",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(MOD_ID, "gate_open")));
    public static final DeferredHolder<SoundEvent, SoundEvent> GATE_CLOSE_SOUND = SOUNDS.register("gate_close",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(MOD_ID, "gate_close")));
    public static final DeferredHolder<SoundEvent, SoundEvent> SHIELD_DISABLE_SOUND = SOUNDS.register("shield_disable",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(MOD_ID, "shield_disable")));
    public static final DeferredHolder<SoundEvent, SoundEvent> SELF_DESTRUCT_SOUND = SOUNDS.register("self_destruct",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(MOD_ID, "self_destruct")));
    public static final DeferredHolder<SoundEvent, SoundEvent> INFECTED_LIQUIDATION_SOUND = SOUNDS.register("infected_liquidation",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(MOD_ID, "infected_liquidation")));
    public static final DeferredHolder<SoundEvent, SoundEvent> PROLOGUE_CRYO_WAKE_SOUND = SOUNDS.register("prologue_cryo_wake",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(MOD_ID, "prologue_cryo_wake")));
    public static final DeferredHolder<SoundEvent, SoundEvent> PROLOGUE_BREACH_ALERT_SOUND = SOUNDS.register("prologue_breach_alert",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(MOD_ID, "prologue_breach_alert")));
    public static final DeferredHolder<SoundEvent, SoundEvent> PROLOGUE_GLASS_BULKHEAD_SOUND = SOUNDS.register("prologue_glass_bulkhead",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(MOD_ID, "prologue_glass_bulkhead")));
    public static final DeferredHolder<SoundEvent, SoundEvent> PROLOGUE_DECON_GLITCH_SOUND = SOUNDS.register("prologue_decon_glitch",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(MOD_ID, "prologue_decon_glitch")));
    public static final DeferredHolder<SoundEvent, SoundEvent> PROLOGUE_LIFT_WARNING_SOUND = SOUNDS.register("prologue_lift_warning",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(MOD_ID, "prologue_lift_warning")));
    public static final DeferredHolder<SoundEvent, SoundEvent> PROLOGUE_FINAL_10S_SOUND = SOUNDS.register("prologue_final_10s",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(MOD_ID, "prologue_final_10s")));
    public static final DeferredHolder<SoundEvent, SoundEvent> PROLOGUE_MELTDOWN_ESCAPE_SOUND = SOUNDS.register("prologue_meltdown_escape",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(MOD_ID, "prologue_meltdown_escape")));
    public static final DeferredHolder<SoundEvent, SoundEvent> CRYO_UNSEAL_SOUND = SOUNDS.register("cryo_unseal",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(MOD_ID, "cryo_unseal")));
    public static final DeferredHolder<SoundEvent, SoundEvent> LOCKER_OPEN_SOUND = SOUNDS.register("locker_open",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(MOD_ID, "locker_open")));
    public static final DeferredHolder<SoundEvent, SoundEvent> CUTTER_WELD_SOUND = SOUNDS.register("cutter_weld",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(MOD_ID, "cutter_weld")));
    public static final DeferredHolder<SoundEvent, SoundEvent> SHOCKWAVE_BOOM_SOUND = SOUNDS.register("shockwave_boom",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(MOD_ID, "shockwave_boom")));
    // V16.1 A.R.I.A. + Callsign voice SoundEvents (#89)
    public static final DeferredHolder<SoundEvent, SoundEvent> NAME_KAITO_SOUND = SOUNDS.register("name_kaito",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(MOD_ID, "name_kaito")));
    public static final DeferredHolder<SoundEvent, SoundEvent> NAME_NIKITA_SOUND = SOUNDS.register("name_nikita",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(MOD_ID, "name_nikita")));
    public static final DeferredHolder<SoundEvent, SoundEvent> NAME_KAITO_NIKITA_SOUND = SOUNDS.register("name_kaito_nikita",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(MOD_ID, "name_kaito_nikita")));
    public static final DeferredHolder<SoundEvent, SoundEvent> NAME_SPECIALIST_SOUND = SOUNDS.register("name_specialist",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(MOD_ID, "name_specialist")));
    public static final DeferredHolder<SoundEvent, SoundEvent> NAME_SPECIALISTS_SOUND = SOUNDS.register("name_specialists",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(MOD_ID, "name_specialists")));
    public static final DeferredHolder<SoundEvent, SoundEvent> ARIA_IMMUNITY_WAKE_SOUND = SOUNDS.register("aria_immunity_wake",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(MOD_ID, "aria_immunity_wake")));
    public static final DeferredHolder<SoundEvent, SoundEvent> ARIA_LOCKER_DRESSED_SOUND = SOUNDS.register("aria_locker_dressed",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(MOD_ID, "aria_locker_dressed")));
    public static final DeferredHolder<SoundEvent, SoundEvent> ARIA_SEED_ZERO_PICKUP_SOUND = SOUNDS.register("aria_seed_zero_pickup",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(MOD_ID, "aria_seed_zero_pickup")));
    public static final DeferredHolder<SoundEvent, SoundEvent> ARIA_T5_BREACH_SOUND = SOUNDS.register("aria_t5_breach",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(MOD_ID, "aria_t5_breach")));
    public static final DeferredHolder<SoundEvent, SoundEvent> ARIA_CORE_T0_TRANSFER_SOUND = SOUNDS.register("aria_core_t0_transfer",
            () -> SoundEvent.createVariableRangeEvent(ResourceLocation.fromNamespaceAndPath(MOD_ID, "aria_core_t0_transfer")));

    // 4 Split Creative Tabs (replaces single NEXUS_TAB)
    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> NEXUS_TAB = CREATIVE_TABS.register("basenexus_core_grid",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.basenexus.core_grid"))
                    .icon(() -> BASE_CORE_ITEM.get().getDefaultInstance())
                    .displayItems((params, output) -> {
                        output.accept(BASE_CORE_ITEM.get());
                        output.accept(CONTROL_TERMINAL_ITEM.get());
                        output.accept(CORE_COOLING_UNIT_ITEM.get());
                        output.accept(DIESEL_ATS_ITEM.get());
                        output.accept(TELEMETRY_MONITOR_ITEM.get());
                        output.accept(PROTOTYPE_ASSEMBLY_BENCH_ITEM.get());
                        output.accept(CORE_REPAIR_KIT.get());
                        output.accept(CORE_RECONSTRUCTOR.get());
                        output.accept(CORE_UPGRADER_T1.get());
                        output.accept(CORE_UPGRADER_T2.get());
                        output.accept(CORE_UPGRADER_T3.get());
                        output.accept(CORE_UPGRADER_T4.get());
                        output.accept(CORE_UPGRADER_T5.get());
                        output.accept(CORE_MEMORY_SEED.get());
                        output.accept(NEXUS_RELIC_KEY.get());
                        output.accept(NEXUS_PDA.get());
                        output.accept(PDA_BLUEPRINT.get());
                        output.accept(ALLY_LINKER.get());
                        output.accept(RTS_BUILDER_TOOL.get());
                        output.accept(LORE_DATA_PAD.get());
                        output.accept(ENERGY_COLLECTOR_ITEM.get());
                        output.accept(NEXUS_CAPACITOR_ITEM.get());
                        output.accept(ENERGY_FLOOR_PLATE_ITEM.get());
                        output.accept(ENERGY_CABLE_ITEM.get());
                        output.accept(UNDERGROUND_CABLE_ITEM.get());
                        output.accept(POWER_POLE_WOODEN_ITEM.get());
                        output.accept(POWER_RELAY_POLE_ITEM.get());
                        output.accept(HV_TRANSMISSION_TOWER_ITEM.get());
                        output.accept(POWER_PYLON_ITEM.get());
                        output.accept(RELIC_SOLAR_ARRAY_ITEM.get());
                        output.accept(RELIC_RTG_CORE_ITEM.get());
                        output.accept(QUANTUM_CORE_TAP_ITEM.get());
                        output.accept(EMERGENCY_SPARK_CAPACITOR.get());
                        output.accept(MYCELIUM_OSCILLOSCOPE.get());
                        output.accept(THERMAL_CUTTER.get());
                        output.accept(OUTPOST_TELEPORTER_ITEM.get());
                        output.accept(CRYO_POD_ITEM.get());
                        output.accept(TACTICAL_LOCKER_ITEM.get());
                        output.accept(SEED_ZERO_PEDESTAL_ITEM.get());
                        output.accept(ARIA_SERVER_RACK_ITEM.get());
                        output.accept(CRYO_MANIFOLD_CONSOLE_ITEM.get());
                        output.accept(SEED_ZERO_CASE.get());
                    })
                    .build());

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> NEXUS_DEFENSE_TAB = CREATIVE_TABS.register("basenexus_defense_drones",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.basenexus.defense_drones"))
                    .icon(() -> DRONE_HANGAR_ITEM.get().getDefaultInstance())
                    .displayItems((params, output) -> {
                        output.accept(SHIELD_GATE_ITEM.get());
                        output.accept(SENSOR_RADAR_ITEM.get());
                        output.accept(HOLO_TABLE_ITEM.get());
                        output.accept(DECOY_BEACON_ITEM.get());
                        output.accept(DECON_CHAMBER_ITEM.get());
                        output.accept(IFF_TRANSPONDER_ITEM.get());
                        output.accept(DRONE_HANGAR_ITEM.get());
                        output.accept(SUPPLY_DEPOT_ITEM.get());
                        output.accept(DRONE_BLACK_BOX_ITEM.get());
                        output.accept(DRONE_CORE_BUILDER.get());
                        output.accept(DRONE_CORE_LOGISTICS.get());
                        output.accept(DRONE_CORE_SCOUT.get());
                        output.accept(DRONE_CORE_EVACUATOR.get());
                        output.accept(MODULE_OVERDRIVE.get());
                        output.accept(MODULE_CRYO.get());
                        output.accept(MODULE_CLIMATE.get());
                        output.accept(MODULE_RANGE.get());
                        output.accept(MODULE_BACKUP_CHARGE.get());
                        output.accept(MODULE_EMERGENCY.get());
                        output.accept(MODULE_AUTO_DESTRUCT.get());
                        output.accept(MODULE_STEALTH.get());
                        output.accept(MODULE_THORNS.get());
                        output.accept(MODULE_NANOREPAIR.get());
                        output.accept(MODULE_DRONE_BAY.get());
                        output.accept(MODULE_SHIELD.get());
                        output.accept(MODULE_ENERGY.get());
                        output.accept(MODULE_WIRELESS_CHARGE.get());
                        output.accept(EMP_DISRUPTOR.get());
                        output.accept(CRYO_CHARGE.get());
                        output.accept(POCKET_AEGIS_GENERATOR.get());
                        output.accept(JTAC_DESIGNATOR.get());
                    })
                    .build());

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> NEXUS_BIO_TAB = CREATIVE_TABS.register("basenexus_bio_endgame",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.basenexus.bio_endgame"))
                    .icon(() -> INFECTED_CORE_ITEM.get().getDefaultInstance())
                    .displayItems((params, output) -> {
                        output.accept(INFECTED_CORE_ITEM.get());
                        output.accept(OUTPOST_NODE_ITEM.get());
                        output.accept(ORBITAL_SUPPLY_POD_ITEM.get());
                        output.accept(ARK_BEACON_ITEM.get());
                        output.accept(SKY_GATE_CONTROLLER_ITEM.get());
                        output.accept(SPORE_VIVARIUM_ITEM.get());
                        output.accept(VIREX_SPECIMEN_TANK_ITEM.get());
                        output.accept(VITRIFIED_CRATER_SLAG_ITEM.get());
                        output.accept(SCORCHED_MYCELIUM_ITEM.get());
                        output.accept(CHARRED_FLESH_CRUST_ITEM.get());
                        output.accept(EMBER_ASH_LAYER_ITEM.get());
                        output.accept(FALLEN_SOLDIER_ITEM.get());
                        output.accept(AEGIS_DOGTAG.get());
                        output.accept(BROKEN_RIFLE_PARTS.get());
                        output.accept(ENCRYPTED_LOG_DATAPAD.get());
                        output.accept(BIO_CONTAINMENT_CAPSULE.get());
                        output.accept(BIO_FILTER_MASK.get());
                        output.accept(HACKING_DEVICE.get());
                        output.accept(LIQUIDATION_CODE.get());
                    })
                    .build());

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> NEXUS_COMPAT_TAB = CREATIVE_TABS.register("basenexus_compat",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.basenexus.compat"))
                    .icon(() -> KINETIC_TURRET_PEDESTAL_ITEM.get().getDefaultInstance())
                    .displayItems((params, output) -> {
                        output.accept(KINETIC_TURRET_PEDESTAL_ITEM.get());
                        if (ModIntegrations.hasCreate()) {
                            CreateCompat.addToCreativeTab(output);
                            output.accept(KINETIC_EXPANDER_CARD.get());
                        }
                    })
                    .build());

    public BaseNexusMod(IEventBus modEventBus, ModContainer modContainer) {
        BLOCKS.register(modEventBus);
        ITEMS.register(modEventBus);
        ENTITIES.register(modEventBus);
        modEventBus.addListener((net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent e) -> {
            e.put(NEXUS_DRONE_ENTITY.get(), com.basenexus.entity.NexusDroneEntity.createAttributes().build());
            e.put(ARK_TURRET_ENTITY.get(), com.basenexus.entity.ArkTurretEntity.createAttributes().build());
        });
        BLOCK_ENTITIES.register(modEventBus);
        MENUS.register(modEventBus);
        
        SOUNDS.register(modEventBus);
        CREATIVE_TABS.register(modEventBus);
        MOB_EFFECTS.register(modEventBus);
        CONDITION_CODECS.register(modEventBus);

        if (ModIntegrations.hasCreate()) {
            CreateCompat.init(modEventBus);
        }

        modEventBus.addListener(NexusPackets::register);
        modEventBus.addListener((RegisterCapabilitiesEvent e) -> {
            e.registerBlockEntity(Capabilities.EnergyStorage.BLOCK, BASE_CORE_BE.get(), (be, side) -> be.getEnergyStorage());
            e.registerBlockEntity(Capabilities.FluidHandler.BLOCK, BASE_CORE_BE.get(), (be, side) -> be.getFluidHandler());
            e.registerBlockEntity(Capabilities.ItemHandler.BLOCK, BASE_CORE_BE.get(), (be, side) -> be.getItemHandler());
            e.registerBlockEntity(Capabilities.EnergyStorage.BLOCK, NEXUS_DUMMY_BE.get(), (be, side) -> be.getDelegatedEnergyStorage(side));
            e.registerBlockEntity(Capabilities.FluidHandler.BLOCK, NEXUS_DUMMY_BE.get(), (be, side) -> be.getDelegatedFluidHandler(side));
            e.registerBlockEntity(Capabilities.ItemHandler.BLOCK, NEXUS_DUMMY_BE.get(), (be, side) -> be.getDelegatedItemHandler(side));
            e.registerBlockEntity(Capabilities.EnergyStorage.BLOCK, OUTPOST_NODE_BE.get(), (be, side) -> be.getEnergyStorage());
            e.registerBlockEntity(Capabilities.EnergyStorage.BLOCK, OUTPOST_TELEPORTER_BE.get(), (be, side) -> be.getEnergyStorage());
            e.registerBlockEntity(Capabilities.EnergyStorage.BLOCK, NEXUS_CAPACITOR_BE.get(), (be, side) -> be.getEnergyStorage());
            e.registerBlockEntity(Capabilities.EnergyStorage.BLOCK, ENERGY_CABLE_BE.get(), (be, side) -> be.getEnergyStorage());
            e.registerBlockEntity(Capabilities.EnergyStorage.BLOCK, POWER_PYLON_BE.get(), (be, side) -> be.getEnergyStorage());
            e.registerBlockEntity(Capabilities.EnergyStorage.BLOCK, POWER_RELAY_POLE_BE.get(), (be, side) -> be.getEnergyStorage());
            e.registerBlockEntity(Capabilities.EnergyStorage.BLOCK, ENERGY_COLLECTOR_BE.get(), (be, side) -> be.getEnergyStorage());
            e.registerBlockEntity(Capabilities.EnergyStorage.BLOCK, ENERGY_FLOOR_PLATE_BE.get(), (be, side) -> be.getEnergyStorage());
            e.registerBlockEntity(Capabilities.EnergyStorage.BLOCK, DRONE_HANGAR_BE.get(), (be, side) -> be.getEnergyStorage());
            e.registerBlockEntity(Capabilities.EnergyStorage.BLOCK, SENSOR_RADAR_BE.get(), (be, side) -> be.getEnergyStorage());
            e.registerBlockEntity(Capabilities.EnergyStorage.BLOCK, SUPPLY_DEPOT_BE.get(), (be, side) -> be.getEnergyStorage());
            e.registerBlockEntity(Capabilities.EnergyStorage.BLOCK, TELEMETRY_MONITOR_BE.get(), (be, side) -> be.getEnergyStorage());
            e.registerBlockEntity(Capabilities.EnergyStorage.BLOCK, RELIC_GENERATOR_BE.get(), (be, side) -> be.getEnergyStorage());
            e.registerBlockEntity(Capabilities.EnergyStorage.BLOCK, PROTOTYPE_ASSEMBLY_BENCH_BE.get(), (be, side) -> be.getEnergyStorage());
            e.registerBlockEntity(Capabilities.EnergyStorage.BLOCK, DECON_CHAMBER_BE.get(), (be, side) -> be.getEnergyStorage());
            e.registerBlockEntity(Capabilities.EnergyStorage.BLOCK, DECOY_BEACON_BE.get(), (be, side) -> be.getEnergyStorage());
            e.registerBlockEntity(Capabilities.EnergyStorage.BLOCK, SPORE_VIVARIUM_BE.get(), (be, side) -> be.getEnergyStorage());
            e.registerBlockEntity(Capabilities.FluidHandler.BLOCK, CORE_COOLING_UNIT_BE.get(), (be, side) -> be.getFluidHandler());
            e.registerBlockEntity(Capabilities.FluidHandler.BLOCK, DECON_CHAMBER_BE.get(), (be, side) -> be.getFluidHandler());
        });

        NeoForge.EVENT_BUS.register(new BaseProtectionEvents());
        NeoForge.EVENT_BUS.register(new TacticalArtifactsAndPhoenixHandler());
        NeoForge.EVENT_BUS.register(new com.basenexus.prologue.PrologueEvents());
        NeoForge.EVENT_BUS.register(com.basenexus.compat.SporeBridgeCompat.class);
        NeoForge.EVENT_BUS.register(com.basenexus.compat.HordesOfflineGuard.class);
        NeoForge.EVENT_BUS.register(com.basenexus.compat.EasyNpcCompat.class);
        NeoForge.EVENT_BUS.register(com.basenexus.event.OutpostRescueEvents.class);
        NeoForge.EVENT_BUS.register(new com.basenexus.world.WorldPoiDirector());
        com.basenexus.compat.LostCitiesSporeCompat.registerIfPresent();
        NeoForge.EVENT_BUS.addListener(com.basenexus.command.BaseNexusCommand::register);
        NeoForge.EVENT_BUS.addListener(com.basenexus.command.BaseNexusAdminCommand::onRegisterCommands);
        NeoForge.EVENT_BUS.addListener(com.basenexus.command.PrologueCommand::register);
        BaseProtectionEvents.registerModCompat();

        com.basenexus.prologue.PrologueMeltdownDirector.setNpcSpawnHook((sl, pos, yaw, label) ->
                com.basenexus.compat.EasyNpcCompat.spawnSecurityGuard(sl, pos, label) != null);
        com.basenexus.prologue.PrologueMeltdownDirector.setGuardTickHook(
                com.basenexus.compat.EasyNpcCompat::tickGuards);
        com.basenexus.block.HoloTacticalTableBlockEntity.setOperateAnimHook((sp, animId) ->
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayersTrackingEntity(sp,
                        new NexusPackets.PlayerAnimSyncPayload(sp.getUUID(), animId, false, 5)));
        com.basenexus.compat.EasyNpcCompat.setRadioCalloutListener((sl, guard, langKey) -> {
            Component msg = Component.translatable(langKey);
            for (net.minecraft.server.level.ServerPlayer sp : sl.getPlayers(p -> p.distanceToSqr(guard) <= 64.0D * 64.0D)) {
                sp.displayClientMessage(msg, false);
            }
        });
        com.basenexus.prologue.PrologueMeltdownDirector.setCueListener((sl, target, cueId, speaker, rgb, ms) ->
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(target,
                        new NexusPackets.PrologueSubtitlePayload(cueId)));
        com.basenexus.prologue.PrologueMeltdownDirector.setCallsignCueListener((sl, target, cueId, csKey, display) ->
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(target,
                        new NexusPackets.PrologueCallsignCuePayload(cueId, csKey, display)));
        com.basenexus.prologue.PrologueMeltdownDirector.setEffectListener((sl, target, effectId, ticks, intensity) ->
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(target,
                        new NexusPackets.PrologueEffectPayload(effectId, ticks, intensity)));
        com.basenexus.prologue.PrologueMeltdownDirector.setCraterVaultSyncListener((sl, target, vaultPos) ->
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(target,
                        new NexusPackets.CraterVaultSyncPayload(vaultPos)));
        com.basenexus.prologue.PrologueMeltdownDirector.setWorldStartSyncListener((sl, target, defName) ->
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(target,
                        new NexusPackets.WorldStartChoiceSyncPayload(defName)));
        com.basenexus.prologue.PrologueMeltdownDirector.setWaypointSyncListener((sl, target, key, wpPos, rgb) ->
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(target,
                        new NexusPackets.PrologueWaypointPayload(key, wpPos == null ? net.minecraft.core.BlockPos.ZERO : wpPos, rgb)));
        com.basenexus.prologue.PrologueMeltdownDirector.setAvatarSyncListener((sl, target, subUuid, cryo, backCase) ->
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(target,
                        new NexusPackets.PrologueAvatarSyncPayload(subUuid, cryo, backCase)));
        com.basenexus.prologue.PrologueMeltdownDirector.setPdaDormantSyncListener((sl, target, dormant) ->
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(target,
                        new NexusPackets.PdaDormantSyncPayload(dormant)));
        com.basenexus.prologue.PrologueMeltdownDirector.setLobbySyncListener((sl, data, progress) -> {
            java.util.List<net.minecraft.server.level.ServerPlayer> players =
                    com.basenexus.prologue.PrologueEvents.getOnlineParticipants(sl, data);
            java.util.List<NexusPackets.PrologueLobbyPlayer> entries = new java.util.ArrayList<>(players.size());
            for (net.minecraft.server.level.ServerPlayer p : players) {
                boolean isHost = p.hasPermissions(2)
                        || (data.getHostUuid() != null && data.getHostUuid().equals(p.getUUID()));
                entries.add(new NexusPackets.PrologueLobbyPlayer(
                        p.getUUID(), p.getGameProfile().getName(),
                        data.getPlayerCallsign(p.getUUID(), p.getGameProfile().getName()),
                        data.isReady(p.getUUID()), isHost));
            }
            boolean autoOpen = data.getState() == com.basenexus.prologue.PrologueSavedData.State.LOBBY
                    && data.getLobbyTicks() <= 5;
            String stateName = data.getState().name();
            for (net.minecraft.server.level.ServerPlayer p : players) {
                boolean isHost = p.hasPermissions(2)
                        || (data.getHostUuid() != null && data.getHostUuid().equals(p.getUUID()));
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(p,
                        new NexusPackets.PrologueLobbySyncPayload(stateName, progress, entries, isHost, autoOpen));
            }
        });

        modContainer.registerConfig(ModConfig.Type.COMMON, BaseNexusConfig.SPEC);

        ModIntegrations.logDetected();
        com.basenexus.compat.PubertyModCompat.logDetected();
    }
}
