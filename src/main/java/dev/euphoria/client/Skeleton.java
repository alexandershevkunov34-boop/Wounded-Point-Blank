package dev.euphoria.client;

import dev.euphoria.Report;
import dev.euphoria.Wound;
import java.util.HashMap;
import java.util.Map;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.model.ModelPart;
import net.minecraft.client.render.entity.model.BipedEntityModel;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.MathHelper;
import net.minecraft.util.math.Vec3d;

/**
 * Активный рэгдолл: тело из точек в мировых координатах. Их держат жёсткие связи,
 * тянут вниз гравитация, к цели тянут "мышцы", а блоки не дают провалиться.
 */
public final class Skeleton {
    private static final int HEAD = 0, SR = 1, SL = 2, HR = 3, HL = 4, AR = 5, AL = 6, FR = 7, FL = 8, N = 9;
    // стойка в координатах модели (пиксели)
    private static final float[][] REST = {{0,-8,0}, {-5,2,0}, {5,2,0}, {-1.9f,12,0}, {1.9f,12,0},
            {-5,12,0}, {5,12,0}, {-1.9f,24,0}, {1.9f,24,0}};
    private static final int[][] LINKS = {{SR,SL}, {HR,HL}, {SR,HR}, {SL,HL}, {SR,HL}, {SL,HR},
            {HEAD,SR}, {HEAD,SL}, {SR,AR}, {SL,AL}, {HR,FR}, {HL,FL}};

    private static final class Body {
        final Vec3d[] p = new Vec3d[N], old = new Vec3d[N], shown = new Vec3d[N], target = new Vec3d[N];
        final Vec3d[] foot = new Vec3d[2];
        boolean ready, front, owner;
        Vec3d origin;
        float yaw;
        float strength = 1, pain, pendingPush;
        int limp, zone, age;
    }
    private static final Map<Integer, Body> BODIES = new HashMap<>();

    public static boolean active(int id) { return BODIES.containsKey(id); }
    public static void clear() { BODIES.clear(); }

    public static void hit(int id, int zone, boolean front, float damage, boolean owner) {
        Body b = BODIES.computeIfAbsent(id, k -> new Body());
        boolean down = damage >= 100;
        float power = down ? 10 : Math.min(damage, 10);
        b.zone = zone;
        b.front = front;
        b.owner = owner;
        b.age = 0;
        b.pain = Math.min(1, b.pain + 0.45f + power * 0.05f);
        b.pendingPush += 0.05f + power * 0.009f;
        if (down) {
            b.strength = 0;
            b.limp = 25;
        } else {
            b.strength = Math.min(b.strength, 0.8f);
        }
    }

    // ---------- симуляция, 20 раз в секунду ----------

    public static void tickAll(ClientWorld world) {
        BODIES.entrySet().removeIf(entry -> {
            if (!(world.getEntityById(entry.getKey()) instanceof LivingEntity e)) return true;
            Body b = entry.getValue();
            return b.ready ? tick(world, e, b) : ++b.age > 100;
        });
    }

