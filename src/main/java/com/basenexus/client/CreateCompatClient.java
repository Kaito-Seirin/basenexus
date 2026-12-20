package com.basenexus.client;

import com.basenexus.compat.create.CreateCompat;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;

public final class CreateCompatClient {
    private CreateCompatClient() {}

    public static void onRegisterRenderers(EntityRenderersEvent.RegisterRenderers e) {
        e.registerBlockEntityRenderer(CreateCompat.KINETIC_INPUT_BE.get(), CreateKineticInputRenderer::new);
    }

    public static void onRegisterClientExtensions(RegisterClientExtensionsEvent e) {
        BaseNexusClient.registerGeoItemClient(e, CreateCompat.KINETIC_INPUT_ITEM.get(),
                "geo/block/kinetic_input.geo.json", "textures/block/kinetic_input.png",
                "animations/block/kinetic_input.animation.json");
    }
}
