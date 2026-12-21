package dev.euphoria.mixin;

import dev.euphoria.client.Skeleton;
import net.minecraft.client.render.entity.feature.FeatureRenderer;
import net.minecraft.client.render.entity.model.BipedEntityModel;
import net.minecraft.client.render.entity.model.EntityModel;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Отдельные слои одежды (утопленник, зимогор) повторяют позу тела, а не стоят на месте. */
@Mixin(FeatureRenderer.class)
public abstract class OverlayMixin {
    @SuppressWarnings({"unchecked", "rawtypes"})
    @Inject(require = 0,
            method = "render(Lnet/minecraft/client/render/entity/model/EntityModel;Lnet/minecraft/client/render/entity/model/EntityModel;Lnet/minecraft/util/Identifier;Lnet/minecraft/client/util/math/MatrixStack;Lnet/minecraft/client/render/VertexConsumerProvider;ILnet/minecraft/entity/LivingEntity;FFFFFFI)V",
            at = @At(value = "INVOKE", shift = At.Shift.AFTER,
                    target = "Lnet/minecraft/client/render/entity/model/EntityModel;setAngles(Lnet/minecraft/entity/Entity;FFFFF)V"))
    private static <T extends LivingEntity> void euphoria$follow(
            EntityModel<T> context, EntityModel<T> layer, Identifier texture, MatrixStack matrices,
            VertexConsumerProvider consumers, int light, T entity, float limbAngle, float limbDistance,
            float age, float headYaw, float headPitch, float tickDelta, int color, CallbackInfo ci) {
        if (context instanceof BipedEntityModel from && layer instanceof BipedEntityModel to
                && Skeleton.active(entity.getId())) {
            from.copyBipedStateTo(to);
        }
    }
}
