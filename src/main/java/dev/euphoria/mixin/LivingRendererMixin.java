package dev.euphoria.mixin;

import dev.euphoria.Wound;
import dev.euphoria.client.EuphoriaClient;
import dev.euphoria.client.Poses;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.client.render.entity.model.BipedEntityModel;
import net.minecraft.client.render.entity.model.EntityModel;
import net.minecraft.client.render.entity.model.QuadrupedEntityModel;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.math.RotationAxis;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntityRenderer.class)
public abstract class LivingRendererMixin<T extends LivingEntity, M extends EntityModel<T>> {
    @Shadow protected M model;

    @Inject(method = "render(Lnet/minecraft/entity/LivingEntity;FFLnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;I)V",
            at = @At(value = "INVOKE", shift = At.Shift.AFTER,
                    target = "Lnet/minecraft/client/render/entity/model/EntityModel;setAngles(Lnet/minecraft/entity/Entity;FFFFF)V"))
    private void euphoria$pose(T entity, float yaw, float tickDelta, MatrixStack matrices,
                               VertexConsumerProvider consumers, int light, CallbackInfo ci) {
        var hit = EuphoriaClient.HITS.get(entity.getId());
        if (hit == null) return;
        float w = hit.weight(entity, tickDelta);
        if (w <= 0) return;
        Object current = model;
        if (current instanceof BipedEntityModel<?> biped) Poses.biped(biped, hit.zone(), w, hit.age(entity, tickDelta));
        else if (current instanceof QuadrupedEntityModel<?>) Poses.quadruped(model, hit.zone(), w);
    }

    @Inject(method = "render(Lnet/minecraft/entity/LivingEntity;FFLnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;I)V",
            at = @At("RETURN"))
    private void euphoria$restore(CallbackInfo ci) {
        Poses.restore();
    }

    // Реакция всего тела: пошатывание и падение. Работает на любой модели
    @Inject(method = "setupTransforms", at = @At("TAIL"))
    private void euphoria$body(T entity, MatrixStack matrices, float progress, float bodyYaw,
                               float tickDelta, float scale, CallbackInfo ci) {
        var hit = EuphoriaClient.HITS.get(entity.getId());
        if (hit == null) return;
        float w = hit.weight(entity, tickDelta);
        float age = hit.age(entity, tickDelta);
        float wobble = (float) (Math.sin(age * 0.45) * Math.exp(-age / 20f));
        float back = 0, side = 0;
        switch (hit.zone()) {
            case Wound.HEAD -> back = 16 * wobble;
            case Wound.TORSO -> back = 10 * w + 6 * wobble;
            case Wound.RARM -> side = 10 * wobble;
            case Wound.LARM -> side = -10 * wobble;
            default -> {
                if (hit.damage() >= 6) back = -75 * w;             // падение вперёд и подъём
                else back = -8 * w;
                side = (hit.zone() % 2 == 0 ? -9 : 9) * w;         // перекос на раненую ногу
            }
        }
        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(back));
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(side));
    }
}
