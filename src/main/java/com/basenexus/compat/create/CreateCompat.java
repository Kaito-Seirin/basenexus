package com.basenexus.compat.create;

import com.basenexus.BaseNexusMod;
import com.simibubi.create.api.behaviour.display.DisplaySource;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

public final class CreateCompat {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(BaseNexusMod.MOD_ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(BaseNexusMod.MOD_ID);
    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, BaseNexusMod.MOD_ID);

    public static final DeferredBlock<CreateKineticInputBlock> KINETIC_INPUT_BLOCK = BLOCKS.register("kinetic_input",
            () -> new CreateKineticInputBlock(BlockBehaviour.Properties.of()
                    .strength(4.0F, 100.0F).sound(SoundType.METAL).noOcclusion().lightLevel(s -> 4)));

    public static final DeferredItem<CreateKineticInputItem> KINETIC_INPUT_ITEM = ITEMS.register("kinetic_input",
            () -> new CreateKineticInputItem(KINETIC_INPUT_BLOCK.get(), new Item.Properties()));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<CreateKineticInputBlockEntity>> KINETIC_INPUT_BE =
            BLOCK_ENTITIES.register("kinetic_input",
                    () -> BlockEntityType.Builder.of(
                            (pos, state) -> new CreateKineticInputBlockEntity(CreateCompat.KINETIC_INPUT_BE.get(), pos, state),
                            KINETIC_INPUT_BLOCK.get()).build(null));

    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<CreateKineticTurretPedestalBlockEntity>> KINETIC_PEDESTAL_BE =
            BLOCK_ENTITIES.register("kinetic_turret_pedestal",
                    () -> BlockEntityType.Builder.of(
                            (pos, state) -> new CreateKineticTurretPedestalBlockEntity(CreateCompat.KINETIC_PEDESTAL_BE.get(), pos, state),
                            BaseNexusMod.KINETIC_TURRET_PEDESTAL_BLOCK.get()).build(null));

    public static final NexusDisplaySource DISPLAY_SOURCE = new NexusDisplaySource();

    private CreateCompat() {}

    public static Block createPedestalBlock(BlockBehaviour.Properties props) {
        return new CreateKineticTurretPedestalBlock(props);
    }

    public static void init(IEventBus modEventBus) {
        BLOCKS.register(modEventBus);
        ITEMS.register(modEventBus);
        BLOCK_ENTITIES.register(modEventBus);

        modEventBus.addListener((RegisterCapabilitiesEvent e) -> {
            e.registerBlockEntity(Capabilities.EnergyStorage.BLOCK, KINETIC_INPUT_BE.get(), (be, side) -> be.getEnergyStorage());
            e.registerBlockEntity(Capabilities.EnergyStorage.BLOCK, KINETIC_PEDESTAL_BE.get(), (be, side) -> be.getEnergyStorage());
            e.registerBlockEntity(Capabilities.ItemHandler.BLOCK, KINETIC_PEDESTAL_BE.get(), (be, side) -> be.getItemHandler());
        });

        modEventBus.addListener((FMLCommonSetupEvent e) -> e.enqueueWork(() -> {
            java.util.List<DisplaySource> list = java.util.List.of(DISPLAY_SOURCE);
            DisplaySource.BY_BLOCK.register(BaseNexusMod.TELEMETRY_MONITOR.get(), list);
            DisplaySource.BY_BLOCK.register(BaseNexusMod.BASE_CORE_BLOCK.get(), list);
            DisplaySource.BY_BLOCK.register(BaseNexusMod.SENSOR_RADAR_BLOCK.get(), list);
        }));
    }

    public static void addToCreativeTab(CreativeModeTab.Output output) {
        output.accept(KINETIC_INPUT_ITEM.get());
    }
}
