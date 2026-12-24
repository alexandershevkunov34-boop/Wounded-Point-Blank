package dev.freecursor.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.freecursor.FreeCursor;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.client.network.ClientPlayerInteractionManager;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPlayerInteractionManager.class)
public class InteractionManagerMixin {
    @WrapMethod(method = "interactItem")
    private ActionResult freecursor$aim(PlayerEntity player, Hand hand, Operation<ActionResult> original) {
        FreeCursor.sendAim();
        FreeCursor.beginAim();
        try {
            return original.call(player, hand);
        } finally {
            FreeCursor.endAim();
        }
    }

    // установка блоков с тем же поворотом, что и на сервере
    @WrapMethod(method = "interactBlock")
    private ActionResult freecursor$aimBlock(ClientPlayerEntity player, Hand hand, BlockHitResult hit,
            Operation<ActionResult> original) {
        FreeCursor.sendAim();
        FreeCursor.beginAim();
        try {
            return original.call(player, hand, hit);
        } finally {
            FreeCursor.endAim();
        }
    }

    // отпускание тетивы лука или трезубца
    @Inject(method = "stopUsingItem", at = @At("HEAD"))
    private void freecursor$release(PlayerEntity player, CallbackInfo ci) {
        FreeCursor.sendAim();
    }
}
