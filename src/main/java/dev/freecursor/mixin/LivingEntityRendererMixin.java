package dev.freecursor.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.freecursor.FreeCursor;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.math.MathHelper;
import org.spongepowered.asm.mixin.Mixin;

// своя модель в 3-м лице поворачивает голову и корпус к курсору
@Mixin(LivingEntityRenderer.class)
public class LivingEntityRendererMixin {
    @WrapMethod(method = "render(Lnet/minecraft/entity/LivingEntity;FFLnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;I)V")
    private void freecursor$pose(LivingEntity entity, float yaw, float tickDelta, MatrixStack matrices,
            VertexConsumerProvider consumers, int light, Operation<Void> original) {
        MinecraftClient mc = MinecraftClient.getInstance();
        // на экранах (инвентарь) у модели свой поворот
        float[] aim = entity == mc.player && mc.currentScreen == null ? FreeCursor.aimAngles() : null;
        if (aim == null) {
            original.call(entity, yaw, tickDelta, matrices, consumers, light);
            return;
        }
        float head = entity.headYaw, prevHead = entity.prevHeadYaw;
        float body = entity.bodyYaw, prevBody = entity.prevBodyYaw;
        float pitch = entity.getPitch(), prevPitch = entity.prevPitch;

        entity.headYaw = entity.prevHeadYaw = aim[0];
        // корпус доворачивается, если голова ушла дальше чем на 50 градусов
        float turn = MathHelper.wrapDegrees(aim[0] - body);
        entity.bodyYaw = entity.prevBodyYaw = body + turn - MathHelper.clamp(turn, -50, 50);
        entity.setPitch(aim[1]);
        entity.prevPitch = aim[1];
        try {
            original.call(entity, yaw, tickDelta, matrices, consumers, light);
        } finally {
            entity.headYaw = head;
            entity.prevHeadYaw = prevHead;
            entity.bodyYaw = body;
            entity.prevBodyYaw = prevBody;
            entity.setPitch(pitch);
            entity.prevPitch = prevPitch;
        }
    }
}
