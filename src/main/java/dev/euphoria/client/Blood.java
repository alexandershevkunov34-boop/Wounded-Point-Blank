package dev.euphoria.client;

import dev.euphoria.Wound;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.minecraft.client.render.Camera;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.WorldRenderer;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Своя кровь без частиц Minecraft: капли и струи летят по баллистике, разбиваются о блоки
 * в брызги, артерия бьёт толчками, а лёжа моб истекает в лужу.
 */
public final class Blood {
    private static Identifier tex(String name) { return Identifier.of("pb_euphoria", "textures/blood/" + name + ".png"); }
    private static final Identifier DROP = tex("drop"), MIST = tex("mist"), STREAK = tex("streak");
    private static final Identifier[] SPLAT = {tex("splat0"), tex("splat1"), tex("splat2")};

    private static final class Drop {
        double x, y, z, vx, vy, vz, px, py, pz;
        float size;
        int age, life;
        boolean mist;
    }
    private static final class Splat {
        double x, y, z;
        int axis, sign, variant, age;
        float size, rot;
    }
    private static final class Source {
        int entity, zone, age;
        boolean artery;
        Vec3d out; // куда ушла пуля
        Splat pool;
    }
    private static final List<Drop> DROPS = new ArrayList<>();
    private static final List<Splat> SPLATS = new ArrayList<>();
    private static final List<Source> SOURCES = new ArrayList<>();

    public static void clear() { DROPS.clear(); SPLATS.clear(); SOURCES.clear(); }

    /** Новое ранение. Возвращает true, если задета артерия. */
    public static boolean hit(ClientWorld world, int entity, int zone, boolean front, float damage, boolean artery, Vec3d shot) {
        var random = ThreadLocalRandom.current();
        Source s = new Source();
        s.entity = entity;
        s.zone = zone;
        s.out = shot;
        s.artery = artery; // решает сервер по месту попадания
        SOURCES.add(s);
        if (SOURCES.size() > 40) SOURCES.remove(0);
        if (world.getEntityById(entity) instanceof LivingEntity e) {
            Vec3d at = place(e, zone), out = shot;
            spray(at, out, 16, 0.04, 0.3, 0.12, 0.012f, 0.025f, 14, true);  // кровавый туман
            spray(at, out, 9, 0.2, 0.55, 0.1, 0.022f, 0.05f, 45, false);     // тяжёлые брызги
            spray(at, out.multiply(-1), 5, 0.05, 0.2, 0.1, 0.012f, 0.025f, 14, true); // входное отверстие
        }
        return s.artery;
    }

    private static void spray(Vec3d at, Vec3d dir, int count, double min, double max, double spread,
                              float sizeMin, float sizeMax, int life, boolean mist) {
        var r = ThreadLocalRandom.current();
        for (int i = 0; i < count; i++) {
            Drop d = new Drop();
            double speed = min + r.nextDouble() * (max - min);
            d.x = d.px = at.x;
            d.y = d.py = at.y;
            d.z = d.pz = at.z;
            d.vx = dir.x * speed + (r.nextDouble() - 0.5) * spread;
            d.vy = dir.y * speed + (r.nextDouble() - 0.3) * spread;
            d.vz = dir.z * speed + (r.nextDouble() - 0.5) * spread;
            d.size = sizeMin + r.nextFloat() * (sizeMax - sizeMin);
            d.life = life + r.nextInt(8);
            d.mist = mist;
            DROPS.add(d);
        }
        while (DROPS.size() > 500) DROPS.remove(0);
    }

