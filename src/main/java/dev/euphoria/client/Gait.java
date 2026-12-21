package dev.euphoria.client;

import net.minecraft.client.model.ModelPart;
import net.minecraft.client.render.entity.model.BipedEntityModel;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.mob.ZombieEntity;
import net.minecraft.util.math.MathHelper;

/** Походка и стойка: вес, перекат, встречные руки, оглядывание. */
public final class Gait {
    public static void biped(BipedEntityModel<?> m, LivingEntity e, float tickDelta) {
        if (e.hasVehicle() || e.isSneaking() || e.isSleeping() || e.isInSwimmingPose()) return;
        Poses.save(m.head, m.hat, m.body, m.rightArm, m.leftArm, m.rightLeg, m.leftLeg);
        float speed = Math.min(1, e.limbAnimator.getSpeed(tickDelta));
        float phase = e.limbAnimator.getPos(tickDelta) * 0.6662f;
        float time = e.age + tickDelta + e.getId() * 17; // чтобы мобы не двигались синхронно
        float idle = 1 - Math.min(1, speed * 4);
        float step = MathHelper.cos(phase);
        // у каждого своя манера: шире или сдержаннее шаг
        speed *= 0.85f + Math.floorMod(e.getId(), 7) * 0.05f;

        // нога быстро выносится вперёд и дольше стоит на опоре
        float skew = 0.22f * MathHelper.sin(phase * 2);
        m.rightLeg.pitch = (step + skew) * 0.95f * speed;
        m.leftLeg.pitch = (-step + skew) * 0.95f * speed;
        m.rightLeg.roll = 0.04f * idle;
        m.leftLeg.roll = -0.04f * idle;
        m.body.yaw += 0.12f * step * speed;

        boolean busy = e instanceof ZombieEntity || e.handSwingProgress > 0 || e.isUsingItem()
                || (e instanceof MobEntity mob && mob.isAttacking());
        if (!busy) {
            swing(m.rightArm, -step * 0.7f * speed, 0.06f);
            swing(m.leftArm, step * 0.7f * speed, -0.06f);
            float sway = 0.025f * MathHelper.sin(time * 0.07f) * idle;
            m.rightArm.roll += sway;
            m.leftArm.roll -= sway;
        }
        // стоя моб дышит и осматривается
        float look = MathHelper.sin(time * 0.021f) * MathHelper.sin(time * 0.0083f);
        m.head.yaw += 0.7f * look * idle;
        m.head.pitch += (0.03f * MathHelper.sin(time * 0.09f) + 0.05f * MathHelper.cos(phase * 2) * speed);
        m.hat.copyTransform(m.head);
    }

    private static void swing(ModelPart arm, float pitch, float roll) {
        arm.pitch = pitch;
        arm.yaw = 0;
        arm.roll = roll;
    }
}
