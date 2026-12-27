package com.basenexus.client.render;

import com.basenexus.BaseNexusMod;
import com.basenexus.client.PrologueCinematicsClient;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;

/**
 * Renders the medical thermal cryo-suit overlay while a player is inside the Sector-01 cryo/dressing phase
 * ({@link PrologueCinematicsClient#isWearingCryoSuit(java.util.UUID)}).
 *
 * <p>Auto-selects {@code cryo_suit_slim.png} (3px Alex/slim arms) vs {@code cryo_suit_classic.png}
 * (4px Steve/classic arms) and keeps {@code head} and {@code hat} completely untouched so player
 * faces, hair, and Puberty/Wildfire chest silhouettes remain clean and intact.
 */
public class CryoSuitLayer extends RenderLayer<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> {
    private static final ResourceLocation TEX_SLIM =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/entity/cryo_suit_slim.png");
    private static final ResourceLocation TEX_CLASSIC =
            ResourceLocation.fromNamespaceAndPath(BaseNexusMod.MOD_ID, "textures/entity/cryo_suit_classic.png");

    private static ResourceManager lastRm;
    private static boolean hasSlimTex;
    private static boolean hasClassicTex;

    public CryoSuitLayer(RenderLayerParent<AbstractClientPlayer, PlayerModel<AbstractClientPlayer>> renderer) {
        super(renderer);
    }

    @Override
    public void render(PoseStack poseStack, MultiBufferSource buffer, int packedLight,
                       AbstractClientPlayer player, float limbSwing, float limbSwingAmount,
                       float partialTick, float ageInTicks, float netHeadYaw, float headPitch) {
        if (player.isInvisible()) return;
        if (!PrologueCinematicsClient.isWearingCryoSuit(player.getUUID())) return;

        refreshTextureCache();
        boolean isSlim = player.getSkin().model() == PlayerSkin.Model.SLIM;
        ResourceLocation tex = resolveTexture(isSlim);
        if (tex == null) return;

        PlayerModel<AbstractClientPlayer> model = this.getParentModel();
        boolean prevHead = model.head.visible;
        boolean prevHat = model.hat.visible;
        boolean prevBody = model.body.visible;
        boolean prevJacket = model.jacket.visible;
        boolean prevLeftArm = model.leftArm.visible;
        boolean prevRightArm = model.rightArm.visible;
        boolean prevLeftSleeve = model.leftSleeve.visible;
        boolean prevRightSleeve = model.rightSleeve.visible;
        boolean prevLeftLeg = model.leftLeg.visible;
        boolean prevRightLeg = model.rightLeg.visible;
        boolean prevLeftPants = model.leftPants.visible;
        boolean prevRightPants = model.rightPants.visible;

        try {
            // Leave head & hair 100% untouched; render body/arms/legs using the live bent player model.
            model.head.visible = false;
            model.hat.visible = false;
            model.body.visible = true;
            model.jacket.visible = true;
            model.leftArm.visible = true;
            model.rightArm.visible = true;
            model.leftSleeve.visible = true;
            model.rightSleeve.visible = true;
            model.leftLeg.visible = true;
            model.rightLeg.visible = true;
            model.leftPants.visible = true;
            model.rightPants.visible = true;

            VertexConsumer vc = buffer.getBuffer(RenderType.entityTranslucent(tex));
            model.renderToBuffer(poseStack, vc, packedLight, OverlayTexture.NO_OVERLAY);
        } finally {
            model.head.visible = prevHead;
            model.hat.visible = prevHat;
            model.body.visible = prevBody;
            model.jacket.visible = prevJacket;
            model.leftArm.visible = prevLeftArm;
            model.rightArm.visible = prevRightArm;
            model.leftSleeve.visible = prevLeftSleeve;
            model.rightSleeve.visible = prevRightSleeve;
            model.leftLeg.visible = prevLeftLeg;
            model.rightLeg.visible = prevRightLeg;
            model.leftPants.visible = prevLeftPants;
            model.rightPants.visible = prevRightPants;
        }
    }

    private static ResourceLocation resolveTexture(boolean isSlim) {
        if (isSlim) {
            if (hasSlimTex) return TEX_SLIM;
            if (hasClassicTex) return TEX_CLASSIC;
        } else {
            if (hasClassicTex) return TEX_CLASSIC;
            if (hasSlimTex) return TEX_SLIM;
        }
        return null;
    }

    private static void refreshTextureCache() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getResourceManager() == null) return;
        ResourceManager rm = mc.getResourceManager();
        if (rm != lastRm) {
            lastRm = rm;
            hasSlimTex = rm.getResource(TEX_SLIM).isPresent();
            hasClassicTex = rm.getResource(TEX_CLASSIC).isPresent();
        }
    }
}