    public static void tick(ClientWorld world) {
        var random = ThreadLocalRandom.current();
        SOURCES.removeIf(s -> {
            if (!(world.getEntityById(s.entity) instanceof LivingEntity e) || ++s.age > (s.artery ? 170 : 280)) return true;
            Vec3d at = place(e, s.zone), out = s.out;
            float left = 1 - s.age / (s.artery ? 170f : 280f); // давление падает
            if (s.artery) {
                int beat = s.age % 14; // толчок в такт сердцу
                if (beat < 4) {
                    Vec3d jet = new Vec3d(out.x * 0.7, 0.45, out.z * 0.7);
                    spray(at, jet, 3, 0.18 + 0.2 * left, 0.26 + 0.26 * left, 0.025, 0.03f, 0.045f, 50, false);
                    spray(at, jet, 1, 0.1, 0.2, 0.06, 0.012f, 0.02f, 12, true);
                }
            } else if (random.nextFloat() < 0.32f * left) {
                spray(at, Vec3d.ZERO, 1, 0, 0, 0.012, 0.018f, 0.03f, 60, false); // капает
            }
            if (s.zone == Wound.TORSO && s.age % 70 > 62 && s.age < 220) { // кашляет кровью
                spray(place(e, Wound.HEAD), facing(e), 1, 0.05, 0.12, 0.05, 0.012f, 0.022f, 14, true);
                if (s.age % 4 == 0) spray(place(e, Wound.HEAD), facing(e), 1, 0.06, 0.1, 0.03, 0.015f, 0.025f, 30, false);
            }
            if (Skeleton.isLying(s.entity) && left > 0.05f) { // лёжа истекает кровью в лужу
                Vec3d floor = new Vec3d(at.x, Skeleton.floorY(world, at), at.z);
                if (s.pool == null) {
                    Splat p = new Splat();
                    p.x = floor.x; p.y = floor.y + 0.006; p.z = floor.z;
                    p.axis = 0; p.sign = 1; p.size = 0.25f; p.variant = random.nextInt(3);
                    p.rot = random.nextFloat() * 6.28f;
                    s.pool = p;
                    SPLATS.add(p);
                } else {
                    s.pool.size = Math.min(s.artery ? 1.1f : 0.8f, s.pool.size + (s.artery ? 0.012f : 0.005f) * left);
                    s.pool.age = Math.min(s.pool.age, 300);
                }
            }
            return false;
        });
        for (Splat s : SPLATS) s.age++;
        SPLATS.removeIf(s -> s.age > 2400);
        while (SPLATS.size() > 350) SPLATS.remove(0);
        step(world);
    }

    private static void step(ClientWorld world) {
        DROPS.removeIf(d -> {
            if (++d.age > d.life) return true;
            d.px = d.x; d.py = d.y; d.pz = d.z;
            d.vy -= d.mist ? 0.012 : 0.045;
            double drag = d.mist ? 0.93 : 0.985;
            d.vx *= drag;
            d.vz *= drag;
            for (int i = 1; i <= 3; i++) {
                double t = i / 3.0;
                double sx = d.px + d.vx * t, sy = d.py + d.vy * t, sz = d.pz + d.vz * t;
                if (Skeleton.solid(world, new Vec3d(sx, sy, sz))) {
                    if (!d.mist && d.size > 0.012f) land(world, d, sx, sy, sz, t);
                    return true;
                }
            }
            d.x += d.vx;
            d.y += d.vy;
            d.z += d.vz;
            return false;
        });
    }

    // капля разбилась о поверхность: пятно по полу или стене
    private static void land(ClientWorld world, Drop d, double sx, double sy, double sz, double t) {
        var r = ThreadLocalRandom.current();
        double before = Math.max(0, t - 1 / 3.0);
        double ox = d.px + d.vx * before, oy = d.py + d.vy * before, oz = d.pz + d.vz * before;
        Splat s = new Splat();
        double speed = Math.sqrt(d.vx * d.vx + d.vy * d.vy + d.vz * d.vz);
        s.size = (float) Math.min(0.75, Math.max(0.12, d.size * (4.5 + r.nextDouble() * 3) * (0.8 + speed * 2.5)));
        s.variant = r.nextInt(3);
        s.rot = r.nextFloat() * 6.28f;
        BlockPos pos = BlockPos.ofFloored(sx, sy, sz);
        if (Skeleton.solid(world, new Vec3d(sx, oy, oz))) {
            s.axis = 1;
            s.sign = d.vx > 0 ? -1 : 1;
            s.x = d.vx > 0 ? pos.getX() - 0.004 : pos.getX() + 1.004;
            s.y = sy;
            s.z = sz;
        } else if (Skeleton.solid(world, new Vec3d(ox, oy, sz))) {
            s.axis = 2;
            s.sign = d.vz > 0 ? -1 : 1;
            s.z = d.vz > 0 ? pos.getZ() - 0.004 : pos.getZ() + 1.004;
            s.x = sx;
            s.y = sy;
        } else {
            if (d.vy > 0) return;
            s.axis = 0;
            s.sign = 1;
            s.x = sx;
            s.z = sz;
            s.y = pos.getY() + world.getBlockState(pos).getCollisionShape(world, pos).getMax(Direction.Axis.Y) + 0.004;
        }
        SPLATS.add(s);
    }