    private static boolean tick(ClientWorld world, LivingEntity e, Body b) {
        b.age++;
        boolean dead = e.deathTime > 0;
        if (b.limp > 0) b.limp--; else b.strength += (1 - b.strength) * 0.04f;
        if (dead) b.strength = 0;
        b.pain *= 0.975f;
        System.arraycopy(b.p, 0, b.shown, 0, N);

        Vec3d forward = forward(e.bodyYaw);
        if (b.pendingPush > 0) { // пуля толкает именно раненую точку
            Vec3d push = forward.multiply(b.front ? -b.pendingPush : b.pendingPush);
            int point = switch (b.zone) {
                case Wound.HEAD -> HEAD;
                case Wound.RARM -> AR;
                case Wound.LARM -> AL;
                case Wound.RLEG -> FR;
                case Wound.LLEG -> FL;
                default -> SR;
            };
            for (int i = 0; i < N; i++) {
                float share = i == point ? 1 : (i <= SL ? 0.45f : 0.15f);
                if (b.zone == Wound.TORSO && (i == SL || i == SR)) share = 1;
                b.old[i] = b.old[i].subtract(push.multiply(share));
            }
            b.pendingPush = 0;
        }

        // равновесие: центр тяжести против опоры
        Vec3d chest = mid(b.p[SR], b.p[SL]), hips = mid(b.p[HR], b.p[HL]);
        Vec3d com = mid(chest, hips);
        Vec3d velocity = com.subtract(mid(mid(b.old[SR], b.old[SL]), mid(b.old[HR], b.old[HL])));
        Vec3d support = mid(b.foot[0], b.foot[1]);
        double off = flat(com.subtract(support)).length();
        boolean standing = !dead && b.strength > 0.35f;
        if (standing && off > 0.9 && b.limp == 0 && b.strength < 0.85f) { // не успел переступить и падает
            b.strength = 0;
            b.limp = 20;
            standing = false;
        }
        if (standing) {
            // переступает туда, куда его несёт
            Vec3d capture = com.add(velocity.multiply(12));
            Vec3d side = new Vec3d(-forward.z, 0, forward.x).multiply(1.9 / 16);
            int i = b.age / 4 % 2;
            Vec3d want = new Vec3d(capture.x, ground(world, capture), capture.z).add(side.multiply(i == 0 ? -1 : 1));
            if (b.age % 4 == 0 && flat(want.subtract(b.foot[i])).length() > 0.22) b.foot[i] = want;
        }

        // цели мышц строятся вокруг самого тела, поэтому к мобу его ничего не притягивает
        Vec3d feet = mid(b.foot[0], b.foot[1]);
        Vec3d center = standing && b.strength > 0.7f ? hips.lerp(feet, 0.5) : hips;
        double floor = ground(world, hips);
        Vec3d anchor = new Vec3d(center.x, floor, center.z);
        Vec3d shoulders = flat(b.p[SR].subtract(b.p[SL]));
        float heading = shoulders.lengthSquared() < 0.01 ? b.yaw
                : (float) Math.toDegrees(Math.atan2(-shoulders.z, -shoulders.x));
        heading = b.yaw + MathHelper.wrapDegrees(heading - b.yaw);
        double turn = Math.toRadians(heading - b.yaw), cos = Math.cos(turn), sin = Math.sin(turn);
        Vec3d[] goal = new Vec3d[N];
        for (int i = 0; i < N; i++) {
            Vec3d rel = b.target[i].subtract(b.origin);
            goal[i] = anchor.add(rel.x * cos - rel.z * sin, rel.y, rel.x * sin + rel.z * cos);
        }
        if (standing && b.pain > 0.1f) {
            goal[FR] = new Vec3d(b.foot[0].x, goal[FR].y, b.foot[0].z);
            goal[FL] = new Vec3d(b.foot[1].x, goal[FL].y, b.foot[1].z);
        }

        // поведение рук: сначала спастись от падения, потом зажать рану
        float[] muscle = new float[N];
        for (int i = 0; i < N; i++) muscle[i] = b.strength * (i == AR || i == AL ? 0.12f : i >= FR ? 0.3f : 0.2f);
        double fallSpeed = velocity.length();
        boolean lying = com.y - ground(world, hips) < 0.45;
        if (!dead) {
            if (fallSpeed > 0.09 && !lying) {
                Vec3d ahead = flat(velocity).normalize().multiply(0.6);
                goal[AR] = b.p[SR].add(ahead).add(0, -0.2, 0);
                goal[AL] = b.p[SL].add(ahead).add(0, -0.2, 0);
                muscle[AR] = muscle[AL] = 0.18f;
            } else if (b.pain > 0.08f) {
                Vec3d wound = switch (b.zone) {
                    case Wound.HEAD -> b.p[HEAD].lerp(chest, 0.25);
                    case Wound.RARM -> b.p[SR].lerp(b.p[AR], 0.35);
                    case Wound.LARM -> b.p[SL].lerp(b.p[AL], 0.35);
                    case Wound.RLEG -> b.p[HR].lerp(b.p[FR], 0.3);
                    case Wound.LLEG -> b.p[HL].lerp(b.p[FL], 0.3);
                    default -> chest.lerp(hips, 0.4).add(forward.multiply(0.15));
                };
                float grip = Math.min(0.3f, b.pain * 0.4f);
                if (b.zone != Wound.RARM) { goal[AR] = wound; muscle[AR] = grip; }
                if (b.zone != Wound.LARM && b.zone != Wound.RLEG) { goal[AL] = wound; muscle[AL] = grip; }
            }
            if (lying && b.pain > 0.15f) { // корчится: дёргает ногами
                double t = (b.age + e.getId() * 7) * 0.45;
                for (int i = FR; i <= FL; i++) {
                    goal[i] = b.p[i == FR ? HR : HL].add(forward.multiply(0.45 + 0.25 * Math.sin(t + i * 2.1)))
                            .add(0, 0.25 * Math.sin(t * 0.63 + i), 0);
                    muscle[i] = 0.05f * b.pain;
                }
            }
        }
        // раненая конечность слабее
        float weak = 1 - 0.75f * b.pain;
        if (b.zone == Wound.RARM) muscle[AR] *= weak;
        if (b.zone == Wound.LARM) muscle[AL] *= weak;
        if (b.zone == Wound.RLEG) { muscle[FR] *= weak; muscle[HR] *= weak; }
        if (b.zone == Wound.LLEG) { muscle[FL] *= weak; muscle[HL] *= weak; }

        double[] length = new double[LINKS.length];
        for (int l = 0; l < LINKS.length; l++) length[l] = rest(LINKS[l][0]).distanceTo(rest(LINKS[l][1]));

        for (int sub = 0; sub < 3; sub++) {
            for (int i = 0; i < N; i++) {
                Vec3d move = b.p[i].subtract(b.old[i]).multiply(0.985);
                double fast = move.length();
                if (fast > 0.3) move = move.multiply(0.3 / fast); // чтобы не пролетать сквозь блоки
                b.old[i] = b.p[i];
                b.p[i] = b.p[i].add(move).add(0, -0.007, 0);
                Vec3d pull = goal[i].subtract(b.p[i]).multiply(muscle[i]);
                b.p[i] = b.p[i].add(pull);
                b.old[i] = b.old[i].add(pull.multiply(0.7)); // гасим, чтобы мышцы не дрожали
            }
            for (int it = 0; it < 6; it++) {
                for (int l = 0; l < LINKS.length; l++) {
                    int a = LINKS[l][0], c = LINKS[l][1];
                    Vec3d d = b.p[c].subtract(b.p[a]);
                    double len = d.length();
                    if (len < 1e-5) continue;
                    Vec3d fix = d.multiply((len - length[l]) / len * 0.5);
                    b.p[a] = b.p[a].add(fix);
                    b.p[c] = b.p[c].subtract(fix);
                }
                // голова не складывается в таз, конечности не проходят друг в друга
                apart(b, HEAD, HR, 0.6);
                apart(b, HEAD, HL, 0.6);
                apart(b, FR, FL, 0.2);
                apart(b, AR, HL, 0.25);
                apart(b, AL, HR, 0.25);
                apart(b, AR, AL, 0.15);
                for (int i = 0; i < N; i++) collide(world, b, i);
            }
        }
        Vec3d now = mid(b.p[HR], b.p[HL]);
        if (b.owner && !dead) {
            double y = ground(world, now);
            boolean down = mid(mid(b.p[SR], b.p[SL]), now).y - y < 0.45;
            if (ClientPlayNetworking.canSend(Report.ID)) {
                ClientPlayNetworking.send(new Report(e.getId(), now.x, y, now.z, heading, down));
            }
        } else if (!b.owner) {
            // чужой выстрел: тело мягко следует за положением с сервера
            Vec3d shift = flat(e.getPos().subtract(now)).multiply(0.15);
            for (int i = 0; i < N; i++) {
                b.p[i] = b.p[i].add(shift);
                b.old[i] = b.old[i].add(shift);
            }
        }
        boolean rested = !dead && b.strength > 0.97f && b.pain < 0.08f
                && b.p[HEAD].distanceTo(goal[HEAD]) < 0.2 && flat(now.subtract(e.getPos())).length() < 0.25;
        return rested || b.age > 300 || b.p[HEAD].distanceTo(e.getPos()) > 8;
    }

