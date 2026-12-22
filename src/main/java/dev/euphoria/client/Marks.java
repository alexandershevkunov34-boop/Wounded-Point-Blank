package dev.euphoria.client;

import dev.euphoria.Wound;
import dev.euphoria.mixin.QuadrupedAccessor;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.entity.model.BipedEntityModel;
import net.minecraft.client.render.entity.model.QuadrupedEntityModel;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;

public final class Marks {
    private static final Identifier TEXTURE = Identifier.of("pb_euphoria", "textures/wound.png");

    public static void draw(Object model, EuphoriaClient.Mark mark, MatrixStack matrices,
                            VertexConsumerProvider consumers, int light) {
        ModelPart part = null;
        float x = 0, y = 0, depth = 2;
        if (model instanceof BipedEntityModel<?> m) {
            switch (mark.zone()) {
                case Wound.HEAD -> { part = m.head; y = -4; depth = 4; }
                case Wound.TORSO -> { part = m.body; y = 6; x = mark.dx() * 2.5f; }
                case Wound.RARM -> { part = m.rightArm; x = -1; y = 3; }
                case Wound.LARM -> { part = m.leftArm; x = 1; y = 3; }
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
        float z = (depth + 0.6f) * (mark.front() ? -1 : 1);

        matrices.push();
        part.rotate(matrices);
        var entry = matrices.peek();
        VertexConsumer buffer = consumers.getBuffer(RenderLayer.getEntityCutoutNoCull(TEXTURE));
        float[][] corners = {{-1, -1, 0, 0}, {-1, 1, 0, 1}, {1, 1, 1, 1}, {1, -1, 1, 0}};
        for (float[] c : corners) {
            buffer.vertex(entry, (x + c[0] * 1.2f) / 16f, (y + c[1] * 1.2f) / 16f, z / 16f)
                    .color(-1).texture(c[2], c[3]).overlay(OverlayTexture.DEFAULT_UV).light(light)
                    .normal(entry, 0, 0, mark.front() ? -1 : 1);
        }
        matrices.pop();
    }
}