    // ---------- отрисовка ----------

    public static void render(WorldRenderContext ctx) {
        var consumers = ctx.consumers();
        ClientWorld world = ctx.world();
        MatrixStack stack = ctx.matrixStack();
        if (consumers == null || world == null || stack == null || (DROPS.isEmpty() && SPLATS.isEmpty())) return;
        Camera camera = ctx.camera();
        Vec3d cam = camera.getPos();
        float dt = ctx.tickCounter().getTickDelta(false);
        var e = stack.peek();
        Quaternionf rotation = camera.getRotation();
        Vector3f right = new Vector3f(1, 0, 0).rotate(rotation), up = new Vector3f(0, 1, 0).rotate(rotation);

        for (int variant = 0; variant < 3; variant++) {
            VertexConsumer c = null;
            for (Splat s : SPLATS) {
                if (s.variant != variant) continue;
                if (c == null) c = consumers.getBuffer(RenderLayer.getEntityTranslucent(SPLAT[variant]));
                splat(c, e, cam, world, s);
            }
        }
        VertexConsumer streaks = consumers.getBuffer(RenderLayer.getEntityTranslucent(STREAK));
        for (Drop d : DROPS) if (!d.mist && speed(d) > 0.05) streak(streaks, e, cam, world, d, dt);
        VertexConsumer drops = consumers.getBuffer(RenderLayer.getEntityTranslucent(DROP));
        for (Drop d : DROPS) if (!d.mist && speed(d) <= 0.05) billboard(drops, e, cam, world, d, dt, right, up, 1f);
        VertexConsumer mist = consumers.getBuffer(RenderLayer.getEntityTranslucent(MIST));
        for (Drop d : DROPS) if (d.mist) billboard(mist, e, cam, world, d, dt, right, up, 1 - (d.age + dt) / d.life);
    }

    private static double speed(Drop d) { return Math.sqrt(d.vx * d.vx + d.vy * d.vy + d.vz * d.vz); }

    private static void splat(VertexConsumer c, MatrixStack.Entry e, Vec3d cam, ClientWorld world, Splat s) {
        double cos = Math.cos(s.rot), sin = Math.sin(s.rot), h = s.size / 2.0;
        double[] u, w, n;
        if (s.axis == 0) { u = new double[] {cos, 0, sin}; w = new double[] {-sin, 0, cos}; n = new double[] {0, s.sign, 0}; }
        else if (s.axis == 1) { u = new double[] {0, cos, sin}; w = new double[] {0, -sin, cos}; n = new double[] {s.sign, 0, 0}; }
        else { u = new double[] {cos, sin, 0}; w = new double[] {-sin, cos, 0}; n = new double[] {0, 0, s.sign}; }
        // кровь темнеет и подсыхает, потом бледнеет
        float dry = Math.min(1, s.age / 900f), fade = s.age > 2000 ? 1 - (s.age - 2000) / 400f : 1;
        int red = (int) (255 - 120 * dry), green = red, alpha = (int) (250 * fade);
        int light = WorldRenderer.getLightmapCoordinates(world,
                BlockPos.ofFloored(s.x + n[0] * 0.3, s.y + n[1] * 0.3, s.z + n[2] * 0.3));
        double[][] corner = {{-1, -1, 0, 0}, {1, -1, 1, 0}, {1, 1, 1, 1}, {-1, 1, 0, 1}};
        for (double[] k : corner) {
            vertex(c, e, cam, s.x + (u[0] * k[0] + w[0] * k[1]) * h, s.y + (u[1] * k[0] + w[1] * k[1]) * h,
                    s.z + (u[2] * k[0] + w[2] * k[1]) * h, (float) k[2], (float) k[3], red, green, green, alpha, light, n);
        }
    }

