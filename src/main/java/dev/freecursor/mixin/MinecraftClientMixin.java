package dev.freecursor.mixin;

import dev.freecursor.FreeCursor;
import dev.freecursor.PickInvoker;
import net.minecraft.client.MinecraftClient;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(MinecraftClient.class)
public abstract class MinecraftClientMixin implements PickInvoker {
    @Shadow private void doItemPick() {}

    @Override
    public void freecursor$pick() {
        doItemPick();
    }

    @Inject(method = "doItemPick", at = @At("HEAD"), cancellable = true)
    private void freecursor$holdToRotate(CallbackInfo ci) {
        if (FreeCursor.active() && !FreeCursor.allowPick && FreeCursor.middleDown()) ci.cancel();
    }
}