    private static void apart(Body b, int a, int c, double min) {
        Vec3d d = b.p[c].subtract(b.p[a]);
        double len = d.length();
        if (len >= min || len < 1e-5) return;
        Vec3d fix = d.multiply((min - len) / len * 0.5);
        b.p[a] = b.p[a].subtract(fix);
        b.p[c] = b.p[c].add(fix);
    }

    // высота пола под точкой (ищем до трёх блоков вниз)
    private static double ground(ClientWorld world, Vec3d p) {
        BlockPos start = BlockPos.ofFloored(p.x, p.y, p.z);
        for (int i = 0; i < 4; i++) {
            BlockPos pos = start.down(i);
            var shape = world.getBlockState(pos).getCollisionShape(world, pos);
            if (shape.isEmpty()) continue;
            double top = pos.getY() + shape.getBoundingBox().maxY;
            if (top <= p.y + 0.3) return top;
        }
        return p.y - 1;
    }

    // выталкивает точку из блоков по кратчайшей стороне: работает на полу, ступенях и стенах
    private static void collide(ClientWorld world, Body b, int i) {
        Vec3d p = b.p[i];
        double r = i == HEAD ? 0.2 : i >= FR ? 0.01 : 0.1;
        BlockPos pos = BlockPos.ofFloored(p.x, p.y - r, p.z);
        for (Box local : world.getBlockState(pos).getCollisionShape(world, pos).getBoundingBoxes()) {
            Box box = local.offset(pos);
            if (p.x < box.minX || p.x > box.maxX || p.z < box.minZ || p.z > box.maxZ
                    || p.y - r >= box.maxY || p.y < box.minY) continue;
            double up = box.maxY - (p.y - r);
            double west = p.x - box.minX, east = box.maxX - p.x, north = p.z - box.minZ, south = box.maxZ - p.z;
            double side = Math.min(Math.min(west, east), Math.min(north, south));
            if (up <= 0.55 || up < side) {
                b.p[i] = new Vec3d(p.x, box.maxY + r, p.z);
                Vec3d old = b.old[i]; // трение о поверхность
                b.old[i] = new Vec3d(MathHelper.lerp(0.35, old.x, p.x), Math.max(old.y, box.maxY + r),
                        MathHelper.lerp(0.35, old.z, p.z));
            } else if (side == west) b.p[i] = new Vec3d(box.minX - 0.001, p.y, p.z);
            else if (side == east) b.p[i] = new Vec3d(box.maxX + 0.001, p.y, p.z);
            else if (side == north) b.p[i] = new Vec3d(p.x, p.y, box.minZ - 0.001);
            else b.p[i] = new Vec3d(p.x, p.y, box.maxZ + 0.001);
            p = b.p[i];
        }
    }

