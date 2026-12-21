package dev.euphoria.mixin;

import dev.euphoria.Wound;
import dev.euphoria.client.EuphoriaClient;
import dev.euphoria.client.Marks;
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

    // следы от пуль рисуются в пространстве модели и двигаются вместе с частями тела
    @Inject(method = "render(Lnet/minecraft/entity/LivingEntity;FFLnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;I)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/util/math/MatrixStack;pop()V"))
    private void euphoria$marks(T entity, float yaw, float tickDelta, MatrixStack matrices,
                                VertexConsumerProvider consumers, int light, CallbackInfo ci) {
        var marks = EuphoriaClient.MARKS.get(entity.getId());
        if (marks == null || entity.isInvisible() || entity.isBaby()) return;
        for (var mark : marks) {
            if (entity.getWorld().getTime() - mark.start() <= 600) {
                Marks.draw(model, mark, matrices, consumers, light);
            }
        }
    }

    // Реакция всего тела: пошатывание и падение. Работает на любой модели
    @Inject(method = "setupTransforms", at = @At("TAIL"))
    private void euphoria$body(T entity, MatrixStack matrices, float progress, float bodyYaw,
                               float tickDelta, float scale, CallbackInfo ci) {
        var hit = EuphoriaClient.HITS.get(entity.getId());
        if (hit == null) return;
        float w = hit.weight(entity, tickDelta);
        float age = hit.age(entity, tickDelta);
        float wobble = (float) (Math.sin(age * 0.45) * Math.exp(-age / 14f));
        float jerk = (float) Math.sin(Math.PI * Math.min(age / 8f, 1));
        float back = 0, side = 0, twist = 0;
        boolean leg = hit.zone() >= Wound.RLEG;
        if (leg && hit.damage() >= 6) {
            // падение с ускорением, отскок, лежит, тяжело встаёт
            float fall = Math.min(age / 12f, 1);
            float down = fall * fall * (1 - Poses.ease(45, 75, age));
            float bounce = age > 12 && age < 19 ? (float) Math.sin(Math.PI * (age - 12) / 7) : 0;
            back = -82 * down + 7 * bounce;
            side = (hit.zone() % 2 == 0 ? -8 : 8) * down;
            matrices.translate(0, 0.15f * down, 0);
        } else {
            switch (hit.zone()) {
                case Wound.HEAD -> back = 18 * jerk + 7 * wobble;
                case Wound.TORSO -> back = 14 * jerk - 6 * w + 4 * wobble;
                case Wound.RARM -> { twist = -22 * jerk; side = 6 * wobble; }
                case Wound.LARM -> { twist = 22 * jerk; side = -6 * wobble; }
                default -> {
                    back = -9 * w;
                    side = (hit.zone() % 2 == 0 ? -10 : 10) * w + 3 * wobble;
                }
            }
        }
        matrices.multiply(RotationAxis.POSITIVE_Y.rotationDegrees(twist));
        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(back));
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(side));
    }
}
