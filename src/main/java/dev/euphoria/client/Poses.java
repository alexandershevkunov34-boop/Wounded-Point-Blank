package dev.euphoria.client;

import dev.euphoria.Wound;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.model.ModelTransform;
import net.minecraft.util.math.MathHelper;

public final class Poses {
    private record Saved(ModelPart part, ModelTransform transform) {}
    private static final List<Saved> SAVED = new ArrayList<>();

    /** Второй слой (куртка, рукава, штанины пиглинов) должен повторять тело. */
    public static void layers(Object model) {
        if (!(model instanceof net.minecraft.client.render.entity.model.PlayerEntityModel<?> m)) return;
        save(m.jacket, m.rightSleeve, m.leftSleeve, m.rightPants, m.leftPants);
        m.jacket.copyTransform(m.body);
        m.rightSleeve.copyTransform(m.rightArm);
        m.leftSleeve.copyTransform(m.leftArm);
        m.rightPants.copyTransform(m.rightLeg);
        m.leftPants.copyTransform(m.leftLeg);
    }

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
    static void aim(ModelPart arm, float x, float y, float z, float w) {
        float dx = x - arm.pivotX, dy = y - arm.pivotY, dz = z - arm.pivotZ;
        float len = MathHelper.sqrt(dx * dx + dy * dy + dz * dz);
        arm.pitch = MathHelper.lerp(w, arm.pitch, (float) Math.asin(dz / len));
        arm.yaw = MathHelper.lerp(w, arm.yaw, 0);
        arm.roll = MathHelper.lerp(w, arm.roll, (float) Math.atan2(-dx, dy));
    }
}
