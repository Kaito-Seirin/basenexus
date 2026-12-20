package com.basenexus.client;

import com.basenexus.entity.NexusDroneEntity;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import software.bernie.geckolib.renderer.GeoEntityRenderer;
import software.bernie.geckolib.renderer.layer.AutoGlowingGeoLayer;

public class DroneRenderer extends GeoEntityRenderer<NexusDroneEntity> {
    public DroneRenderer(EntityRendererProvider.Context ctx) {
        super(ctx, new DroneGeoModel());
        addRenderLayer(new AutoGlowingGeoLayer<>(this));
        this.shadowRadius = 0.4F;
    }
}
