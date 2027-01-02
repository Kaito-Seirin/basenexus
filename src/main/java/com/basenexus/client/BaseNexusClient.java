package com.basenexus.client;

import com.basenexus.BaseNexusMod;
import com.basenexus.compat.ModIntegrations;
import com.basenexus.item.LoreDataPadItem;
import com.basenexus.item.RtsBuilderToolItem;
import com.basenexus.network.NexusPackets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.Item;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.common.NeoForge;
import software.bernie.geckolib.animatable.GeoAnimatable;

@EventBusSubscriber(modid = BaseNexusMod.MOD_ID, value = Dist.CLIENT, bus = EventBusSubscriber.Bus.MOD)
public final class BaseNexusClient {
    private BaseNexusClient() {}

    @SubscribeEvent
    public static void onClientSetup(FMLClientSetupEvent event) {
        ModList.get().getModContainerById(BaseNexusMod.MOD_ID).ifPresent(container ->
                container.registerExtensionPoint(IConfigScreenFactory.class, (mc, parent) -> new BaseNexusConfigScreen(parent))
        );

        NeoForge.EVENT_BUS.addListener(BaseCoreRenderer::onRenderLevelStage);
        NeoForge.EVENT_BUS.addListener(InfectedCoreRenderer::onRenderLevelStage);
        NeoForge.EVENT_BUS.addListener(DroneLaserAndPowerLineRenderer::onRenderLevelStage);
        NeoForge.EVENT_BUS.addListener(ClientShieldShards::onClientTick);
        NeoForge.EVENT_BUS.addListener(SeedZeroHeartbeatClient::onClientTick);
        NeoForge.EVENT_BUS.addListener(PrologueCinematicsClient::onClientTick);
        NeoForge.EVENT_BUS.addListener(PrologueWaypointRenderer::onRenderLevelStage);

        com.basenexus.client.anim.NexusPlayerAnimController.init();
        com.basenexus.item.ThermalCutterItem.setClientCutAnimHook(() ->
                com.basenexus.client.anim.NexusPlayerAnimController.playLocal("thermal_cutter_use", 4));
        com.basenexus.item.MyceliumOscilloscopeItem.setClientScanAnimHook(() ->
                com.basenexus.client.anim.NexusPlayerAnimController.playLocal("oscilloscope_sweep", 4));
        com.basenexus.item.PocketAegisGeneratorItem.setClientDeployAnimHook(() ->
                com.basenexus.client.anim.NexusPlayerAnimController.playLocal("pocket_aegis_deploy", 3));
        com.basenexus.item.SeedZeroCaseItem.setClientInspectHook(() ->
                com.basenexus.client.anim.NexusPlayerAnimController.playLocal("seed_zero_draw", 4));
        com.basenexus.item.SeedZeroCaseItem.setClientDeployHook(() ->
                com.basenexus.client.anim.NexusPlayerAnimController.playLocal("seed_zero_deploy", 4));

        RtsBuilderToolItem.setClientToggleHandler(() -> RtsBuilderCameraHandler.toggle(Minecraft.getInstance()));
        final boolean[] tableAnimActive = {false};
        com.basenexus.block.HoloTacticalTableBlockEntity.setClientOpenRtsHook((tablePos, corePos) -> {
            tableAnimActive[0] = true;
            com.basenexus.client.anim.NexusPlayerAnimController.playLocal(
                    com.basenexus.block.HoloTacticalTableBlockEntity.PLAYER_ANIM_OPERATE, 5);
            RtsBuilderCameraHandler.toggle(Minecraft.getInstance());
        });
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.client.event.ClientTickEvent.Post ev) -> {
            if (tableAnimActive[0] && !RtsBuilderCameraHandler.isRtsActive()) {
                tableAnimActive[0] = false;
                com.basenexus.client.anim.NexusPlayerAnimController.stopLocal(6);
            }
        });
        LoreDataPadItem.setClientOpenHandler(idx -> Minecraft.getInstance().setScreen(new LoreViewerScreen(idx)));
        NexusPackets.setTerminalSyncHandler(payload -> {
            if (Minecraft.getInstance().screen instanceof ControlTerminalScreen screen) {
                screen.updateSyncData(payload.corePos(), payload.allies(), payload.candidates(), payload.blips());
            }
        });
        NexusPackets.setDroneQueueSyncHandler(payload ->
                RtsBuilderCameraHandler.updateQueuedPositions(payload.corePos(), payload.queuedPositions())
        );
        NexusPackets.setSelfDestructVoiceHandler(ClientSelfDestructVoice::handleVoice);
        NexusPackets.setShieldBreachHandler(ClientShieldShards::handleBreachPacket);
        NexusPackets.setRtsMaterialStatusHandler(RtsBuilderScreen::updateMaterialStatus);
        NexusPackets.setRtsTurretCatalogHandler(RtsBuilderScreen::updateTurretCatalog);
        NexusPackets.setPrototypeSyncHandler(payload -> {
            if (Minecraft.getInstance().screen instanceof PrototypeAssemblyScreen screen) {
                screen.updateSyncData(payload.benchPos(), payload.cooldownTicks(), payload.availableFe(),
                        payload.coreLinked(), payload.depotLinked(), payload.unlockedRecipes());
            }
        });
        NexusPackets.setOverwatchSyncHandler(OverwatchClientHandler::handleSync);
        NexusPackets.setWorldPingHandler(OverwatchClientHandler::handleWorldPing);
        NexusPackets.setOpenHackingScreenHandler(payload ->
                Minecraft.getInstance().setScreen(new HackingScreen(payload.corePos(), payload.tier(), payload.angle()))
        );
        NexusPdaScreen.setPingHandler((pos, typeId) ->
                PacketDistributor.sendToServer(new NexusPackets.TacticalPingPayload(pos, typeId, 300, BlockPos.ZERO))
        );
        PrologueLobbyScreen.setActionHandler(actionId ->
                PacketDistributor.sendToServer(new NexusPackets.PrologueLobbyActionPayload(actionId))
        );
        WorldStartChoiceScreen.setChoiceHandler((start, cs, coop) ->
                PacketDistributor.sendToServer(new NexusPackets.WorldStartChoiceActionPayload(start, cs, coop))
        );
        NexusPackets.setPrologueSubtitleHandler(payload ->
                com.basenexus.client.subtitles.NexusSubtitleEngine.enqueue(payload.cueId())
        );
        NexusPackets.setPrologueCallsignCueHandler(payload ->
                com.basenexus.client.subtitles.NexusSubtitleEngine.enqueueWithCallsign(
                        payload.cueId(), payload.callsignKey(), payload.displayName())
        );
        NexusPackets.setPrologueEffectHandler(payload ->
                PrologueCinematicsClient.handleEffect(payload.effectId(), payload.durationTicks(), payload.intensity())
        );
        NexusPackets.setPrologueLobbySyncHandler(payload -> {
            java.util.List<PrologueLobbyScreen.LobbyPlayerEntry> entries = new java.util.ArrayList<>(payload.players().size());
            for (NexusPackets.PrologueLobbyPlayer p : payload.players()) {
                entries.add(new PrologueLobbyScreen.LobbyPlayerEntry(p.uuid(), p.name(), p.callsign(), p.ready(), p.host()));
            }
            PrologueLobbyScreen.updateLobbyData(payload.state(), payload.genProgress(), entries, payload.isHost(), payload.autoOpen());
        });
        NexusPackets.setCraterVaultSyncHandler(payload ->
                SeedZeroHeartbeatClient.setCraterVaultPos(payload.vaultPos())
        );
        NexusPackets.setPlayerAnimSyncHandler(payload ->
                com.basenexus.client.anim.NexusPlayerAnimController.handleSyncPacket(
                        payload.playerUuid(), payload.animId(), payload.stop(), payload.fadeTicks())
        );
        NexusPackets.setWorldStartChoiceSyncHandler(payload ->
                WorldStartChoiceScreen.open(payload.defaultCallsign())
        );
        NexusPackets.setPrologueWaypointHandler(payload ->
                PrologueWaypointRenderer.setActiveWaypoint(payload.labelKey(), payload.pos(), payload.colorRgb())
        );
        NexusPackets.setPrologueAvatarSyncHandler(payload ->
                PrologueCinematicsClient.setAvatarFlags(
                        payload.subjectUuid(), payload.wearingCryoSuit(), payload.carryingBackCase())
        );
        NexusPackets.setPdaDormantSyncHandler(payload ->
                NexusPdaScreen.setDormantMode(payload.dormant())
        );
    }

    @SubscribeEvent
    public static void onAddPlayerLayers(EntityRenderersEvent.AddLayers event) {
        for (net.minecraft.client.resources.PlayerSkin.Model skin : event.getSkins()) {
            if (event.getSkin(skin) instanceof net.minecraft.client.renderer.entity.player.PlayerRenderer pr) {
                // V17: Cryo patient skin is swapped directly via AbstractClientPlayerCryoMixin + CryoPatientSkinManager (zero z-fighting!).
                pr.addLayer(new com.basenexus.client.render.SeedZeroBackLayer(pr));
            }
        }
    }

    @SubscribeEvent
    public static void onRegisterGuiLayers(RegisterGuiLayersEvent e) {
        e.registerAboveAll(
                ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "prologue_subtitles"),
                com.basenexus.client.subtitles.SubtitleHudOverlay::render);
        e.registerAboveAll(
                ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "prologue_cinematics"),
                PrologueCinematicsClient::renderOverlay);
    }

    @SubscribeEvent
    public static void onRegisterReloadListeners(RegisterClientReloadListenersEvent e) {
        e.registerReloadListener((net.minecraft.server.packs.resources.ResourceManagerReloadListener) rm ->
                com.basenexus.client.subtitles.NexusSubtitleEngine.reload());
    }

    @SubscribeEvent
    public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers e) {
        e.registerBlockEntityRenderer(BaseNexusMod.BASE_CORE_BE.get(), BaseCoreRenderer::new);
        e.registerBlockEntityRenderer(BaseNexusMod.CONTROL_TERMINAL_BE.get(), ControlTerminalRenderer::new);
        e.registerBlockEntityRenderer(BaseNexusMod.SHIELD_GATE_BE.get(), ShieldGateRenderer::new);
        e.registerBlockEntityRenderer(BaseNexusMod.SENSOR_RADAR_BE.get(), SensorRadarRenderer::new);
        e.registerBlockEntityRenderer(BaseNexusMod.HOLO_TABLE_BE.get(), HoloTableRenderer::new);
        e.registerBlockEntityRenderer(BaseNexusMod.POWER_PYLON_BE.get(), PowerPylonRenderer::new);
        e.registerBlockEntityRenderer(BaseNexusMod.TELEMETRY_MONITOR_BE.get(), TelemetryMonitorRenderer::new);
        e.registerBlockEntityRenderer(BaseNexusMod.DRONE_HANGAR_BE.get(), DroneHangarRenderer::new);
        e.registerBlockEntityRenderer(BaseNexusMod.POWER_RELAY_POLE_BE.get(), PowerRelayPoleRenderer::new);
        e.registerBlockEntityRenderer(BaseNexusMod.RELIC_GENERATOR_BE.get(), RelicGeneratorRenderer::new);
        e.registerBlockEntityRenderer(BaseNexusMod.CORE_COOLING_UNIT_BE.get(), CoreCoolingUnitRenderer::new);
        e.registerBlockEntityRenderer(BaseNexusMod.DIESEL_ATS_BE.get(), DieselAtsControllerRenderer::new);
        e.registerBlockEntityRenderer(BaseNexusMod.DRONE_BLACK_BOX_BE.get(), DroneBlackBoxRenderer::new);
        e.registerBlockEntityRenderer(BaseNexusMod.PROTOTYPE_ASSEMBLY_BENCH_BE.get(), PrototypeAssemblyBenchRenderer::new);
        e.registerBlockEntityRenderer(BaseNexusMod.DECON_CHAMBER_BE.get(), DecontaminationChamberRenderer::new);
        e.registerBlockEntityRenderer(BaseNexusMod.DECOY_BEACON_BE.get(), DecoyBeaconRenderer::new);
        e.registerBlockEntityRenderer(BaseNexusMod.SPORE_VIVARIUM_BE.get(), SporeVivariumRenderer::new);
        e.registerBlockEntityRenderer(BaseNexusMod.INFECTED_CORE_BE.get(), InfectedCoreRenderer::new);
        e.registerBlockEntityRenderer(BaseNexusMod.OUTPOST_NODE_BE.get(), OutpostNodeRenderer::new);
        e.registerBlockEntityRenderer(BaseNexusMod.OUTPOST_TELEPORTER_BE.get(), OutpostTeleporterRenderer::new);
        e.registerBlockEntityRenderer(BaseNexusMod.ORBITAL_SUPPLY_POD_BE.get(), OrbitalSupplyPodRenderer::new);
        e.registerBlockEntityRenderer(BaseNexusMod.ARK_BEACON_BE.get(), ArkBeaconRenderer::new);
        e.registerBlockEntityRenderer(BaseNexusMod.SKY_GATE_CONTROLLER_BE.get(), SkyGateControllerRenderer::new);
        e.registerBlockEntityRenderer(BaseNexusMod.IFF_TRANSPONDER_BE.get(), IffTransponderRenderer::new);
        e.registerBlockEntityRenderer(BaseNexusMod.CRYO_POD_BE.get(), CryoPodRenderer::new);
        e.registerBlockEntityRenderer(BaseNexusMod.TACTICAL_LOCKER_BE.get(), TacticalLockerRenderer::new);
        e.registerBlockEntityRenderer(BaseNexusMod.SEED_ZERO_PEDESTAL_BE.get(), com.basenexus.client.render.SeedZeroPedestalRenderer::new);
        e.registerBlockEntityRenderer(BaseNexusMod.VIREX_SPECIMEN_TANK_BE.get(), com.basenexus.client.render.VirexSpecimenTankRenderer::new);
        e.registerBlockEntityRenderer(BaseNexusMod.ARIA_SERVER_RACK_BE.get(), com.basenexus.client.render.AriaServerRackRenderer::new);
        e.registerBlockEntityRenderer(BaseNexusMod.CRYO_MANIFOLD_CONSOLE_BE.get(), com.basenexus.client.render.CryoManifoldConsoleRenderer::new);
        e.registerEntityRenderer(BaseNexusMod.ARK_TURRET_ENTITY.get(), ArkTurretRenderer::new);
        e.registerEntityRenderer(BaseNexusMod.DROP_POD_ENTITY.get(), com.basenexus.client.render.DropPodEntityRenderer::new);

        if (ModIntegrations.hasCreate()) {
            CreateCompatClient.onRegisterRenderers(e);
        }
    }

    @SubscribeEvent
    public static void onRegisterMenuScreens(RegisterMenuScreensEvent e) {
        e.register(BaseNexusMod.CONTROL_TERMINAL_MENU.get(), ControlTerminalScreen::new);
        e.register(BaseNexusMod.SHIELD_GATE_MENU.get(), ShieldGateScreen::new);
        e.register(BaseNexusMod.RADAR_MENU.get(), RadarScreen::new);
        e.register(BaseNexusMod.TACTICAL_TABLE_MENU.get(), TacticalTableScreen::new);
        e.register(BaseNexusMod.CORE_COOLING_UNIT_MENU.get(), CoreCoolingUnitScreen::new);
        e.register(BaseNexusMod.PROTOTYPE_ASSEMBLY_BENCH_MENU.get(), PrototypeAssemblyScreen::new);
    }

    @SubscribeEvent
    public static void onRegisterClientExtensions(RegisterClientExtensionsEvent e) {
        registerGeoItemClient(e, BaseNexusMod.BASE_CORE_ITEM.get(),
                "geo/block/base_core_t1.geo.json", "textures/block/base_core_t1.png", "animations/block/base_core_t1.animation.json");
        registerGeoItemClient(e, BaseNexusMod.CONTROL_TERMINAL_ITEM.get(),
                "geo/block/control_terminal.geo.json", "textures/block/control_terminal.png", "animations/block/control_terminal.animation.json");
        registerGeoItemClient(e, BaseNexusMod.SHIELD_GATE_ITEM.get(),
                "geo/block/shield_gate.geo.json", "textures/block/shield_gate.png", "animations/block/shield_gate.animation.json");
        registerGeoItemClient(e, BaseNexusMod.CORE_COOLING_UNIT_ITEM.get(),
                "geo/block/core_cooling_unit.geo.json", "textures/block/core_cooling_unit.png", "animations/block/core_cooling_unit.animation.json");
        registerGeoItemClient(e, BaseNexusMod.DIESEL_ATS_ITEM.get(),
                "geo/block/diesel_ats_controller.geo.json", "textures/block/diesel_ats_controller.png", "animations/block/diesel_ats_controller.animation.json");
        registerGeoItemClient(e, BaseNexusMod.DRONE_BLACK_BOX_ITEM.get(),
                "geo/block/drone_black_box.geo.json", "textures/block/drone_black_box.png", "animations/block/drone_black_box.animation.json");
        registerGeoItemClient(e, BaseNexusMod.PROTOTYPE_ASSEMBLY_BENCH_ITEM.get(),
                "geo/block/prototype_assembly_bench.geo.json", "textures/block/prototype_assembly_bench.png", "animations/block/prototype_assembly_bench.animation.json");
        registerGeoItemClient(e, BaseNexusMod.CORE_REPAIR_KIT.get(),
                "geo/item/core_repair_kit.geo.json", "textures/item/core_repair_kit_3d.png", "animations/item/core_repair_kit.animation.json");
        registerGeoItemClient(e, BaseNexusMod.ALLY_LINKER.get(),
                "geo/item/ally_linker.geo.json", "textures/item/ally_linker_3d.png", "animations/item/ally_linker.animation.json");
        registerGeoItemClient(e, BaseNexusMod.NEXUS_PDA.get(),
                "geo/item/nexus_pda.geo.json", "textures/item/nexus_pda_3d.png", "animations/item/nexus_pda.animation.json");
        registerGeoItemClient(e, BaseNexusMod.RTS_BUILDER_TOOL.get(),
                "geo/item/rts_builder_tool.geo.json", "textures/item/rts_builder_tool_3d.png", "animations/item/rts_builder_tool.animation.json");
        registerGeoItemClient(e, BaseNexusMod.SENSOR_RADAR_ITEM.get(),
                "geo/block/sensor_radar.geo.json", "textures/block/sensor_radar.png", "animations/block/sensor_radar.animation.json");
        registerGeoItemClient(e, BaseNexusMod.HOLO_TABLE_ITEM.get(),
                "geo/block/holo_tactical_table.geo.json", "textures/block/holo_tactical_table.png", "animations/block/holo_tactical_table.animation.json");
        registerGeoItemClient(e, BaseNexusMod.DRONE_HANGAR_ITEM.get(),
                "geo/block/drone_hangar.geo.json", "textures/block/drone_hangar.png", "animations/block/drone_hangar.animation.json");
        registerGeoItemClient(e, BaseNexusMod.POWER_PYLON_ITEM.get(),
                "geo/block/power_pylon.geo.json", "textures/block/power_pylon.png", "animations/block/power_pylon.animation.json");
        registerGeoItemClient(e, BaseNexusMod.RELIC_RTG_CORE_ITEM.get(),
                "geo/block/relic_rtg_core.geo.json", "textures/block/relic_rtg_core.png", "animations/block/relic_rtg_core.animation.json");
        registerGeoItemClient(e, BaseNexusMod.INFECTED_CORE_ITEM.get(),
                "geo/block/infected_core_t1.geo.json", "textures/block/infected_core_t1.png", "animations/block/infected_core_t1.animation.json");
        registerGeoItemClient(e, BaseNexusMod.SKY_GATE_CONTROLLER_ITEM.get(),
                "geo/block/sky_gate_controller.geo.json", "textures/block/sky_gate_controller.png", "animations/block/sky_gate_controller.animation.json");
        registerGeoItemClient(e, BaseNexusMod.LIQUIDATION_CODE.get(),
                "geo/item/liquidation_code.geo.json", "textures/item/liquidation_code_3d.png", "animations/item/liquidation_code.animation.json");
        registerGeoItemClient(e, BaseNexusMod.HACKING_DEVICE.get(),
                "geo/item/hacking_device.geo.json", "textures/item/hacking_device_3d.png", "animations/item/hacking_device.animation.json");
        registerGeoItemClient(e, BaseNexusMod.OUTPOST_NODE_ITEM.get(),
                "geo/block/outpost_node.geo.json", "textures/block/outpost_node.png", "animations/block/outpost_node.animation.json");
        registerGeoItemClient(e, BaseNexusMod.OUTPOST_TELEPORTER_ITEM.get(),
                "geo/block/outpost_teleporter.geo.json", "textures/block/outpost_teleporter.png", "animations/block/outpost_teleporter.animation.json");
        registerGeoItemClient(e, BaseNexusMod.SPORE_VIVARIUM_ITEM.get(),
                "geo/block/spore_vivarium.geo.json", "textures/block/spore_vivarium.png", "animations/block/spore_vivarium.animation.json");
        registerGeoItemClient(e, BaseNexusMod.DECON_CHAMBER_ITEM.get(),
                "geo/block/decon_chamber_controller.geo.json", "textures/block/decon_chamber_controller.png", "animations/block/decon_chamber_controller.animation.json");
        registerGeoItemClient(e, BaseNexusMod.ORBITAL_SUPPLY_POD_ITEM.get(),
                "geo/block/orbital_supply_pod.geo.json", "textures/block/orbital_supply_pod.png", "animations/block/orbital_supply_pod.animation.json");
        registerGeoItemClient(e, BaseNexusMod.RELIC_SOLAR_ARRAY_ITEM.get(),
                "geo/block/relic_solar_array.geo.json", "textures/block/relic_solar_array.png", "animations/block/relic_solar_array.animation.json");
        registerGeoItemClient(e, BaseNexusMod.QUANTUM_CORE_TAP_ITEM.get(),
                "geo/block/quantum_core_tap.geo.json", "textures/block/quantum_core_tap.png", "animations/block/quantum_core_tap.animation.json");
        registerGeoItemClient(e, BaseNexusMod.POWER_POLE_WOODEN_ITEM.get(),
                "geo/block/power_pole_wooden.geo.json", "textures/block/power_pole_wooden.png", "animations/block/power_pole_wooden.animation.json");
        registerGeoItemClient(e, BaseNexusMod.POWER_RELAY_POLE_ITEM.get(),
                "geo/block/power_relay_pole.geo.json", "textures/block/power_relay_pole.png", "animations/block/power_relay_pole.animation.json");
        registerGeoItemClient(e, BaseNexusMod.HV_TRANSMISSION_TOWER_ITEM.get(),
                "geo/block/hv_transmission_tower.geo.json", "textures/block/hv_transmission_tower.png", "animations/block/hv_transmission_tower.animation.json");
        registerGeoItemClient(e, BaseNexusMod.ARK_BEACON_ITEM.get(),
                "geo/block/ark_beacon.geo.json", "textures/block/ark_beacon.png", "animations/block/ark_beacon.animation.json");
        registerGeoItemClient(e, BaseNexusMod.DECOY_BEACON_ITEM.get(),
                "geo/block/decoy_beacon.geo.json", "textures/block/decoy_beacon.png", "animations/block/decoy_beacon.animation.json");
        registerGeoItemClient(e, BaseNexusMod.IFF_TRANSPONDER_ITEM.get(),
                "geo/block/iff_transponder.geo.json", "textures/block/iff_transponder.png", "animations/block/iff_transponder.animation.json");
        registerGeoItemClient(e, BaseNexusMod.CRYO_POD_ITEM.get(),
                "geo/block/cryo_pod.geo.json", "textures/block/cryo_pod.png", "animations/block/cryo_pod.animation.json");
        registerGeoItemClient(e, BaseNexusMod.TACTICAL_LOCKER_ITEM.get(),
                "geo/block/tactical_locker.geo.json", "textures/block/tactical_locker.png", "animations/block/tactical_locker.animation.json");
        registerGeoItemClient(e, BaseNexusMod.SEED_ZERO_PEDESTAL_ITEM.get(),
                "geo/block/seed_zero_pedestal.geo.json", "textures/block/seed_zero_pedestal.png", "animations/block/seed_zero_pedestal.animation.json");
        registerGeoItemClient(e, BaseNexusMod.VIREX_SPECIMEN_TANK_ITEM.get(),
                "geo/block/virex_specimen_tank.geo.json", "textures/block/virex_specimen_tank.png", "animations/block/virex_specimen_tank.animation.json");
        registerGeoItemClient(e, BaseNexusMod.ARIA_SERVER_RACK_ITEM.get(),
                "geo/block/aria_server_rack.geo.json", "textures/block/aria_server_rack.png", "animations/block/aria_server_rack.animation.json");
        registerGeoItemClient(e, BaseNexusMod.CRYO_MANIFOLD_CONSOLE_ITEM.get(),
                "geo/block/cryo_manifold_console.geo.json", "textures/block/cryo_manifold_console.png", "animations/block/cryo_manifold_console.animation.json");
        e.registerItem(new IClientItemExtensions() {
            private BlockEntityWithoutLevelRenderer r;
            @Override public BlockEntityWithoutLevelRenderer getCustomRenderer() { return r != null ? r : (r = new ThermalCutterRenderer()); }
        }, BaseNexusMod.THERMAL_CUTTER.get());
        e.registerItem(new IClientItemExtensions() {
            private BlockEntityWithoutLevelRenderer r;
            @Override public BlockEntityWithoutLevelRenderer getCustomRenderer() { return r != null ? r : (r = new MyceliumOscilloscopeRenderer()); }
        }, BaseNexusMod.MYCELIUM_OSCILLOSCOPE.get());
        e.registerItem(new IClientItemExtensions() {
            private BlockEntityWithoutLevelRenderer r;
            @Override public BlockEntityWithoutLevelRenderer getCustomRenderer() { return r != null ? r : (r = new PocketAegisGeneratorRenderer()); }
        }, BaseNexusMod.POCKET_AEGIS_GENERATOR.get());
        e.registerItem(new IClientItemExtensions() {
            private BlockEntityWithoutLevelRenderer r;
            @Override public BlockEntityWithoutLevelRenderer getCustomRenderer() { return r != null ? r : (r = new SeedZeroCaseRenderer()); }
        }, BaseNexusMod.SEED_ZERO_CASE.get());

        if (ModIntegrations.hasCreate()) {
            CreateCompatClient.onRegisterClientExtensions(e);
        }
    }

    static <T extends Item & GeoAnimatable> void registerGeoItemClient(
            RegisterClientExtensionsEvent e, T item, String model, String tex, String anim) {
        e.registerItem(new IClientItemExtensions() {
            private BlockEntityWithoutLevelRenderer renderer;
            @Override
            public BlockEntityWithoutLevelRenderer getCustomRenderer() {
                if (this.renderer == null) {
                    this.renderer = new NexusGeoItemRenderer<>(model, tex, anim);
                }
                return this.renderer;
            }
        }, item);
    }
}
