package dev.freecursor;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.entity.LivingEntity;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

public class FreeCursorClient implements ClientModInitializer {
    private static final String[] RETICLE = {
            "......###......",
            ".......#.......",
            ".......#.......",
            "...............",
            "...............",
            "...............",
            "#.............#",
            "###....#....###",
            "#.............#",
            "...............",
            "...............",
            "...............",
            ".......#.......",
            ".......#.......",
            "......###......",
    };

    @Override
    public void onInitializeClient() {
        KeyBinding toggle = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.freecursor.toggle", InputUtil.Type.KEYSYM, GLFW.GLFW_KEY_V, "category.freecursor"));

        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            while (toggle.wasPressed()) {
                FreeCursor.enabled = !FreeCursor.enabled;
                FreeCursor.center();
                if (mc.player != null) mc.player.sendMessage(
                        Text.translatable(FreeCursor.enabled ? "freecursor.on" : "freecursor.off"), true);
            }
        });

        ClientPlayConnectionEvents.JOIN.register((h, s, mc) -> FreeCursor.center());
        WorldRenderEvents.LAST.register(ctx ->
                FreeCursor.frame(ctx.projectionMatrix(), ctx.positionMatrix()));
        HudRenderCallback.EVENT.register((ctx, counter) -> drawCursor(ctx));
    }

    private static void drawCursor(DrawContext ctx) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!FreeCursor.active() || mc.options.hudHidden || mc.currentScreen != null) return;
        int cx = (int) (FreeCursor.x * ctx.getScaledWindowWidth());
        int cy = (int) (FreeCursor.y * ctx.getScaledWindowHeight());

        float alpha = FreeCursor.cursorAlpha;
        if (alpha < 0.04f) return;
        int shadow = (int) (0xB0 * alpha) << 24;

        // на живой цели прицел краснеет и сжимается
        boolean onTarget = mc.targetedEntity instanceof LivingEntity;
        int color = (int) (255 * alpha) << 24 | (onTarget ? 0xFF3030 : 0xF0F0F0);
        int left = cx - 7, top = cy - 7;
        for (int pass = 0; pass < 2; pass++) {
            for (int row = 0; row < RETICLE.length; row++) {
                for (int col = 0; col < RETICLE[row].length(); col++) {
                    if (RETICLE[row].charAt(col) != '#') continue;
                    int px = left + col, py = top + row;
                    if (onTarget) {
                        px -= Integer.signum(px - cx);
                        py -= Integer.signum(py - cy);
                    }
                    // сначала тень, как у текста в Майнкрафте, потом сам пиксель
                    if (pass == 0) ctx.fill(px + 1, py + 1, px + 2, py + 2, shadow);
                    else ctx.fill(px, py, px + 1, py + 1, color);
                }
            }
        }

        float cooldown = mc.player.getAttackCooldownProgress(0);
        if (cooldown < 1) {
            ctx.fill(cx - 8, cy + 11, cx + 8, cy + 13, shadow);
            ctx.fill(cx - 8, cy + 11, cx - 8 + (int) (16 * cooldown), cy + 13, (int) (255 * alpha) << 24 | 0xFFFFFF);
        }
    }
}
