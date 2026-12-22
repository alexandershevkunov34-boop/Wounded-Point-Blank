package dev.euphoria.client;

import dev.euphoria.Wound;
import dev.euphoria.mixin.QuadrupedAccessor;
import java.util.ArrayList;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.model.BipedEntityModel;
import net.minecraft.client.render.entity.model.QuadrupedEntityModel;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.MathHelper;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Раны на теле: пулевое отверстие и подтёк, который стекает вниз по телу с учётом наклона. */
public final class Marks {
    private static final Identifier HOLE = Identifier.of("pb_euphoria", "textures/blood/hole.png");
    private static final Identifier RIVULET = Identifier.of("pb_euphoria", "textures/blood/rivulet.png");
    private static final float STEP = 0.8f;

    public static void draw(Object model, EuphoriaClient.Mark mark, MatrixStack matrices,
                            VertexConsumerProvider consumers, int light, LivingEntity entity, float tickDelta) {
        ModelPart part = null;
        float x = 0, y = 0, depth = 2, minX = -2, maxX = 2, minY = 0, maxY = 12;
        if (model instanceof BipedEntityModel<?> m) {
            switch (mark.zone()) {
                case Wound.HEAD -> { part = m.head; y = -4; depth = 4; minX = -4; maxX = 4; minY = -8; maxY = 0; }
                case Wound.TORSO -> { part = m.body; y = 6; x = mark.dx() * 2.5f; minX = -4; maxX = 4; }
                case Wound.RARM -> { part = m.rightArm; x = -1; y = 3; minX = -3; maxX = 1; minY = -2; maxY = 10; }
                case Wound.LARM -> { part = m.leftArm; x = 1; y = 3; minX = -1; maxX = 3; minY = -2; maxY = 10; }
                case Wound.RLEG -> { part = m.rightLeg; y = 4; }
                case Wound.LLEG -> { part = m.leftLeg; y = 4; }
                default -> { }
            }
        } else if (model instanceof QuadrupedEntityModel<?>) {
            var q = (QuadrupedAccessor) model;
            part = switch (mark.zone()) {
                case Wound.RLEG -> q.euphoria$rightHind();
                case Wound.LLEG -> q.euphoria$leftHind();
                case Wound.RFRONT -> q.euphoria$rightFront();
                case Wound.LFRONT -> q.euphoria$leftFront();
                default -> null;
            };
            y = 3;
        }
        if (part == null) return;
        y += mark.dy() * (mark.zone() == Wound.TORSO ? 4f : 2.5f);
        float z = (depth + 0.55f) * (mark.front() ? -1 : 1);
        float nz = mark.front() ? -1 : 1;
        float now = entity.getWorld().getTime() + tickDelta, age = now - mark.start();

        // подтёк: растёт, пока идёт кровь, в сторону "вниз" в системе координат части тела
        if (mark.pts == null) {
            mark.pts = new ArrayList<>();
            mark.pts.add(new float[] {x, y});
        }
        float dt = mark.last < 0 ? 0 : MathHelper.clamp(now - mark.last, 0, 4);
        mark.last = now;
        float bleed = mark.artery ? 170 : 280;
        Vector3f g = new Quaternionf().rotationZYX(part.roll, part.yaw, part.pitch).conjugate()
                .transform(new Vector3f(0, 1, 0));
        float slide = MathHelper.sqrt(g.x * g.x + g.y * g.y);
        if (age < bleed && slide > 0.2f && mark.pts.size() < 22) {
            mark.acc += dt * (mark.artery ? 1.2f : 0.4f) * slide * (1 - 0.6f * age / bleed);
            while (mark.acc >= STEP && mark.pts.size() < 22) {
                mark.acc -= STEP;
                float[] last = mark.pts.get(mark.pts.size() - 1);
                float nx = MathHelper.clamp(last[0] + g.x / slide * STEP, minX + 0.4f, maxX - 0.4f);
                float ny = Math.min(last[1] + g.y / slide * STEP, maxY - 0.2f);
                if (Math.abs(nx - last[0]) + Math.abs(ny - last[1]) < 0.05f) break; // упёрлось в край части тела
                mark.pts.add(new float[] {nx, ny});
            }
        }

        float dry = Math.min(1, age / 900f), fade = age > 1000 ? Math.max(0, 1 - (age - 1000) / 200f) : 1;
        int red = (int) (205 - 115 * dry), green = (int) (22 - 16 * dry), alpha = (int) (235 * fade);

        matrices.push();
        part.rotate(matrices);
        var entry = matrices.peek();
        VertexConsumer hole = consumers.getBuffer(RenderLayer.getEntityTranslucent(HOLE));
        float[][] corners = {{-1, -1, 0, 0}, {-1, 1, 0, 1}, {1, 1, 1, 1}, {1, -1, 1, 0}};
        for (float[] c : corners) {
            hole.vertex(entry, (mark.pts.get(0)[0] + c[0] * 1.25f) / 16f, (mark.pts.get(0)[1] + c[1] * 1.25f) / 16f, z / 16f)
                    .color(255, 255, 255, alpha).texture(c[2], c[3]).overlay(OverlayTexture.DEFAULT_UV).light(light)
                    .normal(entry, 0, 0, nz);
        }
        int n = mark.pts.size();
        if (n >= 2) {
            VertexConsumer flow = consumers.getBuffer(RenderLayer.getEntityTranslucent(RIVULET));
            float zz = (z + 0.01f * nz) / 16f;
            for (int i = 0; i < n - 1; i++) {
                float[] a = mark.pts.get(i), b = mark.pts.get(i + 1);
                float dx = b[0] - a[0], dy = b[1] - a[1], len = MathHelper.sqrt(dx * dx + dy * dy);
                if (len < 1e-4f) continue;
                float px = -dy / len, py = dx / len; // поперёк потока
                float w0 = 0.55f * (1 - 0.3f * i / n), w1 = 0.55f * (1 - 0.3f * (i + 1) / n);
                float v0 = (float) i / (n - 1), v1 = (float) (i + 1) / (n - 1);
                if (i == n - 2) w1 = 0.8f; // капля на конце
                put(flow, entry, a[0] - px * w0, a[1] - py * w0, zz, 0, v0, red, green, alpha, light, nz);
                put(flow, entry, a[0] + px * w0, a[1] + py * w0, zz, 1, v0, red, green, alpha, light, nz);
                put(flow, entry, b[0] + px * w1, b[1] + py * w1, zz, 1, v1, red, green, alpha, light, nz);
                put(flow, entry, b[0] - px * w1, b[1] - py * w1, zz, 0, v1, red, green, alpha, light, nz);
            }
        }
        matrices.pop();
    }

    private static void put(VertexConsumer c, MatrixStack.Entry e, float x, float y, float z, float u, float v,
                            int r, int g, int a, int light, float nz) {
        c.vertex(e, x / 16f, y / 16f, z).color(r, g, g, a).texture(u, v).overlay(OverlayTexture.DEFAULT_UV)
                .light(light).normal(e, 0, 0, nz);
    }
}
