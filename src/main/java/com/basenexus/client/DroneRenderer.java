package com.basenexus.client;

import com.basenexus.entity.NexusDroneEntity;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

public class DroneRenderer extends GeoEntityRenderer<NexusDroneEntity> {
    public DroneRenderer(EntityRendererProvider.Context ctx) {
        super(ctx, new DroneGeoModel());
        this.shadowRadius = 0.4F;
    }
}
