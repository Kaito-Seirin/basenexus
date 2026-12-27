package com.basenexus.mixin;

import com.basenexus.client.PrologueCinematicsClient;
import com.basenexus.client.render.CryoPatientSkinManager;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.resources.PlayerSkin;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * V17 Client-only Mixin swapping {@link PlayerSkin#texture()} cleanly while inside the Sector-01 cryo phase.
 * Zero z-fighting, zero double torso layers, 100% compatible with PubertyMod v1.5 (swakozas_puberty_mod)!
 */
@Mixin(AbstractClientPlayer.class)
public abstract class AbstractClientPlayerCryoMixin {

    @Inject(method = "getSkin", at = @At("RETURN"), cancellable = true)
    private void basenexus$applyCryoPatientSkin(CallbackInfoReturnable<PlayerSkin> cir) {
        AbstractClientPlayer self = (AbstractClientPlayer) (Object) this;
        if (!PrologueCinematicsClient.isWearingCryoSuit(self.getUUID())) {
            CryoPatientSkinManager.clear(self.getUUID());
            return;
        }
        PlayerSkin original = cir.getReturnValue();
        if (original != null) {
            cir.setReturnValue(CryoPatientSkinManager.getCryoSkin(self.getUUID(), original));
        }
    }
}
