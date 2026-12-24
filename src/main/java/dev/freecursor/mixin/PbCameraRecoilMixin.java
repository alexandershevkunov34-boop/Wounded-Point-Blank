package dev.freecursor.mixin;

import dev.freecursor.Config;
import dev.freecursor.FreeCursor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "com.vicmatskiv.pointblank.client.controller.PlayerRecoilController", remap = false)
public class PbCameraRecoilMixin {
    @Inject(method = {"getRecoilOffset", "getYawRecoilOffset"},
            at = @At("RETURN"), cancellable = true, remap = false)
    private void freecursor$soften(double progress, CallbackInfoReturnable<Double> cir) {
        if (FreeCursor.enabled) cir.setReturnValue(cir.getReturnValueD() * Config.RECOIL_CAMERA);
    }
}
