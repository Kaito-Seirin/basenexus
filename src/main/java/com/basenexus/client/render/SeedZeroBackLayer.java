package com.basenexus.client.render;

import com.basenexus.BaseNexusMod;
import com.basenexus.client.PrologueCinematicsClient;
import com.basenexus.item.SeedZeroCaseItem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

/**
 * Renders the 3D armored {@code seed_zero_case} strapped to the player's back ({@code body} bone)
 * while {@link PrologueCinematicsClient#isCarryingBackCase(java.util.UUID)} is {@code true} and
 * the player is NOT currently holding {@link SeedZeroCaseItem} in their mainhand or offhand.
 */
public class SeedZeroBackLayer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
    private static ItemStack cachedCaseStack = ItemStack.EMPTY;

    public SeedZeroBackLayer(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> renderer) {
        super(renderer);
    }

    @Override
    public void render(PoseStack poseStack, MultiBufferSource buffer, int packedLight,
                       AbstractClientPlayer player, float limbSwing, float limbSwingAmount,
                       float partialTick, float ageInTicks, float netHeadYaw, float headPitch) {
        if (player.isInvisible()) return;
        if (!PrologueCinematicsClient.isCarryingBackCase(player.getUUID())) return;
        if (isHoldingSeedZeroCase(player)) return;
        if (!BaseNexusMod.SEED_ZERO_CASE.isBound()) return;

        if (cachedCaseStack.isEmpty()) {
            cachedCaseStack = new ItemStack(BaseNexusMod.SEED_ZERO_CASE.get());
        }

        Minecraft mc = Minecraft.getInstance();
        if (mc == null) return;
        ItemRenderer itemRenderer = mc.getItemRenderer();

        poseStack.pushPose();
        // Attach securely to the player's torso bone so crouching, leaning, and playerAnimator bends carry it naturally.
        this.getParentModel().body.translateAndRotate(poseStack);
        poseStack.translate(0.0F, 0.34F, 0.24F);
        poseStack.mulPose(Axis.ZP.rotationDegrees(180.0F));
        poseStack.mulPose(Axis.YP.rotationDegrees(180.0F));
        poseStack.scale(0.62F, 0.62F, 0.62F);

        itemRenderer.renderStatic(
                cachedCaseStack,
                ItemDisplayContext.NONE,
                packedLight,
                OverlayTexture.NO_OVERLAY,
                poseStack,
                buffer,
                player.level(),
                player.getId()
        );
        poseStack.popPose();
    }

    private static boolean isHoldingSeedZeroCase(AbstractClientPlayer player) {
        return player.getMainHandItem().getItem() instanceof SeedZeroCaseItem
                || player.getOffhandItem().getItem() instanceof SeedZeroCaseItem;
    }
}
