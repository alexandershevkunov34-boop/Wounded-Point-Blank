package dev.euphoria.client;

import java.util.List;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.render.entity.model.BipedEntityModel;
import net.minecraft.client.render.entity.model.SinglePartEntityModel;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.math.MathHelper;

/** Обмякшее тело: смерть и болтающиеся части у мобов с любой моделью. */
public final class Ragdoll {
    public static float fall(LivingEntity e, float tickDelta) {
        float t = MathHelper.clamp((e.deathTime + tickDelta) / 13f, 0, 1);
        return t * t;
    }

    public static void deadBiped(BipedEntityModel<?> m, LivingEntity e, float tickDelta) {
        Poses.save(m.head, m.hat, m.body, m.rightArm, m.leftArm, m.rightLeg, m.leftLeg);
        float k = fall(e, tickDelta);
        float v = (e.getId() % 5 - 2) * 0.12f; // каждый падает чуть по-своему
        set(m.rightArm, -1.4f - v, 0.9f + v, k);
        set(m.leftArm, -0.6f + v, -1.3f + v, k);
        set(m.rightLeg, -0.5f + v, 0.25f, k);
        set(m.leftLeg, 0.15f - v, -0.3f, k);
        m.head.pitch = MathHelper.lerp(k, m.head.pitch, -0.5f);
        m.head.roll += (0.5f + v) * k;
    }

    private static void set(ModelPart p, float pitch, float roll, float k) {
        p.pitch = MathHelper.lerp(k, p.pitch, pitch);
        p.roll = MathHelper.lerp(k, p.roll, roll);
    }

    /** Криперы, пауки, жители, големы и прочие: части раскачиваются от удара. */
    public static void loose(Object model, LivingEntity e, float tickDelta) {
        if (!(model instanceof SinglePartEntityModel<?> single)) return;
        var balance = EuphoriaClient.BALANCE.get(e.getId());
        float dead = e.deathTime > 0 ? fall(e, tickDelta) : 0;
        if (balance == null && dead == 0) return;
        float push = balance == null ? 0 : (balance.back(tickDelta) + balance.side(tickDelta)) / 35f;
        List<ModelPart> parts = single.getPart().traverse().toList();
        for (int i = 1; i < parts.size(); i++) { // 0 — корень модели
            ModelPart p = parts.get(i);
            Poses.save(p);
            float a = MathHelper.sin(i * 2.4f), b = MathHelper.cos(i * 1.7f);
            p.pitch += a * (0.5f * push + 0.45f * dead);
            p.roll += b * (0.35f * push + 0.35f * dead);
        }
    }
}
