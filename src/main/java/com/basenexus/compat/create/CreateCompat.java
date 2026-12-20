package com.basenexus.compat.create;

import com.basenexus.BaseNexusMod;
import com.basenexus.client.MultiPartGeoLayer;
import com.basenexus.client.NexusGeoItemRenderer;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import software.bernie.geckolib.animatable.GeoAnimatable;

import java.util.List;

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

    private CreateCompat() {}

    public static void init(IEventBus modEventBus) {
        BLOCKS.register(modEventBus);
        ITEMS.register(modEventBus);
        BLOCK_ENTITIES.register(modEventBus);

        modEventBus.addListener((RegisterCapabilitiesEvent e) -> {
            e.registerBlockEntity(Capabilities.EnergyStorage.BLOCK, KINETIC_INPUT_BE.get(), (be, side) -> be.getEnergyStorage());
        });

        if (FMLEnvironment.dist == Dist.CLIENT) {
            modEventBus.addListener((EntityRenderersEvent.RegisterRenderers e) -> {
                e.registerBlockEntityRenderer(KINETIC_INPUT_BE.get(), CreateKineticInputRenderer::new);
            });
            modEventBus.addListener((RegisterClientExtensionsEvent e) -> {
                registerGeoItemClient(e, KINETIC_INPUT_ITEM.get(),
                        "geo/block/kinetic_input.geo.json", "textures/block/kinetic_chassis.png",
                        "animations/block/kinetic_input.animation.json",
                        List.of("chassis"),
                        List.of(
                                MultiPartGeoLayer.PartSpec.fullBright(ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/kinetic_input.png"), "top_port"),
                                MultiPartGeoLayer.PartSpec.of(ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/kinetic_coils.png"), "coils"),
                                MultiPartGeoLayer.PartSpec.of(ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/block/kinetic_shaft.png"), "rotor_shaft")
                        ));
            });
        }
    }

    public static void addToCreativeTab(CreativeModeTab.Output output) {
        output.accept(KINETIC_INPUT_ITEM.get());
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
