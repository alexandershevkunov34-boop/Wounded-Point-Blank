package dev.euphoria.mixin;

import dev.euphoria.Downed;
import net.minecraft.entity.EntityDimensions;
import net.minecraft.entity.EntityPose;
import net.minecraft.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LivingEntity.class)
public abstract class DownedMixin implements Downed {
    @Unique private boolean euphoria$down;

    @Override public boolean euphoria$isDown() { return euphoria$down; }

    @Override public void euphoria$setDown(boolean down) {
        if (euphoria$down == down) return;
        euphoria$down = down;
        ((LivingEntity) (Object) this).calculateDimensions();
    }

    // лежачий хитбокс: низкий и широкий
    @Inject(method = "getDimensions", at = @At("HEAD"), cancellable = true)
    private void euphoria$lying(EntityPose pose, CallbackInfoReturnable<EntityDimensions> cir) {
        if (euphoria$down) cir.setReturnValue(EntityDimensions.changing(1.1f, 0.5f).withEyeHeight(0.3f));
    }
}
