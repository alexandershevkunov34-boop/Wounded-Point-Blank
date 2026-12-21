package dev.euphoria.mixin;

import dev.euphoria.client.EuphoriaClient;
import dev.euphoria.client.Gait;
import dev.euphoria.client.Marks;
import dev.euphoria.client.Poses;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.LivingEntityRenderer;
import net.minecraft.client.render.entity.model.BipedEntityModel;
import net.minecraft.client.render.entity.model.EntityModel;
import net.minecraft.client.render.entity.model.QuadrupedEntityModel;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.util.math.MathHelper;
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
        if (!(entity instanceof MobEntity)) return;
        Object current = model;
        if (current instanceof BipedEntityModel<?> biped) Gait.biped(biped, entity, tickDelta);
        var hit = EuphoriaClient.HITS.get(entity.getId());
        if (hit == null) return;
        float w = hit.weight(entity, tickDelta);
        if (w <= 0) return;
        if (current instanceof BipedEntityModel<?> biped) {
            Poses.biped(biped, hit.zone(), w, hit.age(entity, tickDelta), hit.damage() >= 100);
        } else if (current instanceof QuadrupedEntityModel<?>) {
            Poses.quadruped(model, hit.zone(), w);
        }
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
        if (!(entity instanceof MobEntity) || entity.hasVehicle() || entity.isSleeping()) return;
        // вес при ходьбе: наклон вперёд, перенос веса, крен в повороте
        float speed = Math.min(1, entity.limbAnimator.getSpeed(tickDelta));
        float phase = entity.limbAnimator.getPos(tickDelta) * 0.6662f;
        float turn = MathHelper.clamp(MathHelper.wrapDegrees(entity.bodyYaw - entity.prevBodyYaw), -10, 10);
        float back = -9 * speed * speed, side = 2.5f * MathHelper.sin(phase) * speed + 0.6f * turn * speed;
        float down = 0;

        var balance = EuphoriaClient.BALANCE.get(entity.getId());
        if (balance != null) {
            back += balance.back(tickDelta);
            side += balance.side(tickDelta);
        }
        var hit = EuphoriaClient.HITS.get(entity.getId());
        if (hit != null && hit.damage() >= 100) {
            float age = hit.age(entity, tickDelta);
            float fall = Math.min(age / 12f, 1);
            down = fall * fall * (1 - Poses.ease(45, 75, age));
            float bounce = age > 12 && age < 19 ? MathHelper.sin(MathHelper.PI * (age - 12) / 7) : 0;
            back = MathHelper.lerp(down, back, -82) + 7 * bounce;
            side += 6 * down * MathHelper.sin(age * 0.2f);
        }
        matrices.translate(0, 0.15f * down, 0);
        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(back));
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(side));
    }
}
