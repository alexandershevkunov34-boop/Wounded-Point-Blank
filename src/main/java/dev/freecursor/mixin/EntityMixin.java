package dev.freecursor.mixin;

import dev.freecursor.FreeCursor;
import net.minecraft.entity.Entity;
import net.minecraft.util.math.Vec3d;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

// пока в руках ствол, клиентский код оружия «смотрит» туда же, куда курсор
@Mixin(Entity.class)
public class EntityMixin {
    @Inject(method = "getRotationVec(F)Lnet/minecraft/util/math/Vec3d;", at = @At("HEAD"), cancellable = true)
    private void freecursor$look(float tickDelta, CallbackInfoReturnable<Vec3d> cir) {
        Vec3d look = FreeCursor.gunLook((Entity) (Object) this);
        if (look != null) cir.setReturnValue(look);
    }

    @Inject(method = "getRotationVector()Lnet/minecraft/util/math/Vec3d;", at = @At("HEAD"), cancellable = true)
    private void freecursor$lookNow(CallbackInfoReturnable<Vec3d> cir) {
        Vec3d look = FreeCursor.gunLook((Entity) (Object) this);
        if (look != null) cir.setReturnValue(look);
    }
}
