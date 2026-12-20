# BaseNexus v10 — Карта архитектуры и связей проекта

Автосгенерированная индекс-сетка (201 Java-файл). Используй этот файл для мгновенного поиска класса, пакета и связей без сканирования всего репо.

## 1. Схема потоков данных
```mermaid
flowchart LR
  Core[BaseCoreBlockEntity] <--> Grid[PowerGrid: Poles / Cables / AutoCableRouter]
  Core --> Drones[NexusDroneEntity + DroneBuildQueue]
  Core --> Gate[ShieldGateBlockEntity / SkyGateController]
  Core --> Cool[CoreCoolingUnitBlockEntity]
  Core --> Bench[PrototypeAssemblyBench + NexusAiMemoryData]
  Core --> Ark[ArkBeaconBlockEntity + ArkTurretEntity]
  Core --> Decon[DecontaminationChamber + SporeVivarium]
  Outpost[OutpostNode + Scout Drones] --> Proto[InfectedCoreBlockEntity]
  Client[BaseNexusClient + NexusPackets] <--> Core
```

## 2. Индекс пакетов и классов
### `.` (1 files)
- **BaseNexusMod** — `BaseNexusMod`

### `block` (76 files)
- **ArkBeaconBlock** — `ArkBeaconBlock : HorizontalDirectionalBlock [EntityBlock]`
- **ArkBeaconBlockEntity** — `ArkBeaconBlockEntity : BlockEntity [GeoBlockEntity]`
- **AutoCableRouter** — `AutoCableRouter`
- **BaseCoreBlock** — `BaseCoreBlock : BaseEntityBlock`
- **BaseCoreBlockEntity** — `BaseCoreBlockEntity : BlockEntity [GeoBlockEntity]`
- **BaseCoreRegistry** — `BaseCoreRegistry`
- **BaseStructureManager** — `BaseStructureManager : SavedData`
- **ConstructionScaffoldBlock** — `ConstructionScaffoldBlock : Block`
- **ControlTerminalBlock** — `ControlTerminalBlock : BaseEntityBlock`
- **ControlTerminalBlockEntity** — `ControlTerminalBlockEntity : BlockEntity [GeoBlockEntity, MenuProvider]`
- **CoreCoolingUnitBlock** — `CoreCoolingUnitBlock : HorizontalDirectionalBlock [EntityBlock]`
- **CoreCoolingUnitBlockEntity** — `CoreCoolingUnitBlockEntity : BlockEntity [GeoBlockEntity, MenuProvider, IMultiblockMaster]`
- **DecontaminationChamberBlock** — `DecontaminationChamberBlock : HorizontalDirectionalBlock [EntityBlock]`
- **DecontaminationChamberBlockEntity** — `DecontaminationChamberBlockEntity : BlockEntity [GeoBlockEntity, IMultiblockMaster]`
- **DecoyBeaconBlock** — `DecoyBeaconBlock : HorizontalDirectionalBlock [EntityBlock]`
- **DecoyBeaconBlockEntity** — `DecoyBeaconBlockEntity : BlockEntity [GeoBlockEntity]`
- **DieselAtsControllerBlock** — `DieselAtsControllerBlock : Block [EntityBlock]`
- **DieselAtsControllerBlockEntity** — `DieselAtsControllerBlockEntity : BlockEntity [GeoBlockEntity]`
- **DroneBlackBoxBlock** — `DroneBlackBoxBlock : Block [EntityBlock]`
- **DroneBlackBoxBlockEntity** — `DroneBlackBoxBlockEntity : BlockEntity [GeoBlockEntity]`
- **DroneBuildQueue** — `DroneBuildQueue`
- **DroneHangarBlock** — `DroneHangarBlock : Block [EntityBlock]`
- **DroneHangarBlockEntity** — `DroneHangarBlockEntity : BlockEntity [GeoBlockEntity, IMultiblockMaster]`
- **EnergyCableBlock** — `EnergyCableBlock : BaseEntityBlock`
- **EnergyCableBlockEntity** — `EnergyCableBlockEntity : BlockEntity`
- **EnergyCollectorBlock** — `EnergyCollectorBlock : BaseEntityBlock`
- **EnergyCollectorBlockEntity** — `EnergyCollectorBlockEntity : BlockEntity`
- **EnergyFloorPlateBlock** — `EnergyFloorPlateBlock : BaseEntityBlock`
- **EnergyFloorPlateBlockEntity** — `EnergyFloorPlateBlockEntity : BlockEntity`
- **HoloTacticalTableBlock** — `HoloTacticalTableBlock : BaseEntityBlock`
- **HoloTacticalTableBlockEntity** — `HoloTacticalTableBlockEntity : BlockEntity [GeoBlockEntity, MenuProvider, IMultiblockMaster]`
- **IffTransponderBlock** — `IffTransponderBlock : HorizontalDirectionalBlock [EntityBlock]`
- **IffTransponderBlockEntity** — `IffTransponderBlockEntity : BlockEntity [GeoBlockEntity]`
- **IKineticNodeBlock** — `IKineticNodeBlock`
- **IMultiblockMaster** — `IMultiblockMaster`
- **InfectedCoreBlock** — `InfectedCoreBlock : HorizontalDirectionalBlock [EntityBlock]`
- **InfectedCoreBlockEntity** — `InfectedCoreBlockEntity : BlockEntity [GeoBlockEntity]`
- **InfectedCoreRegistry** — `InfectedCoreRegistry`
- **MultiblockHelper** — `MultiblockHelper`
- **NexusAiMemoryData** — `NexusAiMemoryData : SavedData`
- **NexusCapacitorBlock** — `NexusCapacitorBlock : BaseEntityBlock`
- **NexusCapacitorBlockEntity** — `NexusCapacitorBlockEntity : BlockEntity`
- **NexusDummyBlock** — `NexusDummyBlock : BaseEntityBlock`
- **NexusDummyBlockEntity** — `NexusDummyBlockEntity : BlockEntity`
- **OrbitalSupplyPodBlock** — `OrbitalSupplyPodBlock : HorizontalDirectionalBlock [EntityBlock]`
- **OrbitalSupplyPodBlockEntity** — `OrbitalSupplyPodBlockEntity : BlockEntity [GeoBlockEntity]`
- **OutpostNodeBlock** — `OutpostNodeBlock : HorizontalDirectionalBlock [EntityBlock]`
- **OutpostNodeBlockEntity** — `OutpostNodeBlockEntity : BlockEntity [GeoBlockEntity]`
- **PoleTier** — `PoleTier`
- **PowerCircuit** — `PowerCircuit`
- **PowerPylonBlock** — `PowerPylonBlock : BaseEntityBlock`
- **PowerPylonBlockEntity** — `PowerPylonBlockEntity : BlockEntity [GeoBlockEntity, IMultiblockMaster]`
- **PowerRelayPoleBlock** — `PowerRelayPoleBlock : BaseEntityBlock`
- **PowerRelayPoleBlockEntity** — `PowerRelayPoleBlockEntity : BlockEntity [GeoBlockEntity, IMultiblockMaster]`
- **PrototypeAssemblyBenchBlock** — `PrototypeAssemblyBenchBlock : HorizontalDirectionalBlock [EntityBlock]`
- **PrototypeAssemblyBenchBlockEntity** — `PrototypeAssemblyBenchBlockEntity : BlockEntity [GeoBlockEntity, MenuProvider]`
- **PrototypeRecipes** — `PrototypeRecipes`
- **RelicGeneratorBlock** — `RelicGeneratorBlock : BaseEntityBlock`
- **RelicGeneratorBlockEntity** — `RelicGeneratorBlockEntity : BlockEntity [GeoBlockEntity, IMultiblockMaster]`
- **RtsBlueprints** — `RtsBlueprints`
- **SelfDestructSequence** — `SelfDestructSequence`
- **SensorRadarBlock** — `SensorRadarBlock : BaseEntityBlock`
- **SensorRadarBlockEntity** — `SensorRadarBlockEntity : BlockEntity [GeoBlockEntity, MenuProvider, IMultiblockMaster]`
- **ShieldGateBlock** — `ShieldGateBlock : HorizontalDirectionalBlock [EntityBlock]`
- **ShieldGateBlockEntity** — `ShieldGateBlockEntity : BlockEntity [GeoBlockEntity, MenuProvider, IMultiblockMaster]`
- **ShieldShapeHelper** — `ShieldShapeHelper`
- **SkyGateControllerBlock** — `SkyGateControllerBlock : HorizontalDirectionalBlock [EntityBlock]`
- **SkyGateControllerBlockEntity** — `SkyGateControllerBlockEntity : BlockEntity [GeoBlockEntity]`
- **SporeVivariumBlock** — `SporeVivariumBlock : BaseEntityBlock`
- **SporeVivariumBlockEntity** — `SporeVivariumBlockEntity : BlockEntity [GeoBlockEntity, IMultiblockMaster]`
- **SupplyDepotBlock** — `SupplyDepotBlock : Block [EntityBlock]`
- **SupplyDepotBlockEntity** — `SupplyDepotBlockEntity : BlockEntity`
- **TelemetryMonitorBlock** — `TelemetryMonitorBlock : Block [EntityBlock]`
- **TelemetryMonitorBlockEntity** — `TelemetryMonitorBlockEntity : BlockEntity`
- **TurretPedestalBlock** — `TurretPedestalBlock : Block`
- **UndergroundCableBlock** — `UndergroundCableBlock : Block [EntityBlock]`