    // ---------- перенос точек на модель ----------

    public static void pose(BipedEntityModel<?> m, LivingEntity e, float tickDelta) {
        Body b = BODIES.computeIfAbsent(e.getId(), k -> new Body());
        float yaw = MathHelper.lerpAngleDegrees(tickDelta, e.prevBodyYaw, e.bodyYaw);
        Vec3d origin = e.getLerpedPos(tickDelta);
        Vec3d f = forward(yaw), r = new Vec3d(-f.z, 0, f.x);

        b.origin = origin;
        b.yaw = yaw;
        // цели берём из собственной анимации моба
        float[][] pose = new float[N][];
        for (int i = 0; i < N; i++) pose[i] = REST[i].clone();
        limb(pose, AR, SR, m.rightArm, 10);
        limb(pose, AL, SL, m.leftArm, 10);
        limb(pose, FR, HR, m.rightLeg, 12);
        limb(pose, FL, HL, m.leftLeg, 12);
        for (int i = 0; i < N; i++) {
            b.target[i] = origin.add(r.multiply(-pose[i][0] / 16.0)).add(f.multiply(-pose[i][2] / 16.0))
                    .add(0, 1.501 - pose[i][1] / 16.0, 0);
        }
        if (!b.ready) {
            for (int i = 0; i < N; i++) b.p[i] = b.old[i] = b.shown[i] = b.target[i];
            b.foot[0] = b.target[FR];
            b.foot[1] = b.target[FL];
            b.ready = true;
        }

        Vec3d[] v = new Vec3d[N]; // точки в координатах модели
        for (int i = 0; i < N; i++) {
            Vec3d d = b.shown[i].lerp(b.p[i], tickDelta).subtract(origin);
            v[i] = new Vec3d(-d.dotProduct(r) * 16, (1.501 - d.y) * 16, -d.dotProduct(f) * 16);
        }
        Vec3d chest = mid(v[SR], v[SL]), hips = mid(v[HR], v[HL]);
        Vec3d down = hips.subtract(chest).normalize();
        Vec3d across = v[SL].subtract(v[SR]);
        across = across.subtract(down.multiply(across.dotProduct(down))).normalize();
        Vec3d neck = chest.subtract(down.multiply(2));

        Poses.save(m.head, m.hat, m.body, m.rightArm, m.leftArm, m.rightLeg, m.leftLeg);
        orient(m.body, neck, across, down);
        Vec3d headDown = neck.subtract(v[HEAD]).normalize();
        orient(m.head, neck, across.subtract(headDown.multiply(across.dotProduct(headDown))).normalize(), headDown);
        m.hat.copyTransform(m.head);
        point(m.rightArm, v[SR], v[AR]);
        point(m.leftArm, v[SL], v[AL]);
        point(m.rightLeg, v[HR], v[FR]);
        point(m.leftLeg, v[HL], v[FL]);
    }

