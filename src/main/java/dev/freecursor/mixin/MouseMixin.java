package dev.freecursor.mixin;

import dev.freecursor.FreeCursor;
import net.minecraft.client.Mouse;
import net.minecraft.client.network.ClientPlayerEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Mouse.class)
public class MouseMixin {
    @Redirect(method = "updateMouse", at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/network/ClientPlayerEntity;changeLookDirection(DD)V"))
    private void freecursor$move(ClientPlayerEntity player, double dx, double dy) {
        if (!FreeCursor.active()) {
            player.changeLookDirection(dx, dy);
        } else if (FreeCursor.middleDown()) {
            FreeCursor.addMiddleTravel(dx, dy);
            FreeCursor.moveStick(dx, dy);
        } else {
            FreeCursor.moveCursor(dx, dy);
        }
    }

    @Inject(method = "onMouseButton", at = @At("HEAD"))
    private void freecursor$trigger(long window, int button, int action, int mods, CallbackInfo ci) {
        if (button == 0 && action == 1) FreeCursor.onTrigger();
    }
}
