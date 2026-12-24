package dev.freecursor;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.render.Camera;
import net.minecraft.entity.Entity;
import net.minecraft.network.packet.c2s.play.PlayerMoveC2SPacket;
import net.minecraft.entity.projectile.ProjectileUtil;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.item.CrossbowItem;
import net.minecraft.item.ItemStack;
import net.minecraft.util.Arm;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.EntityHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.RaycastContext;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.glfw.GLFW;

public final class FreeCursor {
    public static boolean enabled = true;

    /** Положение курсора: доли экрана 0..1. */
    public static double x = 0.5, y = 0.5;

    /** Сглаженное положение для руки: -1..1, вверх = плюс. */
    public static float handX, handY;

    /** 0 — стрельба от бедра, 1 — прицеливание (плавный переход). */
    private static float adsBlend;

    /** Прозрачность курсора: 1 — виден, 0 — скрыт (прицеливание из оружия). */
    public static float cursorAlpha = 1;

    /** Виртуальный стик (-1..1) и текущая скорость камеры в градусах в секунду. */
    private static double stickX, stickY, turnVelX, turnVelY;

    private static Matrix4f inverseView;
    private static volatile Vec3d aimDir; // читается и потоком сервера
    private static long lastFrame = System.nanoTime();

    private static boolean middleWasDown;
    private static long middleSince;
    private static double middleTravel;
    public static boolean allowPick;

    private static float savedYaw, savedPitch;
    private static int aimDepth;

    public static boolean active() {
        MinecraftClient mc = MinecraftClient.getInstance();
        return enabled && mc.player != null && mc.world != null
                && !mc.options.getPerspective().isFrontView()
                && mc.getCameraEntity() == mc.player;
    }

    public static boolean middleDown() {
        long window = MinecraftClient.getInstance().getWindow().getHandle();
        return GLFW.glfwGetMouseButton(window, GLFW.GLFW_MOUSE_BUTTON_MIDDLE) == GLFW.GLFW_PRESS;
    }

    public static boolean buttonDown(int button) {
        long window = MinecraftClient.getInstance().getWindow().getHandle();
        return GLFW.glfwGetMouseButton(window, button) == GLFW.GLFW_PRESS;
    }

