package dev.freecursor.mixin;

import dev.freecursor.Config;
import dev.freecursor.FreeCursor;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.AbstractClientPlayerEntity;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.item.HeldItemRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Arm;
import net.minecraft.util.Hand;
import net.minecraft.util.math.RotationAxis;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(HeldItemRenderer.class)
public class HeldItemRendererMixin {
    @Inject(method = "renderFirstPersonItem", at = @At("HEAD"))
    private void freecursor$aimHand(AbstractClientPlayerEntity player, float tickDelta, float pitch,
            Hand hand, float swing, ItemStack item, float equip, MatrixStack matrices,
            VertexConsumerProvider consumers, int light, CallbackInfo ci) {
        matrices.push();
        // оружие наводится через проекцию (GameRendererMixin), здесь его не трогаем
        if (FreeCursor.holdingGun()) return;
        Arm arm = hand == Hand.MAIN_HAND ? player.getMainArm() : player.getMainArm().getOpposite();
        float side = arm == Arm.RIGHT ? 1 : -1;
        // вторая рука следует за курсором слабее
        float power = hand == Hand.MAIN_HAND ? 1f : 0.35f;
        // натянутый лук крупный: доворачиваем его меньше, чтобы не закрывал экран
        if (player.isUsingItem()) power *= 0.35f;
        float hx = FreeCursor.handX * power;
        float hy = FreeCursor.handY * power;

        MinecraftClient mc = MinecraftClient.getInstance();
        double aspect = (double) mc.getWindow().getFramebufferWidth() / mc.getWindow().getFramebufferHeight();
        double tan = Math.tan(Math.toRadians(35)); // рука рисуется с FOV 70
        float yaw = (float) Math.toDegrees(Math.atan(hx * tan * aspect)) * Config.HAND_AIM;
        float up = (float) Math.toDegrees(Math.atan(hy * tan)) * Config.HAND_AIM;

        // вращаем вокруг «плеча», чтобы предмет наводился, как ствол
        matrices.translate(hx * Config.HAND_SHIFT_X, hy * Config.HAND_SHIFT_Y, 0);
        matrices.translate(side * 0.5f, -0.5f, 0);
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(-yaw));
        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(up));
        matrices.translate(-side * 0.5f, 0.5f, 0);
    }

    @Inject(method = "renderFirstPersonItem", at = @At("RETURN"))
    private void freecursor$pop(AbstractClientPlayerEntity player, float tickDelta, float pitch,
            Hand hand, float swing, ItemStack item, float equip, MatrixStack matrices,
            VertexConsumerProvider consumers, int light, CallbackInfo ci) {
        matrices.pop();
    }

    // ванильная инерция руки: при отдаче камера уходит вверх, а ствол отстаёт внизу
    @Inject(method = "renderItem(FLnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider$Immediate;Lnet/minecraft/client/network/ClientPlayerEntity;I)V",
            at = @At("HEAD"))
    private void freecursor$noGunLag(float tickDelta, MatrixStack matrices, VertexConsumerProvider.Immediate consumers,
            ClientPlayerEntity player, int light, CallbackInfo ci) {
        if (!FreeCursor.isGun(player.getMainHandStack())) return;
        player.renderPitch = player.lastRenderPitch = player.getPitch(tickDelta);
        player.renderYaw = player.lastRenderYaw = player.getYaw(tickDelta);
    }
}