    private static void limb(float[][] pose, int end, int joint, ModelPart part, float length) {
        float cp = MathHelper.cos(part.pitch);
        pose[end][0] = pose[joint][0] - MathHelper.sin(part.roll) * cp * length;
        pose[end][1] = pose[joint][1] + MathHelper.cos(part.roll) * cp * length;
        pose[end][2] = pose[joint][2] + MathHelper.sin(part.pitch) * length;
    }

    private static void orient(ModelPart part, Vec3d pivot, Vec3d x, Vec3d y) {
        Vec3d z = x.crossProduct(y);
        part.setPivot((float) pivot.x, (float) pivot.y, (float) pivot.z);
        part.setAngles((float) Math.atan2(y.z, z.z), (float) Math.asin(MathHelper.clamp(-x.z, -1, 1)),
                (float) Math.atan2(x.y, x.x));
    }

    private static void point(ModelPart part, Vec3d from, Vec3d to) {
        Vec3d d = to.subtract(from).normalize();
        part.setPivot((float) from.x, (float) from.y, (float) from.z);
        part.setAngles((float) Math.asin(MathHelper.clamp(d.z, -1, 1)), 0, (float) Math.atan2(-d.x, d.y));
    }

    private static Vec3d rest(int i) { return new Vec3d(REST[i][0] / 16.0, -REST[i][1] / 16.0, REST[i][2] / 16.0); }
    private static Vec3d mid(Vec3d a, Vec3d b) { return a.add(b).multiply(0.5); }
    private static Vec3d flat(Vec3d v) { return new Vec3d(v.x, 0, v.z); }
    private static Vec3d forward(float yaw) {
        double a = Math.toRadians(yaw);
        return new Vec3d(-Math.sin(a), 0, Math.cos(a));
    }
}