    /** Нажат спуск: сообщаем серверу направление ещё до выстрела. */
    public static void onTrigger() {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.currentScreen != null || !active() || !isGun(mc.player.getMainHandStack())) return;
        sendAim();
    }

    /** Оружие Point Blank (включая наборы контента). Проверка по имени класса: мод не обязателен. */
    public static boolean isGun(ItemStack stack) {
        for (Class<?> c = stack.getItem().getClass(); c != null; c = c.getSuperclass()) {
            if (c.getName().equals("com.vicmatskiv.pointblank.item.GunItem")) return true;
        }
        return false;
    }

    public static boolean holdingGun() {
        return active() && isGun(MinecraftClient.getInstance().player.getMainHandStack());
    }

    /** Направление взгляда для кода оружия, или null, если подмена не нужна. */
    public static Vec3d gunLook(Entity entity) {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        if (p == null || aimDir == null) return null;
        // В одиночной игре Point Blank считает попадания на встроенном сервере,
        // поэтому подменяем взгляд и у серверной копии нашего игрока.
        boolean self = entity == p
                || entity instanceof ServerPlayerEntity && entity.getUuid().equals(p.getUuid());
        if (!self || p.isFallFlying() || !(holdingGun() || holdingCrossbow())) return null;
        return aimDir;
    }

    /**
     * Наводит оружие на курсор, меняя проекцию слоя рук. Поза, которую Point Blank
     * выставляет при прицеливании, этому не мешает: поворачивается вся картинка оружия.
     */
    public static Matrix4f aimGun(Matrix4f projection) {
        if (!holdingGun()) return projection;
        float yaw = (float) Math.atan(handX / projection.m00());
        float pitch = (float) Math.atan(handY / projection.m11() * Math.cos(yaw));
        float hip = 1 - adsBlend;
        // от бедра вращаем вокруг плеча, в прицеле — вокруг глаза, чтобы мушка легла на курсор
        float side = MinecraftClient.getInstance().player.getMainArm() == Arm.RIGHT ? 1 : -1;
        float px = side * 0.5f * hip, py = -0.5f * hip, pz = -0.8f * hip;
        float inward = Math.max(0, -handX * side); // курсор уведён на другую от оружия сторону
        float factor = MathHelper.lerp(adsBlend, Config.GUN_AIM, 1f);
        return new Matrix4f(projection)
                .translate((handX * side > 0 ? handX * Config.HAND_SHIFT_X : 0) * hip,
                        (handY * Config.HAND_SHIFT_Y + Config.GUN_RAISE - inward * 0.2f) * hip, 0)
                .translate(px, py, pz)
                .rotateY(-yaw * factor)
                .rotateX(pitch * factor)
                .translate(-px, -py, -pz);
    }

    public static boolean holdingCrossbow() {
        if (!active()) return false;
        ClientPlayerEntity p = MinecraftClient.getInstance().player;
        return p.getMainHandStack().getItem() instanceof CrossbowItem
                || p.getOffHandStack().getItem() instanceof CrossbowItem;
    }

    public static void center() {
        x = y = 0.5;
        handX = handY = 0;
    }

    public static void moveCursor(double dx, double dy) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (mc.options.getInvertYMouse().getValue()) dy = -dy;
        x = MathHelper.clamp(x + dx * Config.CURSOR_SPEED / mc.getWindow().getWidth(), 0, 1);
        y = MathHelper.clamp(y + dy * Config.CURSOR_SPEED / mc.getWindow().getHeight(), 0, 1);
    }

    public static void addMiddleTravel(double dx, double dy) {
        middleTravel += Math.abs(dx) + Math.abs(dy);
    }

    /** Каждый кадр: матрица для луча, поворот у края, сглаживание руки. */
    public static void frame(Matrix4f projection, Matrix4f view) {
        inverseView = new Matrix4f(projection).mul(view).invert();

        long now = System.nanoTime();
        double dt = Math.min((now - lastFrame) / 1e9, 0.1);
        lastFrame = now;

        MinecraftClient mc = MinecraftClient.getInstance();
        boolean on = active();

        float k = (float) (1 - Math.exp(-Config.HAND_SMOOTH * dt));
        handX = MathHelper.lerp(k, handX, on ? (float) (x * 2 - 1) : 0);
        handY = MathHelper.lerp(k, handY, on ? (float) (1 - y * 2) : 0);

        boolean ads = on && mc.currentScreen == null && buttonDown(GLFW.GLFW_MOUSE_BUTTON_RIGHT);
        adsBlend = MathHelper.lerp(k, adsBlend, ads ? 1f : 0f);

        float fade = (float) (1 - Math.exp(-Config.CURSOR_FADE * dt));
        cursorAlpha = MathHelper.lerp(fade, cursorAlpha, ads && holdingGun() ? 0f : 1f);

        if (!on || mc.currentScreen != null || !mc.isWindowFocused()) {
            middleWasDown = false;
            stickX = stickY = turnVelX = turnVelY = 0;
            return;
        }

        boolean middle = middleDown();
        if (middle && !middleWasDown) {
            middleSince = now;
            middleTravel = 0;
        } else if (!middle && middleWasDown && middleTravel < 6 && now - middleSince < 250_000_000L) {
            // короткий клик колесиком = обычный «выбрать блок»
            allowPick = true;
            ((PickInvoker) mc).freecursor$pick();
            allowPick = false;
        }
        middleWasDown = middle;

        // курсор на месте, пока зажато колесико: камерой управляет «стик»
        double targetX, targetY;
        if (middle) {
            targetX = curve(stickX) * Config.STICK_YAW_SPEED;
            targetY = curve(stickY) * Config.STICK_PITCH_SPEED;
        } else {
            stickX = stickY = 0;
            targetX = curve(zone(x, Config.DEAD_X)) * Config.EDGE_YAW_SPEED;
            targetY = curve(zone(y, Config.DEAD_Y)) * Config.EDGE_PITCH_SPEED;
        }
        double smooth = 1 - Math.exp(-Config.TURN_SMOOTH * dt);
        turnVelX += (targetX - turnVelX) * smooth;
        turnVelY += (targetY - turnVelY) * smooth;
        if (Math.abs(turnVelX) > 0.05 || Math.abs(turnVelY) > 0.05) {
            // changeLookDirection умножает значения на 0.15
            mc.player.changeLookDirection(turnVelX * dt / 0.15, turnVelY * dt / 0.15);
        }
    }

    /** 0 в свободной зоне, плавно растёт до ±1 у края экрана. */
    private static double zone(double v, double dead) {
        double off = v - 0.5;
        return Math.signum(off) * Math.max(0, Math.abs(off) - dead) / (0.5 - dead);
    }

    /** Кривая отклика как у стика: у центра мягко, дальше быстрее. */
    private static double curve(double v) {
        return Math.signum(v) * Math.pow(Math.abs(v), 1.5);
    }

    public static void moveStick(double dx, double dy) {
        double radius = MinecraftClient.getInstance().getWindow().getWidth() * Config.STICK_RADIUS;
        stickX = MathHelper.clamp(stickX + dx / radius, -1, 1);
        stickY = MathHelper.clamp(stickY + dy / radius, -1, 1);
    }

    /** Замена ванильного прицеливания: луч идёт через курсор. */
    public static void retarget(float tickDelta) {
        MinecraftClient mc = MinecraftClient.getInstance();
        if (!active() || inverseView == null) return;
        ClientPlayerEntity player = mc.player;
        Camera camera = mc.gameRenderer.getCamera();
        if (!camera.isReady()) return;

        float ndcX = (float) (x * 2 - 1);
        float ndcY = (float) (1 - y * 2);
        Vector3f near = inverseView.transformProject(new Vector3f(ndcX, ndcY, -1));
        Vector3f far = inverseView.transformProject(new Vector3f(ndcX, ndcY, 1));
        Vec3d dir = new Vec3d(far.x - near.x, far.y - near.y, far.z - near.z).normalize();

        if (!mc.options.getPerspective().isFirstPerson()) dir = fromEyes(camera, dir, tickDelta);
        aimDir = dir;

        double blockRange = player.getBlockInteractionRange();
        double entityRange = player.getEntityInteractionRange();
        double range = Math.max(blockRange, entityRange);
        Vec3d start = player.getCameraPosVec(tickDelta);
        Vec3d end = start.add(dir.multiply(range));

        BlockHitResult block = mc.world.raycast(new RaycastContext(start, end,
                RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, player));

        double maxSq = block.getType() == HitResult.Type.MISS
                ? range * range : block.getPos().squaredDistanceTo(start);
        Box box = player.getBoundingBox().stretch(dir.multiply(range)).expand(1.0);
        EntityHitResult entity = ProjectileUtil.raycast(player, start, end, box,
                e -> !e.isSpectator() && e.canHit(), maxSq);

        mc.targetedEntity = null;
        if (entity != null && entity.getPos().squaredDistanceTo(start) <= entityRange * entityRange) {
            mc.crosshairTarget = entity;
            Entity target = entity.getEntity();
            mc.targetedEntity = target;
        } else if (entity == null && block.getType() != HitResult.Type.MISS
                && block.getPos().squaredDistanceTo(start) <= blockRange * blockRange) {
            mc.crosshairTarget = block;
        } else {
            mc.crosshairTarget = BlockHitResult.createMissed(end,
                    Direction.getFacing(dir.x, dir.y, dir.z), BlockPos.ofFloored(end));
        }
    }

    /** 3-е лицо: куда показывает курсор из камеры, и направление туда из глаз персонажа. */
    private static Vec3d fromEyes(Camera camera, Vec3d dir, float tickDelta) {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity player = mc.player;
        Vec3d eyes = player.getCameraPosVec(tickDelta);
        // начинаем чуть ближе персонажа, чтобы не цепляться за то, что у него за спиной
        Vec3d start = camera.getPos().add(dir.multiply(camera.getPos().distanceTo(eyes) * 0.9));
        Vec3d end = start.add(dir.multiply(64));
        BlockHitResult block = mc.world.raycast(new RaycastContext(start, end,
                RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, player));
        Vec3d point = block.getType() == HitResult.Type.MISS ? end : block.getPos();
        EntityHitResult entity = ProjectileUtil.raycast(player, start, point,
                new Box(start, point).expand(1.0), e -> !e.isSpectator() && e.canHit(),
                start.squaredDistanceTo(point));
        if (entity != null) point = entity.getPos();
        return point.subtract(eyes).normalize();
    }

    /** {yaw, pitch} прицела, или null, если курсор не активен. */
    public static float[] aimAngles() {
        Vec3d d = aimDir;
        if (!active() || d == null || MinecraftClient.getInstance().player.isFallFlying()) return null;
        return new float[] {
                (float) Math.toDegrees(Math.atan2(-d.x, d.z)),
                (float) -Math.toDegrees(Math.atan2(d.y, Math.hypot(d.x, d.z)))
        };
    }

    /** Временно повернуть игрока к курсору (для луков, вёдер, снежков и т.п.). */
    public static void beginAim() {
        MinecraftClient mc = MinecraftClient.getInstance();
        ClientPlayerEntity p = mc.player;
        if (aimDepth++ > 0) return;
        savedYaw = p.getYaw();
        savedPitch = p.getPitch();
        if (!active() || aimDir == null) return;
        Vec3d d = aimDir;
        float yaw = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
        float pitch = (float) -Math.toDegrees(Math.atan2(d.y, Math.hypot(d.x, d.z)));
        p.setYaw(savedYaw + MathHelper.wrapDegrees(yaw - savedYaw));
        p.setPitch(pitch);
    }

    /** Сообщить серверу поворот прямо перед выстрелом или броском. */
    public static void sendAim() {
        ClientPlayerEntity p = MinecraftClient.getInstance().player;
        if (p == null || !active()) return;
        beginAim();
        p.networkHandler.sendPacket(new PlayerMoveC2SPacket.LookAndOnGround(
                p.getYaw(), p.getPitch(), p.isOnGround()));
        endAim();
    }

    public static void endAim() {
        ClientPlayerEntity p = MinecraftClient.getInstance().player;
        if (--aimDepth > 0 || p == null) return;
        p.setYaw(savedYaw);
        p.setPitch(savedPitch);
    }

    private FreeCursor() {}
}
