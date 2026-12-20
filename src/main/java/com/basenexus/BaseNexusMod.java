package com.basenexus;

import com.basenexus.block.*;
import com.basenexus.client.*;
import com.basenexus.compat.ModIntegrations;
import com.basenexus.compat.create.CreateCompat;
import com.basenexus.config.BaseNexusConfig;
import com.basenexus.entity.NexusDroneEntity;
import com.basenexus.event.BaseProtectionEvents;
import com.basenexus.item.*;
import com.basenexus.item.BaseModuleItem.ModuleType;
import com.basenexus.menu.ControlTerminalMenu;
import com.basenexus.menu.ShieldGateMenu;
import net.minecraft.world.item.BlockItem;
import com.basenexus.menu.TacticalTableMenu;
import com.basenexus.menu.RadarMenu;
import com.basenexus.network.NexusPackets;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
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
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.bernie.geckolib.animatable.GeoAnimatable;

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
    public static final DeferredRegister<CreativeModeTab> CREATIVE_TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, MOD_ID);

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

    // Block Items
    public static final DeferredItem<NexusGeoBlockItem> BASE_CORE_ITEM = ITEMS.register("base_core",
            () -> new NexusGeoBlockItem(BASE_CORE_BLOCK.get(), new Item.Properties()));
    public static final DeferredItem<ControlTerminalItem> CONTROL_TERMINAL_ITEM = ITEMS.register("control_terminal",
            () -> new ControlTerminalItem(CONTROL_TERMINAL_BLOCK.get(), new Item.Properties()));
    public static final DeferredItem<ShieldGateItem> SHIELD_GATE_ITEM = ITEMS.register("shield_gate",
            () -> new ShieldGateItem(SHIELD_GATE_BLOCK.get(), new Item.Properties()));

    // Tools, PDA & Upgraders
    public static final DeferredItem<NexusPdaItem> NEXUS_PDA = ITEMS.register("nexus_pda", NexusPdaItem::new);
    public static final DeferredItem<PdaBlueprintItem> PDA_BLUEPRINT = ITEMS.register("pda_blueprint", PdaBlueprintItem::new);
    public static final DeferredItem<CoreRepairKitItem> CORE_REPAIR_KIT = ITEMS.register("core_repair_kit", CoreRepairKitItem::new);
    public static final DeferredItem<AllyLinkerItem> ALLY_LINKER = ITEMS.register("ally_linker", AllyLinkerItem::new);
    public static final DeferredItem<CoreUpgraderItem> CORE_UPGRADER_T1 = ITEMS.register("core_upgrader_t1", () -> new CoreUpgraderItem(1));
    public static final DeferredItem<CoreUpgraderItem> CORE_UPGRADER_T2 = ITEMS.register("core_upgrader_t2", () -> new CoreUpgraderItem(2));
    public static final DeferredItem<CoreUpgraderItem> CORE_UPGRADER_T3 = ITEMS.register("core_upgrader_t3", () -> new CoreUpgraderItem(3));
    public static final DeferredItem<Item> NEXUS_RELIC_KEY = ITEMS.register("nexus_relic_key", () -> new Item(new Item.Properties().stacksTo(16).rarity(net.minecraft.world.item.Rarity.EPIC)));
    public static final DeferredBlock<com.basenexus.block.TelemetryMonitorBlock> TELEMETRY_MONITOR = BLOCKS.register("telemetry_monitor", com.basenexus.block.TelemetryMonitorBlock::new);
    public static final DeferredItem<net.minecraft.world.item.BlockItem> TELEMETRY_MONITOR_ITEM = ITEMS.register("telemetry_monitor", () -> new net.minecraft.world.item.BlockItem(TELEMETRY_MONITOR.get(), new Item.Properties()));
    public static final DeferredItem<com.basenexus.item.RtsBuilderToolItem> RTS_BUILDER_TOOL = ITEMS.register("rts_builder_tool", com.basenexus.item.RtsBuilderToolItem::new);

    // 6 Core Modules
    public static final DeferredItem<BaseModuleItem> MODULE_OVERDRIVE = ITEMS.register("module_overdrive", () -> new BaseModuleItem(ModuleType.OVERDRIVE));
    public static final DeferredItem<BaseModuleItem> MODULE_CRYO = ITEMS.register("module_cryo", () -> new BaseModuleItem(ModuleType.CRYO));
    public static final DeferredItem<BaseModuleItem> MODULE_CLIMATE = ITEMS.register("module_climate", () -> new BaseModuleItem(ModuleType.CLIMATE));
    public static final DeferredItem<BaseModuleItem> MODULE_RANGE = ITEMS.register("module_range", () -> new BaseModuleItem(ModuleType.RANGE));
    public static final DeferredItem<BaseModuleItem> MODULE_BACKUP_CHARGE = ITEMS.register("module_backup_charge", () -> new BaseModuleItem(ModuleType.BACKUP_CHARGE));
    public static final DeferredItem<BaseModuleItem> MODULE_EMERGENCY = ITEMS.register("module_emergency", () -> new BaseModuleItem(ModuleType.EMERGENCY));
    public static final DeferredItem<BaseModuleItem> MODULE_AUTO_DESTRUCT = ITEMS.register("module_auto_destruct", () -> new BaseModuleItem(ModuleType.AUTO_DESTRUCT));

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
            BLOCK_ENTITIES.register("energy_cable", () -> BlockEntityType.Builder.of(EnergyCableBlockEntity::new, ENERGY_CABLE_BLOCK.get()).build(null));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<PowerPylonBlockEntity>> POWER_PYLON_BE =
            BLOCK_ENTITIES.register("power_pylon", () -> BlockEntityType.Builder.of(PowerPylonBlockEntity::new, POWER_PYLON_BLOCK.get()).build(null));

    // Menus
    public static final DeferredHolder<MenuType<?>, MenuType<ControlTerminalMenu>> CONTROL_TERMINAL_MENU =
            MENUS.register("control_terminal", () -> IMenuTypeExtension.create(ControlTerminalMenu::new));
    public static final DeferredHolder<MenuType<?>, MenuType<ShieldGateMenu>> SHIELD_GATE_MENU =
            MENUS.register("shield_gate", () -> IMenuTypeExtension.create(ShieldGateMenu::new));

    public static final DeferredHolder<MenuType<?>, MenuType<RadarMenu>> RADAR_MENU =
            MENUS.register("sensor_radar", () -> IMenuTypeExtension.create(RadarMenu::new));
    public static final DeferredHolder<MenuType<?>, MenuType<TacticalTableMenu>> TACTICAL_TABLE_MENU =
            MENUS.register("holo_tactical_table", () -> IMenuTypeExtension.create(TacticalTableMenu::new));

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

    // Dedicated Creative Tab
    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> NEXUS_TAB = CREATIVE_TABS.register("basenexus_tab",
            () -> CreativeModeTab.builder()
                    .title(Component.translatable("itemGroup.basenexus"))
                    .icon(() -> BASE_CORE_ITEM.get().getDefaultInstance())
                    .displayItems((params, output) -> {
                        output.accept(BASE_CORE_ITEM.get());
                        output.accept(CONTROL_TERMINAL_ITEM.get());
                        output.accept(SHIELD_GATE_ITEM.get());
                        if (ModIntegrations.hasCreate()) {
                            CreateCompat.addToCreativeTab(output);
                        }
                        output.accept(NEXUS_PDA.get());
                        output.accept(PDA_BLUEPRINT.get());
                        output.accept(CORE_REPAIR_KIT.get());
                        output.accept(ALLY_LINKER.get());
                        output.accept(CORE_UPGRADER_T1.get());
                        output.accept(CORE_UPGRADER_T2.get());
                        output.accept(CORE_UPGRADER_T3.get());
            output.accept(NEXUS_RELIC_KEY.get());
            output.accept(RTS_BUILDER_TOOL.get());
            output.accept(TELEMETRY_MONITOR_ITEM.get());
                        output.accept(MODULE_OVERDRIVE.get());
                        output.accept(MODULE_CRYO.get());
                        output.accept(MODULE_CLIMATE.get());
                        output.accept(MODULE_RANGE.get());
                        output.accept(MODULE_BACKUP_CHARGE.get());
                        output.accept(MODULE_EMERGENCY.get());
                        output.accept(MODULE_AUTO_DESTRUCT.get());
                        output.accept(ENERGY_COLLECTOR_ITEM.get());
                        output.accept(NEXUS_CAPACITOR_ITEM.get());
                        output.accept(ENERGY_FLOOR_PLATE_ITEM.get());
                        output.accept(SENSOR_RADAR_ITEM.get());
                        output.accept(HOLO_TABLE_ITEM.get());
                        output.accept(ENERGY_CABLE_ITEM.get());
                        output.accept(POWER_PYLON_ITEM.get());

                    })
                    .build());

    public BaseNexusMod(IEventBus modEventBus, ModContainer modContainer) {
        BLOCKS.register(modEventBus);
        ITEMS.register(modEventBus);
        ENTITIES.register(modEventBus);
        modEventBus.addListener((net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent e) -> e.put(NEXUS_DRONE_ENTITY.get(), com.basenexus.entity.NexusDroneEntity.createAttributes().build()));
        BLOCK_ENTITIES.register(modEventBus);
        MENUS.register(modEventBus);
        
        SOUNDS.register(modEventBus);
        CREATIVE_TABS.register(modEventBus);

        if (ModIntegrations.hasCreate()) {
            CreateCompat.init(modEventBus);
        }

        modEventBus.addListener(NexusPackets::register);
        modEventBus.addListener((RegisterCapabilitiesEvent e) -> {
            e.registerBlockEntity(Capabilities.EnergyStorage.BLOCK, BASE_CORE_BE.get(), (be, side) -> be.getEnergyStorage());
            e.registerBlockEntity(Capabilities.EnergyStorage.BLOCK, NEXUS_DUMMY_BE.get(), (be, side) -> {
                if (be.getLevel() != null && be.getMasterPos() != null
                        && be.getLevel().getBlockEntity(be.getMasterPos()) instanceof BaseCoreBlockEntity core) {
                    return core.getEnergyStorage();
                }
                return null;
            });
            e.registerBlockEntity(Capabilities.EnergyStorage.BLOCK, NEXUS_CAPACITOR_BE.get(), (be, side) -> be.getEnergyStorage());
            e.registerBlockEntity(Capabilities.EnergyStorage.BLOCK, ENERGY_CABLE_BE.get(), (be, side) -> be.getEnergyStorage());
            e.registerBlockEntity(Capabilities.EnergyStorage.BLOCK, POWER_PYLON_BE.get(), (be, side) -> be.getEnergyStorage());
        });

        NeoForge.EVENT_BUS.register(new BaseProtectionEvents());
        BaseProtectionEvents.registerModCompat();

        modContainer.registerConfig(ModConfig.Type.COMMON, BaseNexusConfig.SPEC);
        if (FMLEnvironment.dist == Dist.CLIENT) {
            modContainer.registerExtensionPoint(IConfigScreenFactory.class, (mc, parent) -> new BaseNexusConfigScreen(parent));
            modEventBus.addListener((EntityRenderersEvent.RegisterRenderers e) -> {
                e.registerBlockEntityRenderer(BASE_CORE_BE.get(), BaseCoreRenderer::new);
                e.registerBlockEntityRenderer(CONTROL_TERMINAL_BE.get(), ControlTerminalRenderer::new);
                e.registerBlockEntityRenderer(SHIELD_GATE_BE.get(), ShieldGateRenderer::new);
                e.registerBlockEntityRenderer(SENSOR_RADAR_BE.get(), SensorRadarRenderer::new);
                e.registerBlockEntityRenderer(HOLO_TABLE_BE.get(), HoloTableRenderer::new);
                e.registerBlockEntityRenderer(POWER_PYLON_BE.get(), PowerPylonRenderer::new);
            });
            modEventBus.addListener((RegisterMenuScreensEvent e) -> {
                e.register(CONTROL_TERMINAL_MENU.get(), ControlTerminalScreen::new);
                e.register(SHIELD_GATE_MENU.get(), ShieldGateScreen::new);
                e.register(RADAR_MENU.get(), RadarScreen::new);
                e.register(TACTICAL_TABLE_MENU.get(), TacticalTableScreen::new);
            });
            modEventBus.addListener((RegisterClientExtensionsEvent e) -> {
                registerGeoItemClient(e, BASE_CORE_ITEM.get(), "geo/block/base_core_t1.geo.json", "textures/block/base_core_t1_pedestal.png", "animations/block/base_core_t1.animation.json",
                        List.of("root", "pedestal"),
                        List.of(
                                MultiPartGeoLayer.PartSpec.of(ResourceLocation.fromNamespaceAndPath(MOD_ID, "textures/block/base_core_t1_pylon.png"), "pylons"),
                                MultiPartGeoLayer.PartSpec.of(ResourceLocation.fromNamespaceAndPath(MOD_ID, "textures/block/base_core_t1_stabilizer.png"), "stabilizers"),
                                MultiPartGeoLayer.PartSpec.fullBright(ResourceLocation.fromNamespaceAndPath(MOD_ID, "textures/block/base_core_t1_ring.png"), "ring_inner", "ring_outer", "ring_apex"),
                                MultiPartGeoLayer.PartSpec.fullBright(ResourceLocation.fromNamespaceAndPath(MOD_ID, "textures/block/base_core_t1_crystal.png"), "crystal", "crystal_shards")
                        ));
                registerGeoItemClient(e, CONTROL_TERMINAL_ITEM.get(), "geo/block/control_terminal.geo.json", "textures/block/control_terminal.png", "animations/block/control_terminal.animation.json",
                        List.of("base", "pedestal"),
                        List.of(
                                MultiPartGeoLayer.PartSpec.fullBright(ResourceLocation.fromNamespaceAndPath(MOD_ID, "textures/block/control_terminal_glowmask.png"), "holo_screen", "emitters")
                        ));
                registerGeoItemClient(e, SHIELD_GATE_ITEM.get(), "geo/block/shield_gate.geo.json", "textures/block/shield_gate_plinth.png", "animations/block/shield_gate.animation.json",
                        List.of("gate_plinth"),
                        List.of(
                                MultiPartGeoLayer.PartSpec.of(ResourceLocation.fromNamespaceAndPath(MOD_ID, "textures/block/shield_gate_post.png"), "gate_posts"),
                                MultiPartGeoLayer.PartSpec.of(ResourceLocation.fromNamespaceAndPath(MOD_ID, "textures/block/shield_gate_arch.png"), "gate_arch"),
                                MultiPartGeoLayer.PartSpec.fullBright(ResourceLocation.fromNamespaceAndPath(MOD_ID, "textures/block/shield_gate_glowmask.png"), "gate_emitters")
                        ));
                registerGeoItemClient(e, CORE_REPAIR_KIT.get(), "geo/item/core_repair_kit.geo.json", "textures/item/core_repair_kit_3d.png", "animations/item/core_repair_kit.animation.json",
                        List.of("wrench_body", "wrench_head"),
                        List.of(
                                MultiPartGeoLayer.PartSpec.fullBright(ResourceLocation.fromNamespaceAndPath(MOD_ID, "textures/item/core_repair_kit_3d_glowmask.png"), "wrench_core")
                        ));
                registerGeoItemClient(e, ALLY_LINKER.get(), "geo/item/ally_linker.geo.json", "textures/item/ally_linker_3d.png", "animations/item/ally_linker.animation.json",
                        List.of("linker_body"),
                        List.of(
                                MultiPartGeoLayer.PartSpec.fullBright(ResourceLocation.fromNamespaceAndPath(MOD_ID, "textures/item/ally_linker_3d_glowmask.png"), "linker_screen", "emitter_tip")
                        ));
                registerGeoItemClient(e, NEXUS_PDA.get(), "geo/item/nexus_pda.geo.json", "textures/item/nexus_pda_3d.png", "animations/item/nexus_pda.animation.json",
                        List.of("pda_chassis", "pda_frame"),
                        List.of(
                                MultiPartGeoLayer.PartSpec.fullBright(ResourceLocation.fromNamespaceAndPath(MOD_ID, "textures/item/nexus_pda_3d_glowmask.png"), "pda_screen", "pda_antenna")
                        ));
                registerGeoItemClient(e, SENSOR_RADAR_ITEM.get(), "geo/block/sensor_radar.geo.json", "textures/block/radar_base.png", "animations/block/sensor_radar.animation.json",
                        List.of("base_tripod"),
                        List.of(
                                MultiPartGeoLayer.PartSpec.fullBright(ResourceLocation.fromNamespaceAndPath(MOD_ID, "textures/block/table_top.png"), "terminal_console"),
                                MultiPartGeoLayer.PartSpec.withParent("radar_head", ResourceLocation.fromNamespaceAndPath(MOD_ID, "textures/block/radar_dish.png"), false, "radar_dish"),
                                MultiPartGeoLayer.PartSpec.withParent("radar_head", ResourceLocation.fromNamespaceAndPath(MOD_ID, "textures/block/radar_tip.png"), true, "antenna_tip")
                        ));
                registerGeoItemClient(e, HOLO_TABLE_ITEM.get(), "geo/block/holo_tactical_table.geo.json", "textures/block/table_legs.png", "animations/block/holo_tactical_table.animation.json",
                        List.of("table_base"),
                        List.of(
                                MultiPartGeoLayer.PartSpec.fullBright(ResourceLocation.fromNamespaceAndPath(MOD_ID, "textures/block/table_top.png"), "table_top")
                        ));
                registerGeoItemClient(e, POWER_PYLON_ITEM.get(), "geo/block/power_pylon.geo.json", "textures/block/pylon_mast.png", "animations/block/power_pylon.animation.json",
                        List.of("tower"),
                        List.of(
                                MultiPartGeoLayer.PartSpec.fullBright(ResourceLocation.fromNamespaceAndPath(MOD_ID, "textures/block/pylon_insulator.png"), "insulators")
                        ));
            });
            NeoForge.EVENT_BUS.addListener(BaseCoreRenderer::onRenderLevelStage);
        }

        ModIntegrations.logDetected();
    }

    private static <T extends Item & GeoAnimatable> void registerGeoItemClient(
            RegisterClientExtensionsEvent e, T item, String model, String tex, String anim,
            List<String> baseBones, List<MultiPartGeoLayer.PartSpec<T>> parts) {
        e.registerItem(new IClientItemExtensions() {
            private BlockEntityWithoutLevelRenderer renderer;
            @Override
            public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                if (this.renderer == null) {
                    this.renderer = new NexusGeoItemRenderer<>(model, tex, anim, baseBones, parts);
                }
                return this.renderer;
            }
        }, item);
    }
}
