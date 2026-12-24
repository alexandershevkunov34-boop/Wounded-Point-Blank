package dev.freecursor.mixin;

import dev.freecursor.FreeCursor;
import net.minecraft.client.network.ClientPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPlayerEntity.class)
public class ClientPlayerEntityMixin {
    @Unique private boolean freecursor$aiming;

    // сервер и другие игроки видят поворот в сторону курсора
    @Inject(method = "sendMovementPackets", at = @At("HEAD"))
    private void freecursor$before(CallbackInfo ci) {
        ClientPlayerEntity self = (ClientPlayerEntity) (Object) this;
        freecursor$aiming = FreeCursor.active() && !self.isFallFlying();
        if (freecursor$aiming) FreeCursor.beginAim();
    }

    @Inject(method = "sendMovementPackets", at = @At("RETURN"))
    private void freecursor$after(CallbackInfo ci) {
        if (freecursor$aiming) FreeCursor.endAim();
        freecursor$aiming = false;
    }
}
