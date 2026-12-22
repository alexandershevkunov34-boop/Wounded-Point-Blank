package dev.euphoria.mixin;

import dev.euphoria.client.EuphoriaClient;
import dev.euphoria.client.Skeleton;
import dev.euphoria.client.Characters;
import dev.euphoria.client.Marks;
import dev.euphoria.client.Poses;
import dev.euphoria.client.Ragdoll;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import dev.euphoria.client.Springs;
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
        var hit = EuphoriaClient.HITS.get(entity.getId());
        var balance = EuphoriaClient.BALANCE.get(entity.getId());
        float w = hit == null ? 0 : hit.weight(entity, tickDelta);
        if (entity.deathTime == 0) Characters.apply(current, entity, tickDelta);
        if (entity.deathTime == 0 && current instanceof BipedEntityModel<?> hurt) Skeleton.wounded(hurt, entity);
        if (current instanceof BipedEntityModel<?> biped && !entity.isBaby()
                && (entity.deathTime > 0 || Skeleton.active(entity.getId()))) {
            Skeleton.pose(biped, entity, tickDelta);
        } else {
            if (w > 0 && current instanceof QuadrupedEntityModel<?>) Poses.quadruped(model, hit.zone(), w);
            if (current instanceof BipedEntityModel<?> biped) Springs.biped(biped, entity, tickDelta);
            else if (current instanceof QuadrupedEntityModel<?>) Springs.quadruped(current, entity, tickDelta);
        }
        Ragdoll.loose(current, entity, tickDelta);
        Poses.layers(current);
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
            if (entity.getWorld().getTime() - mark.start() <= 1200) {
                Marks.draw(model, mark, matrices, consumers, light, entity, tickDelta);
            }
        }
    }

    @Inject(method = "getLyingAngle", at = @At("HEAD"), cancellable = true)
    private void euphoria$noSideDeath(T entity, CallbackInfoReturnable<Float> cir) {
        if (entity instanceof MobEntity) cir.setReturnValue(0f);
    }

    // Реакция всего тела: пошатывание и падение. Работает на любой модели
    @Inject(method = "setupTransforms", at = @At("TAIL"))
    private void euphoria$body(T entity, MatrixStack matrices, float progress, float bodyYaw,
                               float tickDelta, float scale, CallbackInfo ci) {
        Springs.tiltBack = 0;
        Springs.tiltSide = 0;
        if (!(entity instanceof MobEntity) || entity.hasVehicle() || entity.isSleeping()) return;
        // рэгдолл сам задаёт положение тела, дополнительные наклоны ему не нужны
        if ((Object) model instanceof BipedEntityModel<?> && !entity.isBaby()
                && (entity.deathTime > 0 || Skeleton.active(entity.getId()))) return;
        if (entity.deathTime > 0) {
            // вместо ванильного заваливания на бок падает по направлению выстрела
            var last = EuphoriaClient.HITS.get(entity.getId());
            float k = Ragdoll.fall(entity, tickDelta);
            matrices.translate(0, 0.15f * k, 0);
            Springs.tiltBack = (last != null && !last.front() ? -1.5f : 1.5f) * k;
            matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees((last != null && !last.front() ? -86 : 86) * k));
            return;
        }
        // родная анимация моба не меняется, тело наклоняет только физика равновесия
        var balance = EuphoriaClient.BALANCE.get(entity.getId());
        if (balance == null) return;
        float back = balance.back(tickDelta), side = balance.side(tickDelta);
        Springs.tiltBack = back * MathHelper.RADIANS_PER_DEGREE;
        Springs.tiltSide = side * MathHelper.RADIANS_PER_DEGREE;
        matrices.translate(0, 0.15f * Math.abs(back) / 85f, 0);
        matrices.multiply(RotationAxis.POSITIVE_X.rotationDegrees(back));
        matrices.multiply(RotationAxis.POSITIVE_Z.rotationDegrees(side));
    }
}