### `client` (70 files)
- **ArkBeaconModel** — `ArkBeaconModel : GeoModel<ArkBeaconBlockEntity>`
- **ArkBeaconRenderer** — `ArkBeaconRenderer : GeoBlockRenderer<ArkBeaconBlockEntity>`
- **ArkTurretRenderer** — `ArkTurretRenderer : EntityRenderer<ArkTurretEntity>`
- **BaseCoreModel** — `BaseCoreModel : GeoModel<BaseCoreBlockEntity>`
- **BaseCoreRenderer** — `BaseCoreRenderer : GeoBlockRenderer<BaseCoreBlockEntity>`
- **BaseNexusClient** — `BaseNexusClient`
- **BaseNexusConfigScreen** — `BaseNexusConfigScreen : Screen`
- **ClientSelfDestructHud** — `ClientSelfDestructHud`
- **ClientSelfDestructVoice** — `ClientSelfDestructVoice`
- **ClientShieldShards** — `ClientShieldShards`
- **ControlTerminalModel** — `ControlTerminalModel : GeoModel<ControlTerminalBlockEntity>`
- **ControlTerminalRenderer** — `ControlTerminalRenderer : GeoBlockRenderer<ControlTerminalBlockEntity>`
- **ControlTerminalScreen** — `ControlTerminalScreen : AbstractContainerScreen<ControlTerminalMenu>`
- **CoreCoolingUnitModel** — `CoreCoolingUnitModel : GeoModel<CoreCoolingUnitBlockEntity>`
- **CoreCoolingUnitRenderer** — `CoreCoolingUnitRenderer : GeoBlockRenderer<CoreCoolingUnitBlockEntity>`
- **CoreCoolingUnitScreen** — `CoreCoolingUnitScreen : AbstractContainerScreen<CoreCoolingUnitMenu>`
- **CreateCompatClient** — `CreateCompatClient`
- **CreateKineticInputRenderer** — `CreateKineticInputRenderer : GeoBlockRenderer<CreateKineticInputBlockEntity>`
- **DecontaminationChamberModel** — `DecontaminationChamberModel : GeoModel<DecontaminationChamberBlockEntity>`
- **DecontaminationChamberRenderer** — `DecontaminationChamberRenderer : GeoBlockRenderer<DecontaminationChamberBlockEntity>`
- **DecoyBeaconModel** — `DecoyBeaconModel : GeoModel<DecoyBeaconBlockEntity>`
- **DecoyBeaconRenderer** — `DecoyBeaconRenderer : GeoBlockRenderer<DecoyBeaconBlockEntity>`
- **DieselAtsControllerModel** — `DieselAtsControllerModel : GeoModel<DieselAtsControllerBlockEntity>`
- **DieselAtsControllerRenderer** — `DieselAtsControllerRenderer : GeoBlockRenderer<DieselAtsControllerBlockEntity>`
- **DroneBlackBoxModel** — `DroneBlackBoxModel : GeoModel<DroneBlackBoxBlockEntity>`
- **DroneBlackBoxRenderer** — `DroneBlackBoxRenderer : GeoBlockRenderer<DroneBlackBoxBlockEntity>`
- **DroneClientEvents** — `DroneClientEvents`
- **DroneGeoModel** — `DroneGeoModel : GeoModel<NexusDroneEntity>`
- **DroneHangarModel** — `DroneHangarModel : GeoModel<DroneHangarBlockEntity>`
- **DroneHangarRenderer** — `DroneHangarRenderer : GeoBlockRenderer<DroneHangarBlockEntity>`
- **DroneLaserAndPowerLineRenderer** — `DroneLaserAndPowerLineRenderer`
- **DroneRenderer** — `DroneRenderer : GeoEntityRenderer<NexusDroneEntity>`
- **HoloTableModel** — `HoloTableModel : GeoModel<HoloTacticalTableBlockEntity>`
- **HoloTableRenderer** — `HoloTableRenderer : GeoBlockRenderer<HoloTacticalTableBlockEntity>`
- **IffTransponderModel** — `IffTransponderModel : GeoModel<IffTransponderBlockEntity>`
- **IffTransponderRenderer** — `IffTransponderRenderer : GeoBlockRenderer<IffTransponderBlockEntity>`
- **InfectedCoreModel** — `InfectedCoreModel : GeoModel<InfectedCoreBlockEntity>`
- **InfectedCoreRenderer** — `InfectedCoreRenderer : GeoBlockRenderer<InfectedCoreBlockEntity>`
- **LoreViewerScreen** — `LoreViewerScreen : Screen`
- **MultiPartGeoLayer** — `MultiPartGeoLayer`
- **NexusGeoItemRenderer** — `NexusGeoItemRenderer`
- **OrbitalSupplyPodModel** — `OrbitalSupplyPodModel : GeoModel<OrbitalSupplyPodBlockEntity>`
- **OrbitalSupplyPodRenderer** — `OrbitalSupplyPodRenderer : GeoBlockRenderer<OrbitalSupplyPodBlockEntity>`
- **OutpostNodeModel** — `OutpostNodeModel : GeoModel<OutpostNodeBlockEntity>`
- **OutpostNodeRenderer** — `OutpostNodeRenderer : GeoBlockRenderer<OutpostNodeBlockEntity>`
- **OverwatchClientHandler** — `OverwatchClientHandler`
- **PowerPylonModel** — `PowerPylonModel : GeoModel<PowerPylonBlockEntity>`
- **PowerPylonRenderer** — `PowerPylonRenderer : GeoBlockRenderer<PowerPylonBlockEntity>`
- **PowerRelayPoleModel** — `PowerRelayPoleModel : GeoModel<PowerRelayPoleBlockEntity>`
- **PowerRelayPoleRenderer** — `PowerRelayPoleRenderer : GeoBlockRenderer<PowerRelayPoleBlockEntity>`
- **PrototypeAssemblyBenchModel** — `PrototypeAssemblyBenchModel : GeoModel<PrototypeAssemblyBenchBlockEntity>`
- **PrototypeAssemblyBenchRenderer** — `PrototypeAssemblyBenchRenderer : GeoBlockRenderer<PrototypeAssemblyBenchBlockEntity>`
- **PrototypeAssemblyScreen** — `PrototypeAssemblyScreen : AbstractContainerScreen<PrototypeAssemblyMenu>`
- **RadarScreen** — `RadarScreen : AbstractContainerScreen<RadarMenu>`
- **RelicGeneratorModel** — `RelicGeneratorModel : GeoModel<RelicGeneratorBlockEntity>`
- **RelicGeneratorRenderer** — `RelicGeneratorRenderer : GeoBlockRenderer<RelicGeneratorBlockEntity>`
- **RenderLodHelper** — `RenderLodHelper`
- **RtsBuilderCameraHandler** — `RtsBuilderCameraHandler`
- **RtsBuilderScreen** — `RtsBuilderScreen : Screen`
- **SensorRadarModel** — `SensorRadarModel : GeoModel<SensorRadarBlockEntity>`
- **SensorRadarRenderer** — `SensorRadarRenderer : GeoBlockRenderer<SensorRadarBlockEntity>`
- **ShieldGateModel** — `ShieldGateModel : GeoModel<ShieldGateBlockEntity>`
- **ShieldGateRenderer** — `ShieldGateRenderer : GeoBlockRenderer<ShieldGateBlockEntity>`
- **ShieldGateScreen** — `ShieldGateScreen : AbstractContainerScreen<ShieldGateMenu>`
- **SkyGateControllerModel** — `SkyGateControllerModel : GeoModel<SkyGateControllerBlockEntity>`
- **SkyGateControllerRenderer** — `SkyGateControllerRenderer : GeoBlockRenderer<SkyGateControllerBlockEntity>`
- **SporeVivariumModel** — `SporeVivariumModel : GeoModel<SporeVivariumBlockEntity>`
- **SporeVivariumRenderer** — `SporeVivariumRenderer : GeoBlockRenderer<SporeVivariumBlockEntity>`
- **TacticalTableScreen** — `TacticalTableScreen : AbstractContainerScreen<TacticalTableMenu>`
- **TelemetryMonitorRenderer** — `TelemetryMonitorRenderer [BlockEntityRenderer<TelemetryMonitorBlockEntity>]`

