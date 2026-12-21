package dev.euphoria.client;

import dev.euphoria.Wound;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.model.ModelTransform;
import net.minecraft.client.render.entity.model.BipedEntityModel;
import net.minecraft.util.math.MathHelper;

public final class Poses {
    private record Saved(ModelPart part, ModelTransform transform) {}
    private static final List<Saved> SAVED = new ArrayList<>();

    static void save(ModelPart... parts) {
        for (ModelPart p : parts) SAVED.add(new Saved(p, p.getTransform()));
    }

    // модели общие для всех мобов одного вида, поэтому после отрисовки всё возвращаем
    public static void restore() {
        for (int i = SAVED.size() - 1; i >= 0; i--) SAVED.get(i).part.setTransform(SAVED.get(i).transform);
        SAVED.clear();
    }

    public static float ease(float from, float to, float age) {
        float t = MathHelper.clamp((age - from) / (to - from), 0, 1);
        return t * t * (3 - 2 * t);
    }

    public static void biped(BipedEntityModel<?> m, int zone, float w, float age, boolean down) {
        save(m.head, m.hat, m.body, m.rightArm, m.leftArm, m.rightLeg, m.leftLeg);
        // фаза 1: резкий рывок от удара; фаза 2: руки с задержкой тянутся к ране
        float jerk = MathHelper.sin(MathHelper.PI * MathHelper.clamp(age / 7f, 0, 1));
        float out = w >= 1 || age < 20 ? 1 : w;
        float grab = ease(3, 12, age) * out;
        float breath = MathHelper.sin(age * 0.3f) * grab;
        float shake = 0.1f * grab * MathHelper.sin(age * 1.3f) * (float) Math.exp(-age / 30f);
        switch (zone) {
            case Wound.HEAD -> {
                look(m, 0, 0.55f, grab);
                m.head.pitch -= 0.8f * jerk;
                aim(m.rightArm, -2, -3, -4, grab);
                aim(m.leftArm, 2, -3, -4, ease(6, 16, age) * out);
                m.head.roll += shake;
            }
            case Wound.TORSO -> {
                crouch(m, 0.6f * grab);
                look(m, 0, 0.5f, grab);
                aim(m.rightArm, -1, 9, -3, grab);
                aim(m.leftArm, 1, 8, -3, ease(5, 15, age) * out);
                m.rightArm.roll += 1.3f * jerk;
                m.leftArm.roll -= 1.3f * jerk;
                m.head.pitch += 0.06f * breath;
            }
            case Wound.RARM, Wound.LARM -> {
                boolean right = zone == Wound.RARM;
                float s = right ? 1 : -1;
                ModelPart hurt = right ? m.rightArm : m.leftArm;
                ModelPart other = right ? m.leftArm : m.rightArm;
                limp(hurt, 0.12f * s, grab);
                hurt.pitch += 1.3f * jerk + shake;
                hurt.pivotZ += 1.5f * jerk;
                m.body.yaw += 0.3f * s * jerk;
                aim(other, -5 * s, 6, -2, grab);
                look(m, 0.7f * s, 0.4f, grab);
            }
            default -> {
                boolean right = zone == Wound.RLEG;
                float s = right ? 1 : -1;
                crouch(m, grab);
                look(m, 0.35f * s, 0.6f, grab);
                aim(right ? m.rightArm : m.leftArm, -2 * s, 14, -1, grab);
                ModelPart free = right ? m.leftArm : m.rightArm; // балансирует свободной рукой
                free.roll -= s * (0.9f + 0.15f * breath) * grab;
                ModelPart leg = right ? m.rightLeg : m.leftLeg;
                leg.pitch = MathHelper.lerp(grab, leg.pitch, -0.35f) + 0.7f * jerk + shake;
                leg.roll += 0.12f * s * grab;
            }
        }
        // корчится, пока лежит
        if (age > 14 && age < 50 && down) {
            float t = age * 0.35f;
            m.rightLeg.pitch += 0.45f * MathHelper.sin(t);
            m.leftLeg.pitch += 0.45f * MathHelper.sin(t + 2.2f);
            m.head.yaw += 0.4f * MathHelper.sin(t * 0.7f);
            m.body.yaw += 0.12f * MathHelper.sin(t * 0.5f);
        }
        m.rightArm.pivotY += 0.4f * breath;
        m.leftArm.pivotY += 0.4f * breath;
        m.hat.copyTransform(m.head);
    }

    private static void look(BipedEntityModel<?> m, float yaw, float pitch, float w) {
        m.head.yaw = MathHelper.lerp(w, m.head.yaw, yaw);
        m.head.pitch = MathHelper.lerp(w, m.head.pitch, pitch);
    }

    public static void quadruped(Object model, int zone, float w) {
        var q = (dev.euphoria.mixin.QuadrupedAccessor) model;
        ModelPart leg = switch (zone) {
            case Wound.RLEG -> q.euphoria$rightHind();
            case Wound.LLEG -> q.euphoria$leftHind();
            case Wound.RFRONT -> q.euphoria$rightFront();
            case Wound.LFRONT -> q.euphoria$leftFront();
            default -> null;
        };
        if (leg == null) return;
        save(leg);
        leg.pitch = MathHelper.lerp(w, leg.pitch, zone >= Wound.RFRONT ? -0.9f : 0.9f);
    }

    // прямая рука из плечевого сустава смотрит в заданную точку модели
    private static void aim(ModelPart arm, float x, float y, float z, float w) {
        float dx = x - arm.pivotX, dy = y - arm.pivotY, dz = z - arm.pivotZ;
        float len = MathHelper.sqrt(dx * dx + dy * dy + dz * dz);
        arm.pitch = MathHelper.lerp(w, arm.pitch, (float) Math.asin(dz / len));
        arm.yaw = MathHelper.lerp(w, arm.yaw, 0);
        arm.roll = MathHelper.lerp(w, arm.roll, (float) Math.atan2(-dx, dy));
    }

    private static void limp(ModelPart arm, float roll, float w) {
        arm.pitch = MathHelper.lerp(w, arm.pitch, 0);
        arm.yaw = MathHelper.lerp(w, arm.yaw, 0);
        arm.roll = MathHelper.lerp(w, arm.roll, roll);
    }

    private static void crouch(BipedEntityModel<?> m, float w) {
        m.body.pitch = MathHelper.lerp(w, m.body.pitch, 0.5f);
        m.body.pivotY += 3.2f * w;
        m.head.pivotY += 4.2f * w;
        m.rightArm.pivotY += 3.2f * w;
        m.leftArm.pivotY += 3.2f * w;
        m.rightLeg.pivotZ += 4f * w;
        m.leftLeg.pivotZ += 4f * w;
    }
}
