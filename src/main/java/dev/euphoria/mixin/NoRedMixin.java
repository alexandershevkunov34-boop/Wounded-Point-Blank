package dev.euphoria.mixin;

import dev.euphoria.client.EuphoriaClient;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** От пуль моб не краснеет: вместо этого есть раны и кровь. */
@Mixin(LivingEntityRenderer.class)
public abstract class NoRedMixin {
    @Inject(method = "getOverlay", at = @At("HEAD"), cancellable = true)
    private static void euphoria$noRed(LivingEntity entity, float white, CallbackInfoReturnable<Integer> cir) {
        var hit = EuphoriaClient.HITS.get(entity.getId());
        if (hit != null && (entity.deathTime > 0 || entity.getWorld().getTime() - hit.start() < 60)) {
            cir.setReturnValue(OverlayTexture.packUv(OverlayTexture.getU(white), OverlayTexture.getV(false)));
        }
    }
}