### `compat` (4 files)
- **ColdSweatCompat** — `ColdSweatCompat`
- **ModIntegrations** — `ModIntegrations`
- **SableCompat** — `SableCompat`
- **TaczTurretsCompat** — `TaczTurretsCompat`

### `config` (1 files)
- **BaseNexusConfig** — `BaseNexusConfig`

### `effect` (1 files)
- **BioFilterMobEffect** — `BioFilterMobEffect : MobEffect`

### `entity` (2 files)
- **ArkTurretEntity** — `ArkTurretEntity : Mob`
- **NexusDroneEntity** — `NexusDroneEntity : PathfinderMob [GeoEntity]`

### `event` (3 files)
- **BaseProtectionEvents** — `BaseProtectionEvents`
- **InfectedCoreEvents** — `InfectedCoreEvents`
- **TacticalArtifactsAndPhoenixHandler** — `TacticalArtifactsAndPhoenixHandler`

### `item` (27 files)
- **AllyLinkerItem** — `AllyLinkerItem : Item [GeoItem]`
- **BaseModuleItem** — `BaseModuleItem : Item`
- **BioContainmentCapsuleItem** — `BioContainmentCapsuleItem : Item`
- **BioFilterMaskItem** — `BioFilterMaskItem : Item`
- **ControlTerminalItem** — `ControlTerminalItem : NexusGeoBlockItem`
- **CoreCoolingUnitItem** — `CoreCoolingUnitItem : NexusGeoBlockItem`
- **CoreMemorySeedItem** — `CoreMemorySeedItem : Item`
- **CoreReconstructorItem** — `CoreReconstructorItem : Item`
- **CoreRepairKitItem** — `CoreRepairKitItem : Item [GeoItem]`
- **CoreUpgraderItem** — `CoreUpgraderItem : Item`
- **CryoChargeItem** — `CryoChargeItem : Item`
- **DroneCoreItem** — `DroneCoreItem : Item`
- **EmergencySparkCapacitorItem** — `EmergencySparkCapacitorItem : Item`
- **EmpDisruptorItem** — `EmpDisruptorItem : Item`
- **HackingDeviceItem** — `HackingDeviceItem : Item [GeoItem]`
- **IKineticLinkItem** — `IKineticLinkItem`
- **JtacDesignatorItem** — `JtacDesignatorItem : Item`
- **LiquidationCodeItem** — `LiquidationCodeItem : Item [GeoItem]`
- **LoreDataPadItem** — `LoreDataPadItem : Item`
- **MyceliumOscilloscopeItem** — `MyceliumOscilloscopeItem : Item`
- **NexusGeoBlockItem** — `NexusGeoBlockItem : BlockItem [GeoItem]`
- **NexusPdaItem** — `NexusPdaItem : Item [GeoItem]`
- **PdaBlueprintItem** — `PdaBlueprintItem : Item`
- **PocketAegisGeneratorItem** — `PocketAegisGeneratorItem : Item`
- **RtsBuilderToolItem** — `RtsBuilderToolItem : Item [GeoItem]`
- **ShieldGateItem** — `ShieldGateItem : NexusGeoBlockItem`
- **ThermalCutterItem** — `ThermalCutterItem : Item`

### `menu` (6 files)
- **ControlTerminalMenu** — `ControlTerminalMenu : AbstractContainerMenu`
- **CoreCoolingUnitMenu** — `CoreCoolingUnitMenu : AbstractContainerMenu`
- **PrototypeAssemblyMenu** — `PrototypeAssemblyMenu : AbstractContainerMenu`
- **RadarMenu** — `RadarMenu : AbstractContainerMenu`
- **ShieldGateMenu** — `ShieldGateMenu : AbstractContainerMenu`
- **TacticalTableMenu** — `TacticalTableMenu : AbstractContainerMenu`

### `mixin` (1 files)
- **RtsCameraMixin** — `RtsCameraMixin`

### `network` (1 files)
- **NexusPackets** — `NexusPackets`

