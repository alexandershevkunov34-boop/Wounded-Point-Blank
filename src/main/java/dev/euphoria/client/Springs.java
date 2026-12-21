package dev.euphoria.client;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.render.entity.model.BipedEntityModel;
import net.minecraft.entity.LivingEntity;

/** Инерция: поза не выставляется сразу, а догоняется пружиной с разгоном и перелётом. */
public final class Springs {
    private static final class State {
        final float[] x, v;
        float time;
        State(int n) { x = new float[n]; v = new float[n]; time = -1000; }
    }
    private static final Map<Integer, State> POSE = new HashMap<>(), LEAN = new HashMap<>();

    public static void clear() { POSE.clear(); LEAN.clear(); }

    // k — жёсткость, c — затухание
    private static void follow(State s, float[] target, float[] k, float[] c, float now) {
        float dt = now - s.time;
        s.time = now;
        if (dt < 0 || dt > 10) { // моб давно не был виден
            System.arraycopy(target, 0, s.x, 0, target.length);
            java.util.Arrays.fill(s.v, 0);
            return;
        }
        while (dt > 0.0001f) {
            float h = Math.min(dt, 0.25f);
            for (int i = 0; i < target.length; i++) {
                s.v[i] += (k[i] * (target[i] - s.x[i]) - c[i] * s.v[i]) * h;
                s.x[i] += s.v[i] * h;
            }
            dt -= h;
        }
    }

    // голова, корпус, руки (расслаблены), ноги (напряжены)
    private static final float[] K = expand(0.5f, 0.6f, 0.8f, 0.8f, 3f, 3f);
    private static final float[] C = expand(1f, 1.2f, 1.05f, 1.05f, 2.8f, 2.8f);

    private static float[] expand(float... perPart) {
        float[] out = new float[perPart.length * 3];
        for (int i = 0; i < out.length; i++) out[i] = perPart[i / 3];
        return out;
    }

    public static void biped(BipedEntityModel<?> m, LivingEntity e, float tickDelta) {
        ModelPart[] parts = {m.head, m.body, m.rightArm, m.leftArm, m.rightLeg, m.leftLeg};
        float[] target = new float[18];
        for (int i = 0; i < parts.length; i++) {
            target[i * 3] = parts[i].pitch;
            target[i * 3 + 1] = parts[i].yaw;
            target[i * 3 + 2] = parts[i].roll;
        }
        State s = POSE.computeIfAbsent(e.getId(), id -> new State(18));
        follow(s, target, K, C, e.age + tickDelta);
        for (int i = 0; i < parts.length; i++) {
            parts[i].pitch = s.x[i * 3];
            parts[i].yaw = s.x[i * 3 + 1];
            parts[i].roll = s.x[i * 3 + 2];
        }
        m.hat.copyTransform(m.head);
    }

    private static final float[] LEAN_K = {0.25f, 0.2f}, LEAN_C = {0.55f, 0.55f};

    /** Наклон всего тела: заваливается при старте и остановке. */
    public static float[] lean(LivingEntity e, float tickDelta, float back, float side) {
        State s = LEAN.computeIfAbsent(e.getId(), id -> new State(2));
        follow(s, new float[] {back, side}, LEAN_K, LEAN_C, e.age + tickDelta);
        return s.x;
    }
}
