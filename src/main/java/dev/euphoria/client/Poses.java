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

    private static void save(ModelPart... parts) {
        for (ModelPart p : parts) SAVED.add(new Saved(p, p.getTransform()));
    }

    // модели общие для всех мобов одного вида, поэтому после отрисовки всё возвращаем
    public static void restore() {
        for (Saved s : SAVED) s.part.setTransform(s.transform);
        SAVED.clear();
    }

    public static void biped(BipedEntityModel<?> m, int zone, float w, float age) {
        float shake = 0.12f * w * MathHelper.sin(age * 1.3f) * (float) Math.exp(-age / 30f);
        save(m.head, m.hat, m.body, m.rightArm, m.leftArm, m.rightLeg, m.leftLeg);
        switch (zone) {
            case Wound.HEAD -> {
                aim(m.rightArm, -2, -3, -4, w);
                aim(m.leftArm, 2, -3, -4, w);
                m.head.pitch = MathHelper.lerp(w, m.head.pitch, 0.5f);
            }
            case Wound.TORSO -> {
                aim(m.rightArm, -1, 8, -3, w);
                aim(m.leftArm, 1, 7, -3, w);
                m.head.pitch = MathHelper.lerp(w, m.head.pitch, 0.35f);
            }
            case Wound.RARM -> { limp(m.rightArm, 0.1f, w); aim(m.leftArm, -5, 6, -2, w); }
            case Wound.LARM -> { limp(m.leftArm, -0.1f, w); aim(m.rightArm, 5, 6, -2, w); }
            default -> {
                boolean right = zone == Wound.RLEG;
                crouch(m, w);
                aim(right ? m.rightArm : m.leftArm, right ? -2 : 2, 14, -1, w);
                ModelPart leg = right ? m.rightLeg : m.leftLeg;
                leg.pitch = MathHelper.lerp(w, leg.pitch, -0.35f);
            }
        }
        if (zone == Wound.RARM) m.rightArm.pitch += shake;
        else if (zone == Wound.LARM) m.leftArm.pitch += shake;
        else if (zone == Wound.RLEG) m.rightLeg.pitch += shake;
        else if (zone == Wound.LLEG) m.leftLeg.pitch += shake;
        else m.head.roll += shake;
        m.hat.copyTransform(m.head);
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
