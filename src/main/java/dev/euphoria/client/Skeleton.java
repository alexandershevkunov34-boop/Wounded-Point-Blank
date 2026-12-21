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
        int limp, zone, age, retreat, stepWait;
        int fade; // плавный переход обратно к обычной анимации
        int ground = -1; // сколько тиков прошло с падения, -1 — на ногах
        boolean crawler;
        float burst; // сколько пуль поймано за последнее время
    }
    private static final Map<Integer, Body> BODIES = new HashMap<>();

    public static boolean active(int id) { return BODIES.containsKey(id); }
    public static void clear() { BODIES.clear(); WOUNDED.clear(); }

    // после подъёма моб ещё какое-то время ведёт себя как раненый: {зона, до какого возраста}
    private static final Map<Integer, int[]> WOUNDED = new HashMap<>();

    public static void wounded(BipedEntityModel<?> m, LivingEntity e) {
        int[] state = WOUNDED.get(e.getId());
        if (state == null) return;
        if (e.age > state[1]) { WOUNDED.remove(e.getId()); return; }
        float w = Math.min(1, (state[1] - e.age) / 60f);
        Poses.save(m.head, m.hat, m.body, m.rightArm, m.leftArm, m.rightLeg, m.leftLeg);
        switch (state[0]) {
            case Wound.RARM -> Poses.aim(m.leftArm, -5, 6, -2, w);
            case Wound.LARM -> Poses.aim(m.rightArm, 5, 6, -2, w);
            case Wound.RLEG -> { m.rightLeg.pitch *= 1 - 0.7f * w; m.rightLeg.roll += 0.12f * w; Poses.aim(m.rightArm, -2, 12, -2, w); }
            case Wound.LLEG -> { m.leftLeg.pitch *= 1 - 0.7f * w; m.leftLeg.roll -= 0.12f * w; Poses.aim(m.leftArm, 2, 12, -2, w); }
            case Wound.HEAD -> Poses.aim(m.rightArm, -2, -3, -4, w);
            default -> Poses.aim(m.leftArm, 1, 8, -3, w);
        }
        m.head.pitch += 0.3f * w;
        m.hat.copyTransform(m.head);
    }

    public static void hit(int id, int zone, boolean front, float damage, boolean owner) {
        Body b = BODIES.computeIfAbsent(id, k -> new Body());
        boolean down = damage >= 100;
        float power = down ? 10 : Math.min(damage, 10);
        b.zone = zone;
        b.front = front;
        b.owner = owner;
        b.age = 0;
        b.fade = 0;
        b.pain = Math.min(1, b.pain + 0.45f + power * 0.05f);
        b.pendingPush += 0.03f + power * 0.005f;
        if (b.ground > 10) { // попали в лежащего или встающего: снова прижимает к земле
            b.ground = 10;
            b.strength = 0;
        }
        b.burst += 1;
        if (b.burst >= 2) b.retreat = 16; // пошёл назад под очередью
        if (down) {
            b.strength = 0;
            b.ground = 0;
            b.crawler = zone >= Wound.RLEG;
        } else {
            b.strength = Math.min(b.strength, 0.8f);
        }
        if (b.burst >= 5) { // слишком много попаданий: ноги не держат
            b.strength = 0;
            b.ground = 0;
            b.crawler = true;
            b.retreat = 0;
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
        if (b.fade > 0) return ++b.fade > 20;
        b.age++;
        boolean dead = e.deathTime > 0;
        int riseAt = b.crawler ? 130 : 60; // сначала лежит (и ползёт), потом медленно встаёт
        if (b.ground >= 0) {
            b.ground++;
            b.strength = Poses.ease(riseAt, riseAt + 80, b.ground);
            if (b.ground >= riseAt + 80) b.ground = -1;
        } else {
            b.strength += (1 - b.strength) * 0.04f;
        }
        if (dead) b.strength = 0;
        b.pain *= 0.975f;
        b.burst = Math.max(0, b.burst - 0.04f);
        if (b.retreat > 0) b.retreat--;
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
        boolean standing = !dead && b.ground < 0 && b.strength > 0.35f;
        if (standing && off > 0.9 && b.strength < 0.85f) { // не успел переступить и падает
            b.strength = 0;
            b.ground = 0;
            b.crawler = false;
            standing = false;
        }
        Vec3d sideways = flat(b.p[HR].subtract(b.p[HL]));
        sideways = sideways.lengthSquared() < 0.001 ? new Vec3d(-forward.z, 0, forward.x) : sideways.normalize();
        Vec3d retreat = forward.multiply((b.front ? -1 : 1) * 0.3 * b.retreat / 16.0);
        if (b.stepWait > 0) b.stepWait--;
        if (standing && b.stepWait == 0) {
            Vec3d capture = com.add(velocity.multiply(10)).add(retreat);
            capture = new Vec3d(capture.x, ground(world, capture), capture.z);
            Vec3d wantRight = capture.add(sideways.multiply(0.16)), wantLeft = capture.subtract(sideways.multiply(0.16));
            double farRight = flat(wantRight.subtract(b.foot[0])).length();
            double farLeft = flat(wantLeft.subtract(b.foot[1])).length();
            if (Math.max(farRight, farLeft) > 0.18) {
                if (farRight >= farLeft) b.foot[0] = wantRight; else b.foot[1] = wantLeft;
                b.stepWait = b.retreat > 0 ? 3 : 4;
            }
        }

        // цели мышц строятся вокруг самого тела, поэтому к мобу его ничего не притягивает
        Vec3d feet = mid(b.foot[0], b.foot[1]);
        Vec3d center = standing && b.strength > 0.7f ? hips.lerp(feet, 0.5) : hips;
        double floor = ground(world, hips);
        Vec3d anchor = new Vec3d(center.x, floor, center.z);
        if (standing) anchor = anchor.add(retreat);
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
        if (b.ground >= 0) { // встаёт плавно из лежачего положения, стопы держит под тазом
            for (int i = 0; i < N; i++) {
                goal[i] = new Vec3d(goal[i].x, floor + (goal[i].y - floor) * b.strength, goal[i].z);
            }
            b.foot[0] = new Vec3d(hips.x, floor, hips.z).add(sideways.multiply(0.14));
            b.foot[1] = new Vec3d(hips.x, floor, hips.z).subtract(sideways.multiply(0.14));
        }
        if (standing) {
            for (int i = 0; i < 2; i++) {
                int point = i == 0 ? FR : FL;
                double lift = flat(b.foot[i].subtract(b.p[point])).length() > 0.12 ? 0.18 : 0;
                goal[point] = new Vec3d(b.foot[i].x, b.foot[i].y + lift, b.foot[i].z);
            }
        }

        // поведение рук: сначала спастись от падения, потом зажать рану
        float[] muscle = new float[N];
        for (int i = 0; i < N; i++) muscle[i] = b.strength * (i == AR || i == AL ? 0.12f : i >= FR ? 0.3f : 0.2f);
        double fallSpeed = velocity.length();
        boolean lying = com.y - ground(world, hips) < 0.45;
        if (!dead) {
            if (lying && b.burst >= 2) { // добивают лежачего: закрывает голову и поджимает ноги
                goal[AR] = b.p[HEAD].add(sideways.multiply(0.15));
                goal[AL] = b.p[HEAD].subtract(sideways.multiply(0.15));
                muscle[AR] = muscle[AL] = 0.2f;
                goal[FR] = b.p[HR].lerp(chest, 0.4);
                goal[FL] = b.p[HL].lerp(chest, 0.4);
                muscle[FR] = muscle[FL] = 0.08f;
            } else if (!lying && b.burst >= 2) { // пятится и размахивает руками
                double swing = b.age * 0.9;
                goal[AR] = b.p[SR].add(sideways.multiply(0.45)).add(forward.multiply(0.3 * Math.sin(swing)))
                        .add(0, 0.25 * Math.cos(swing), 0);
                goal[AL] = b.p[SL].subtract(sideways.multiply(0.45)).add(forward.multiply(0.3 * Math.sin(swing + 2)))
                        .add(0, 0.25 * Math.cos(swing + 2), 0);
                muscle[AR] = muscle[AL] = 0.14f;
            } else if (fallSpeed > 0.09 && !lying) {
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
            if (lying && b.burst < 2 && b.pain > 0.8f && b.ground < 40) { // корчится: дёргает ногами
                double t = (b.age + e.getId() * 7) * 0.12;
                for (int i = FR; i <= FL; i++) {
                    goal[i] = b.p[i == FR ? HR : HL].add(forward.multiply(0.45 + 0.25 * Math.sin(t + i * 2.1)))
                            .add(0, 0.25 * Math.sin(t * 0.63 + i), 0);
                    muscle[i] = 0.015f;
                }
            }
        }
        if (!dead && lying && b.burst < 2) {
            double breath = Math.sin((b.age + e.getId()) * 0.22);
            goal[SR] = b.p[SR].add(0, 0.05 * breath, 0);
            goal[SL] = b.p[SL].add(0, 0.05 * breath, 0);
            muscle[SR] = muscle[SL] = 0.03f;
            goal[HEAD] = b.p[HEAD].add(sideways.multiply(0.15 * Math.sin(b.age * 0.05))).add(0, 0.04 * b.pain, 0);
            muscle[HEAD] = 0.02f;
        }

        // ползёт: руки по очереди тянутся вперёд и подтягивают тело
        boolean crawling = !dead && b.crawler && b.ground >= 40 && b.ground < riseAt && b.burst < 2;
        Vec3d crawl = flat(chest.subtract(hips));
        crawl = crawl.lengthSquared() < 0.001 ? forward : crawl.normalize();
        double pulling = 0;
        if (crawling) {
            for (int i = 0; i < 2; i++) {
                double phase = ((b.ground + i * 20) % 40) / 40.0;
                int hand = i == 0 ? AR : AL, shoulder = i == 0 ? SR : SL;
                boolean reaching = phase < 0.5; // вынос руки по воздуху, потом упор и тяга
                double ahead = reaching ? -0.1 + 1.4 * phase : 0.6 - 1.4 * (phase - 0.5);
                Vec3d to = b.p[shoulder].add(crawl.multiply(ahead));
                goal[hand] = new Vec3d(to.x, floor + (reaching ? 0.25 : 0.03), to.z);
                muscle[hand] = 0.14f;
                if (!reaching) pulling = 0.004;
            }
            muscle[HR] = muscle[HL] = muscle[FR] = muscle[FL] = 0;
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
                if (b.ground >= 0) move = move.multiply(0.92); // лежащее тело быстро успокаивается
                if (move.y > 0.02) move = new Vec3d(move.x, 0.02, move.z); // без подскоков
                double fast = move.length();
                if (fast > 0.3) move = move.multiply(0.3 / fast); // чтобы не пролетать сквозь блоки
                b.old[i] = b.p[i];
                b.p[i] = b.p[i].add(move).add(0, -0.007, 0);
                Vec3d pull = goal[i].subtract(b.p[i]).multiply(muscle[i]);
                b.p[i] = b.p[i].add(pull);
                b.old[i] = b.old[i].add(pull.multiply(0.7)); // гасим, чтобы мышцы не дрожали
                if (pulling > 0 && i <= HL) {
                    Vec3d shift = crawl.multiply(pulling);
                    b.p[i] = b.p[i].add(shift);
                    b.old[i] = b.old[i].add(shift);
                }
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
                keepSide(b, FR, 1);
                keepSide(b, FL, -1);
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
        double gap = flat(now.subtract(e.getPos())).length();
        if (b.owner && !dead && gap > 1.2) { // моб упёрся в стену: тело не уходит дальше него
            Vec3d shift = flat(e.getPos().subtract(now)).multiply(0.1);
            for (int i = 0; i < N; i++) {
                b.p[i] = b.p[i].add(shift);
                b.old[i] = b.old[i].add(shift);
            }
        }
        boolean done = !dead && b.ground < 0 && b.strength > 0.97f && b.age > 60 && gap < 0.35;
        if (done || (!dead && b.age > 600)) {
            b.fade = 1;
            System.arraycopy(b.p, 0, b.shown, 0, N);
            WOUNDED.put(e.getId(), new int[] {b.zone, e.age + 300});
        }
        return gap > 12;
    }

    // стопа не может перейти на чужую сторону от таза
    private static void keepSide(Body b, int foot, int sign) {
        Vec3d across = flat(b.p[HR].subtract(b.p[HL]));
        if (across.lengthSquared() < 0.001) return;
        across = across.normalize().multiply(sign);
        double offset = b.p[foot].subtract(mid(b.p[HR], b.p[HL])).dotProduct(across);
        if (offset < 0.12) {
            Vec3d fix = across.multiply(0.12 - offset);
            b.p[foot] = b.p[foot].add(fix);
            b.old[foot] = b.old[foot].add(fix);
        }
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
        ModelPart[] parts = {m.head, m.body, m.rightArm, m.leftArm, m.rightLeg, m.leftLeg};
        float[][] animated = new float[parts.length][];
        for (int i = 0; i < parts.length; i++) animated[i] = state(parts[i]);
        orient(m.body, neck, across, down);
        Vec3d headDown = neck.subtract(v[HEAD]).normalize();
        orient(m.head, neck, across.subtract(headDown.multiply(across.dotProduct(headDown))).normalize(), headDown);
        m.hat.copyTransform(m.head);
        point(m.rightArm, v[SR], v[AR]);
        point(m.leftArm, v[SL], v[AL]);
        point(m.rightLeg, v[HR], v[FR]);
        point(m.leftLeg, v[HL], v[FL]);
        if (b.fade > 0) { // перетекаем из позы тела в анимацию моба
            float w = Poses.ease(0, 20, b.fade - 1 + tickDelta);
            for (int i = 0; i < parts.length; i++) {
                float[] now = state(parts[i]), to = animated[i];
                for (int j = 0; j < 6; j++) {
                    float diff = to[j] - now[j];
                    if (j >= 3) diff = (float) Math.atan2(Math.sin(diff), Math.cos(diff));
                    now[j] += diff * w;
                }
                parts[i].setPivot(now[0], now[1], now[2]);
                parts[i].setAngles(now[3], now[4], now[5]);
            }
            m.hat.copyTransform(m.head);
        }
    }

    private static void limb(float[][] pose, int end, int joint, ModelPart part, float length) {
        float cp = MathHelper.cos(part.pitch);
        pose[end][0] = pose[joint][0] - MathHelper.sin(part.roll) * cp * length;
        pose[end][1] = pose[joint][1] + MathHelper.cos(part.roll) * cp * length;
        pose[end][2] = pose[joint][2] + MathHelper.sin(part.pitch) * length;
    }

    private static float[] state(ModelPart p) {
        return new float[] {p.pivotX, p.pivotY, p.pivotZ, p.pitch, p.yaw, p.roll};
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
