package dev.euphoria.client;

import dev.euphoria.mixin.QuadrupedAccessor;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.render.entity.model.BipedEntityModel;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.math.MathHelper;

/**
 * Физика частей тела. У каждой своя скорость и свои «мышцы», тянущие к позе анимации.
 * Ранение ослабляет мышцы, и часть тела повисает под силой тяжести и инерцией.
 */
public final class Springs {
    private static final class State {
        final float[] x, v;
        float time = -1000, speed;
        int tick;
        long hitStart = -1;
        State(int n) { x = new float[n]; v = new float[n]; }
    }
    private static final Map<Integer, State> POSE = new HashMap<>();
    /** Наклон тела моба, который сейчас рисуется (радианы). */
    public static float tiltBack, tiltSide;

    public static void clear() { POSE.clear(); }

    // по частям: голова, корпус, пр. рука, лев. рука, пр. нога, лев. нога, пр. передняя, лев. передняя
    private static final float[] STIFF = {0.5f, 0.6f, 0.8f, 0.8f, 3f, 3f, 3f, 3f};
    private static final float[] DAMP = {0.9f, 1.2f, 0.9f, 0.9f, 2.6f, 2.6f, 2.6f, 2.6f};
    private static final float[] LOOSE = {0.5f, 0.15f, 1f, 1f, 0.35f, 0.35f, 0.35f, 0.35f};

    public static void biped(BipedEntityModel<?> m, LivingEntity e, float tickDelta) {
        Poses.save(m.head, m.body, m.rightArm, m.leftArm, m.rightLeg, m.leftLeg);
        simulate(new ModelPart[] {m.head, m.body, m.rightArm, m.leftArm, m.rightLeg, m.leftLeg},
                new int[] {0, 1, 2, 3, 4, 5}, e, tickDelta);
        m.hat.copyTransform(m.head);
    }

    public static void quadruped(Object model, LivingEntity e, float tickDelta) {
        var q = (QuadrupedAccessor) model;
        ModelPart[] legs = {q.euphoria$rightHind(), q.euphoria$leftHind(), q.euphoria$rightFront(), q.euphoria$leftFront()};
        Poses.save(legs);
        simulate(legs, new int[] {4, 5, 6, 7}, e, tickDelta);
    }

    // roles совпадают с номерами зон ранения
    private static void simulate(ModelPart[] parts, int[] roles, LivingEntity e, float tickDelta) {
        State s = POSE.computeIfAbsent(e.getId(), id -> new State(parts.length * 3));
        float now = e.age + tickDelta;
        float dt = now - s.time;
        s.time = now;

        // скорость вдоль взгляда тела, нужна для инерции
        double yaw = Math.toRadians(e.bodyYaw);
        float speed = (float) ((e.getX() - e.prevX) * -Math.sin(yaw) + (e.getZ() - e.prevZ) * Math.cos(yaw));
        var hit = EuphoriaClient.HITS.get(e.getId());

        if (s.x.length != parts.length * 3 || dt < 0 || dt > 10) {
            if (s.x.length != parts.length * 3) return;
            for (int i = 0; i < parts.length; i++) {
                s.x[i * 3] = parts[i].pitch;
                s.x[i * 3 + 1] = parts[i].yaw;
                s.x[i * 3 + 2] = parts[i].roll;
            }
            java.util.Arrays.fill(s.v, 0);
            s.speed = speed;
            dt = 0;
        }

        // инерция: при рывке свободные части отстают
        if (e.age != s.tick) {
            s.tick = e.age;
            float accel = MathHelper.clamp(speed - s.speed, -0.25f, 0.25f);
            s.speed = speed;
            for (int i = 0; i < parts.length; i++) s.v[i * 3] += accel * 1.8f * LOOSE[roles[i]];
        }

        // новая пуля: толчок раненой части сильный, остальных слабее
        if (hit != null && hit.start() != s.hitStart) {
            s.hitStart = hit.start();
            float dir = hit.front() ? 1 : -1;
            for (int i = 0; i < parts.length; i++) {
                float power = (roles[i] == hit.zone() ? 1f : 0.3f) * LOOSE[roles[i]];
                s.v[i * 3] += dir * power * 0.7f;
                s.v[i * 3 + 1] += (e.getRandom().nextFloat() - 0.5f) * power * 0.5f;
                s.v[i * 3 + 2] += (e.getRandom().nextFloat() - 0.5f) * power * 0.7f;
            }
        }

        float[] tone = new float[parts.length];
        for (int i = 0; i < parts.length; i++) {
            float t = 1;
            if (e.deathTime > 0) {
                t = 0.08f;
            } else if (hit != null) {
                float recover = Poses.ease(8, 55, hit.age(e, tickDelta));
                float lost = hit.damage() >= 100 ? 0.25f : roles[i] == hit.zone() ? 0.2f : 0.75f;
                t = MathHelper.lerp(recover, lost, 1);
            }
            tone[i] = t;
        }

        while (dt > 0.0001f) {
            float h = Math.min(dt, 0.25f);
            for (int i = 0; i < parts.length; i++) {
                int role = roles[i];
                float[] target = {parts[i].pitch, parts[i].yaw, parts[i].roll};
                // куда часть тянет сила тяжести при наклоне тела
                float[] down = {role == 0 ? -0.4f * tiltBack : tiltBack, 0, -tiltSide};
                for (int a = 0; a < 3; a++) {
                    int n = i * 3 + a;
                    float force = STIFF[role] * (0.1f + 0.9f * tone[i]) * (target[a] - s.x[n]);
                    if (a != 1) force += 0.35f * LOOSE[role] * (1 - tone[i]) * MathHelper.sin(down[a] - s.x[n]);
                    s.v[n] += (force - DAMP[role] * (0.25f + 0.75f * tone[i]) * s.v[n]) * h;
                    s.x[n] += s.v[n] * h;
                    float limit = role >= 4 ? 1.5f : role == 1 ? 0.8f : role == 0 ? 1.2f : 2.9f;
                    if (Math.abs(s.x[n]) > limit) { // сустав дошёл до упора и отскочил
                        s.x[n] = Math.copySign(limit, s.x[n]);
                        s.v[n] *= -0.3f;
                    }
                }
            }
            dt -= h;
        }
        for (int i = 0; i < parts.length; i++) {
            parts[i].pitch = s.x[i * 3];
            parts[i].yaw = s.x[i * 3 + 1];
            parts[i].roll = s.x[i * 3 + 2];
        }
    }
}
