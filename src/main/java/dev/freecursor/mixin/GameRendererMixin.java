package dev.freecursor.mixin;

import dev.freecursor.FreeCursor;
import net.minecraft.client.render.GameRenderer;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(GameRenderer.class)
public class GameRendererMixin {
    @Inject(method = "updateCrosshairTarget", at = @At("TAIL"))
    private void freecursor$retarget(float tickDelta, CallbackInfo ci) {
        FreeCursor.retarget(tickDelta);
    }

    @ModifyArg(method = "renderHand", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/render/GameRenderer;loadProjectionMatrix(Lorg/joml/Matrix4f;)V"))
    private Matrix4f freecursor$aimGun(Matrix4f projection) {
        return FreeCursor.aimGun(projection);
    }
}
