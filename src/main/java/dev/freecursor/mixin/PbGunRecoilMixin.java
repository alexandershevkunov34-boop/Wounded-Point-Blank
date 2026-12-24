package dev.freecursor.mixin;

import dev.freecursor.Config;
import dev.freecursor.FreeCursor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "com.vicmatskiv.pointblank.client.controller.AbstractProceduralAnimationController", remap = false)
public class PbGunRecoilMixin {
    @Inject(method = {"getPosX", "getPosY", "getPosZ", "getPitch", "getYaw", "getRoll"},
            at = @At("RETURN"), cancellable = true, remap = false)
    private void freecursor$soften(CallbackInfoReturnable<Double> cir) {
        // только отдача: перезарядку и прочие анимации не трогаем
        if (FreeCursor.enabled && getClass().getName().endsWith(".GunRecoilAnimationController")) {
            cir.setReturnValue(cir.getReturnValueD() * Config.RECOIL_GUN);
        }
    }
}
