package dev.euphoria.client;

import dev.euphoria.Wound;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.render.entity.model.BipedEntityModel;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.math.MathHelper;

/**
 * Что тело пытается сделать прямо сейчас. Готовых сценариев по времени нет:
 * всё выводится из наклона, скорости падения, боли и места ранения.
 * Поверх родной анимации моба, потом результат проходит через физику частей.
 */
public final class Behaviour {
    public static void apply(BipedEntityModel<?> m, LivingEntity e, EuphoriaClient.Balance b, float tickDelta) {
        Poses.save(m.head, m.hat, m.body, m.rightArm, m.leftArm, m.rightLeg, m.leftLeg);
        float time = e.age + tickDelta + e.getId() * 13;
        float tilt = b.back(tickDelta);
        float lying = MathHelper.clamp((Math.abs(tilt) - 40) / 35f, 0, 1);
        float falling = MathHelper.clamp(Math.abs(b.vBack) / 6f, 0, 1) * (1 - lying);
        float pain = Math.min(1, b.pain);

        // 1. зажать рану, если не занят спасением равновесия
        float reach = pain * (1 - falling);
        float right = b.zone == Wound.RARM || b.zone == Wound.RLEG ? 1 : -1;
        switch (b.zone) {
            case Wound.HEAD -> {
                Poses.aim(m.rightArm, -2, -3, -4, reach);
                Poses.aim(m.leftArm, 2, -3, -4, reach * reach);
            }
            case Wound.RARM -> Poses.aim(m.leftArm, -5, 6, -2, reach);
            case Wound.LARM -> Poses.aim(m.rightArm, 5, 6, -2, reach);
            case Wound.RLEG, Wound.LLEG -> {
                Poses.aim(right > 0 ? m.rightArm : m.leftArm, -2 * right, 13, -2, reach);
                m.body.pitch += 0.4f * reach;
            }
            default -> {
                Poses.aim(m.rightArm, -1, 9, -3, reach);
                Poses.aim(m.leftArm, 1, 8, -3, reach * reach);
            }
        }
        m.head.pitch += 0.45f * reach;

        // 2. падает: выбрасывает руки и пытается удержаться
        float dir = tilt >= 0 ? 1 : -1;
        blend(m.rightArm, -1.4f - 0.9f * dir, 0.8f, falling);
        blend(m.leftArm, -1.4f - 0.9f * dir, -0.8f, falling);

        // 3. шагает под центр тяжести; чем сильнее качает, тем шире шаг
        float stagger = MathHelper.clamp((Math.abs(b.vBack) + Math.abs(b.vSide)) / 7f, 0, 1) * (1 - lying);
        float step = MathHelper.sin(time * 0.9f) * 0.8f * stagger;
        m.rightLeg.pitch += step + tilt * 0.012f * (1 - lying);
        m.leftLeg.pitch += -step + tilt * 0.012f * (1 - lying);

        // 4. лежит: корчится от боли, частоты не совпадают и движения не повторяются
        float writhe = lying * pain;
        m.rightLeg.pitch += writhe * 0.7f * MathHelper.sin(time * 0.31f) * MathHelper.sin(time * 0.13f);
        m.leftLeg.pitch += writhe * 0.7f * MathHelper.sin(time * 0.23f + 2) * MathHelper.sin(time * 0.17f);
        m.head.yaw += writhe * 0.9f * MathHelper.sin(time * 0.19f);
        m.body.yaw += writhe * 0.25f * MathHelper.sin(time * 0.11f);

        // 5. встаёт: опирается руками
        float rising = lying * b.strength;
        blend(m.rightArm, -0.9f * dir, 0.35f, rising);
        blend(m.leftArm, -0.9f * dir, -0.35f, rising);
        m.hat.copyTransform(m.head);
    }

    private static void blend(ModelPart p, float pitch, float roll, float w) {
        p.pitch = MathHelper.lerp(w, p.pitch, pitch);
        p.roll = MathHelper.lerp(w, p.roll, roll);
    }
}