    // вытянутая вдоль скорости капля: на лету выглядит гладкой струйкой
    private static void streak(VertexConsumer c, MatrixStack.Entry e, Vec3d cam, ClientWorld world, Drop d, float dt) {
        double x = d.x + d.vx * dt, y = d.y + d.vy * dt, z = d.z + d.vz * dt;
        double speed = speed(d);
        double[] dir = {d.vx / speed, d.vy / speed, d.vz / speed};
        double length = Math.min(0.5, Math.max(0.08, speed * 2.0));
        double[] view = {x - cam.x, y - cam.y, z - cam.z};
        double vl = Math.sqrt(view[0] * view[0] + view[1] * view[1] + view[2] * view[2]);
        double sx = dir[1] * view[2] - dir[2] * view[1], sy = dir[2] * view[0] - dir[0] * view[2],
                sz = dir[0] * view[1] - dir[1] * view[0];
        double sl = Math.sqrt(sx * sx + sy * sy + sz * sz);
        if (sl < 1e-6 || vl < 1e-6) return;
        double half = d.size * 0.5 / sl;
        sx *= half; sy *= half; sz *= half;
        double tx = x - dir[0] * length, ty = y - dir[1] * length, tz = z - dir[2] * length;
        int light = WorldRenderer.getLightmapCoordinates(world, BlockPos.ofFloored(x, y, z));
        double[] n = {0, 1, 0};
        vertex(c, e, cam, x - sx, y - sy, z - sz, 0, 0, 255, 255, 255, 240, light, n);
        vertex(c, e, cam, x + sx, y + sy, z + sz, 1, 0, 255, 255, 255, 240, light, n);
        vertex(c, e, cam, tx + sx, ty + sy, tz + sz, 1, 1, 255, 255, 255, 240, light, n);
        vertex(c, e, cam, tx - sx, ty - sy, tz - sz, 0, 1, 255, 255, 255, 240, light, n);
    }

    private static void billboard(VertexConsumer c, MatrixStack.Entry e, Vec3d cam, ClientWorld world, Drop d,
                                  float dt, Vector3f right, Vector3f up, float alpha) {
        double x = d.x + d.vx * dt, y = d.y + d.vy * dt, z = d.z + d.vz * dt;
        double h = d.size * (d.mist ? 1.8 + (d.age + dt) / d.life * 2.0 : 0.7);
        int light = WorldRenderer.getLightmapCoordinates(world, BlockPos.ofFloored(x, y, z));
        int a = (int) (240 * Math.max(0, alpha)), red = 255;
        double[] n = {0, 1, 0};
        double[][] corner = {{-1, -1, 0, 1}, {1, -1, 1, 1}, {1, 1, 1, 0}, {-1, 1, 0, 0}};
        for (double[] k : corner) {
            vertex(c, e, cam, x + (right.x * k[0] + up.x * k[1]) * h, y + (right.y * k[0] + up.y * k[1]) * h,
                    z + (right.z * k[0] + up.z * k[1]) * h, (float) k[2], (float) k[3], red, 255, 255, a, light, n);
        }
    }

    private static void vertex(VertexConsumer c, MatrixStack.Entry e, Vec3d cam, double x, double y, double z,
                               float u, float v, int r, int g, int b, int a, int light, double[] n) {
        c.vertex(e, (float) (x - cam.x), (float) (y - cam.y), (float) (z - cam.z)).color(r, g, b, a).texture(u, v)
                .overlay(OverlayTexture.DEFAULT_UV).light(light).normal(e, (float) n[0], (float) n[1], (float) n[2]);
    }

    private static Vec3d facing(LivingEntity e) {
        double yaw = Math.toRadians(e.bodyYaw);
        return new Vec3d(-Math.sin(yaw), 0, Math.cos(yaw));
    }

    // где сейчас рана: по скелету, а без него — по стойке моба
    private static Vec3d place(LivingEntity e, int zone) {
        Vec3d body = Skeleton.woundPoint(e.getId(), zone);
        if (body != null) return body;
        double h = zone == Wound.HEAD ? 0.85 : zone >= Wound.RLEG ? 0.25 : 0.6;
        return e.getPos().add(0, e.getHeight() * h, 0).add(facing(e).multiply(0.15));
    }
}
