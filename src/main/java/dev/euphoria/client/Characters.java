package dev.euphoria.client;

import dev.euphoria.mixin.QuadrupedAccessor;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.render.entity.model.BipedEntityModel;
import net.minecraft.client.render.entity.model.QuadrupedEntityModel;
import net.minecraft.client.render.entity.model.SinglePartEntityModel;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.mob.AbstractSkeletonEntity;
import net.minecraft.entity.mob.CreeperEntity;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.mob.SpiderEntity;
import net.minecraft.entity.mob.ZombieEntity;
import net.minecraft.entity.passive.IronGolemEntity;
import net.minecraft.util.math.MathHelper;

/** Свои анимации ходьбы и покоя вместо ванильных, у каждого типа моба свой характер. */
public final class Characters {
    public static void apply(Object model, LivingEntity e, float tickDelta) {
        if (e.hasVehicle() || e.isSleeping()) return;
        float speed = Math.min(1, e.limbAnimator.getSpeed(tickDelta));
        float phase = e.limbAnimator.getPos(tickDelta) * 0.6662f;
        float time = e.age + tickDelta + e.getId() * 17;
        boolean fighting = e.handSwingProgress > 0 || e.isUsingItem() || (e instanceof MobEntity m && m.isAttacking());

        if (model instanceof BipedEntityModel<?> b) humanoid(b, e, speed, phase, time, fighting);
        else if (model instanceof QuadrupedEntityModel<?>) animal((QuadrupedAccessor) model, speed, phase, time);
        else if (model instanceof SinglePartEntityModel<?> s) other(s.getPart(), e, speed, phase, time, fighting);
    }

    private static void humanoid(BipedEntityModel<?> m, LivingEntity e, float speed, float phase, float time, boolean fighting) {
        Poses.save(m.head, m.hat, m.body, m.rightArm, m.leftArm, m.rightLeg, m.leftLeg);
        float step = MathHelper.cos(phase);
        if (e instanceof ZombieEntity) {
            // шаркает: левая нога волочится, тело и голова болтаются
            m.rightLeg.pitch = step * 0.9f * speed;
            m.leftLeg.pitch = -step * 0.35f * speed + 0.15f * speed;
            m.leftLeg.roll = -0.08f;
            m.body.yaw = 0.18f * MathHelper.sin(phase) * speed;
            m.head.roll = 0.25f + 0.1f * MathHelper.sin(time * 0.08f);
            float reach = fighting ? -1.6f : -0.5f;
            m.rightArm.pitch = reach + 0.2f * MathHelper.sin(time * 0.11f) + 0.25f * step * speed;
            m.leftArm.pitch = reach * 0.6f + 0.25f * MathHelper.sin(time * 0.07f + 2) - 0.25f * step * speed;
            m.rightArm.yaw = -0.1f;
            m.leftArm.yaw = 0.1f;
        } else if (e instanceof AbstractSkeletonEntity) {
            // дёрганые движения рывками
            float snap = MathHelper.floor(phase * 2) / 2f;
            float s = MathHelper.cos(snap);
            m.rightLeg.pitch = s * 1.1f * speed;
            m.leftLeg.pitch = -s * 1.1f * speed;
            m.head.yaw += MathHelper.sin(time * 0.05f) > 0.93f ? 0.5f : 0;
            if (!fighting) {
                m.rightArm.pitch = -s * 0.5f * speed;
                m.leftArm.pitch = s * 0.5f * speed;
                m.rightArm.roll = 0.15f;
                m.leftArm.roll = -0.15f;
            }
        } else {
            m.rightLeg.pitch = (step + 0.2f * MathHelper.sin(phase * 2)) * speed;
            m.leftLeg.pitch = (-step + 0.2f * MathHelper.sin(phase * 2)) * speed;
            m.body.yaw = 0.12f * step * speed;
            m.head.yaw += 0.6f * MathHelper.sin(time * 0.02f) * (1 - speed);
            if (!fighting) {
                m.rightArm.pitch = -step * 0.7f * speed;
                m.leftArm.pitch = step * 0.7f * speed;
            }
        }
        m.hat.copyTransform(m.head);
    }

    private static void animal(QuadrupedAccessor q, float speed, float phase, float time) {
        ModelPart[] legs = {q.euphoria$leftHind(), q.euphoria$leftFront(), q.euphoria$rightHind(), q.euphoria$rightFront()};
        Poses.save(legs);
        // ноги переступают по очереди, а не крест-накрест
        for (int i = 0; i < 4; i++) {
            legs[i].pitch = MathHelper.cos(phase - i * MathHelper.HALF_PI) * 0.9f * speed;
        }
        legs[0].pitch += 0.12f * Math.max(0, MathHelper.sin(time * 0.03f)) * (1 - speed);
    }

    private static void other(ModelPart root, LivingEntity e, float speed, float phase, float time, boolean fighting) {
        ModelPart head = child(root, "head");
        float step = MathHelper.cos(phase);
        if (e instanceof SpiderEntity) {
            String[] names = {"hind", "middle_hind", "middle_front", "front"};
            for (int i = 0; i < 4; i++) {
                for (String side : new String[] {"right_", "left_"}) {
                    ModelPart leg = child(root, side + names[i] + "_leg");
                    if (leg == null) continue;
                    float dir = side.equals("right_") ? 1 : -1;
                    float wave = MathHelper.sin(phase + i * 1.6f + (dir > 0 ? 0 : 3.14f));
                    leg.yaw += 0.2f * wave * speed * dir;
                    leg.roll += 0.25f * Math.max(0, wave) * speed * dir + 0.04f * MathHelper.sin(time * 0.1f + i) * dir;
                }
            }
        } else if (e instanceof CreeperEntity) {
            // крадётся с опущенной головой и озирается
            if (head != null) {
                head.pitch += 0.3f;
                head.yaw += 0.7f * MathHelper.sin(time * 0.045f) * (1 - speed);
            }
            set(child(root, "right_hind_leg"), step * 0.7f * speed);
            set(child(root, "left_front_leg"), step * 0.7f * speed);
            set(child(root, "left_hind_leg"), -step * 0.7f * speed);
            set(child(root, "right_front_leg"), -step * 0.7f * speed);
        } else if (e instanceof IronGolemEntity) {
            float heavy = step * Math.abs(step); // тяжёлый топот
            set(child(root, "right_leg"), heavy * 1.1f * speed);
            set(child(root, "left_leg"), -heavy * 1.1f * speed);
            if (!fighting) {
                set(child(root, "right_arm"), -heavy * 0.6f * speed + 0.05f * MathHelper.sin(time * 0.05f));
                set(child(root, "left_arm"), heavy * 0.6f * speed - 0.05f * MathHelper.sin(time * 0.05f));
            }
        } else {
            // жители и похожие: мелкие суетливые шаги и боязливые взгляды
            float quick = MathHelper.cos(phase * 1.5f);
            set(child(root, "right_leg"), quick * 0.6f * speed);
            set(child(root, "left_leg"), -quick * 0.6f * speed);
            if (head != null) {
                head.yaw += 0.6f * MathHelper.sin(time * 0.09f) * MathHelper.sin(time * 0.023f);
                head.roll += 0.06f * quick * speed;
            }
        }
    }

    // у разных моделей разный набор частей
    private static ModelPart child(ModelPart root, String name) {
        try {
            ModelPart part = root.getChild(name);
            Poses.save(part);
            return part;
        } catch (java.util.NoSuchElementException missing) {
            return null;
        }
    }

    private static void set(ModelPart p, float pitch) {
        if (p != null) p.pitch = pitch;
    }
}
