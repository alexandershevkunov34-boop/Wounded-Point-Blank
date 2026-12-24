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
        int variant;
        float heading = Float.NaN;
        Vec3d lyingDir, handRight, handLeft; // направление лежащего тела и точки упора ладоней
        Vec3d shot = Vec3d.ZERO; // направление последней пули
        int deadArm, buckle;
        int lie = 1; // 1 — лежит ничком, -1 — на спине (чтобы не переворачивало)
        float effort; // насколько решительно пытается встать
        float burst; // сколько пуль поймано за последнее время
    }
    private static final Map<Integer, Body> BODIES = new HashMap<>();

    /** Где в мире сейчас находится раненое место, или null без скелета. */
    public static Vec3d woundPoint(int id, int zone) {
        Body b = BODIES.get(id);
        if (b == null || !b.ready) return null;
        return switch (zone) {
            case Wound.HEAD -> b.p[HEAD].lerp(mid(b.p[SR], b.p[SL]), 0.5);
            case Wound.RARM -> b.p[SR].lerp(b.p[AR], 0.4);
            case Wound.LARM -> b.p[SL].lerp(b.p[AL], 0.4);
            case Wound.RLEG -> b.p[HR].lerp(b.p[FR], 0.4);
            case Wound.LLEG -> b.p[HL].lerp(b.p[FL], 0.4);
            default -> mid(mid(b.p[SR], b.p[SL]), mid(b.p[HR], b.p[HL]));
        };
    }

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

    public static void hit(int id, int zone, boolean front, float damage, boolean owner, Vec3d shot) {
        Body b = BODIES.computeIfAbsent(id, k -> new Body());
        boolean down = damage >= 100;
        float power = down ? 10 : Math.min(damage, 10);
        if (b.burst < 0.5f || b.zone != zone) b.variant = java.util.concurrent.ThreadLocalRandom.current().nextInt(5);
        b.zone = zone;
        b.front = front;
        b.shot = shot;
        if (zone == Wound.RARM || zone == Wound.LARM) b.deadArm = 90; // рука повисает плетью
        if (zone == Wound.RLEG || zone == Wound.LLEG) b.buckle = 50;  // нога подламывается
        b.owner = owner;
        b.age = 0;
        b.fade = 0;
        b.pain = Math.min(1, b.pain + 0.45f + power * 0.05f);
        b.pendingPush += 0.02f + power * 0.003f;
        b.lyingDir = null;
        b.handRight = b.handLeft = null;
        b.effort = 0;
        if (b.ground > 10) { // попали в лежащего или встающего: снова прижимает к земле
            b.ground = 10;
            b.strength = 0;
        }
        b.burst += 1;
        if (b.burst >= 2) b.retreat = 9; // пошёл назад под очередью
        if (down) {
            b.strength = 0;
            b.ground = 0;
            b.crawler = zone >= Wound.RLEG || java.util.concurrent.ThreadLocalRandom.current().nextBoolean();
        } else {
            b.strength = Math.min(b.strength, 0.65f);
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
        int riseAt = b.crawler ? 150 : 70; // сначала лежит (и ползёт), потом медленно встаёт
        if (b.ground >= 0) {
            b.ground++;
            b.strength = 0;
        } else {
            b.lyingDir = null;
            b.handRight = b.handLeft = null;
            b.effort = 0;
            b.strength += (1 - b.strength) * 0.04f;
        }
        if (dead) b.strength = 0;
        b.pain *= 0.975f;
        b.burst = Math.max(0, b.burst - 0.04f);
        if (b.retreat > 0) b.retreat--;
        if (b.deadArm > 0) b.deadArm--;
        if (b.buckle > 0) b.buckle--;
        System.arraycopy(b.p, 0, b.shown, 0, N);

        Vec3d forward = forward(e.bodyYaw);
        if (b.pendingPush > 0) { // пуля толкает именно раненую точку
            // толчок идёт по направлению пули и сильнее всего там, куда попали
            Vec3d push = b.shot.multiply(b.pendingPush);
            for (int i = 0; i < N; i++) b.old[i] = b.old[i].subtract(push.multiply(share(b.zone, i)));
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
        Vec3d retreat = b.shot.multiply(0.16 * b.retreat / 9.0);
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
        if (Float.isNaN(b.heading)) b.heading = b.yaw;
        if (shoulders.lengthSquared() > 0.09) { // лёжа на боку направление не угадать, держим прежнее
            b.heading += MathHelper.clamp(MathHelper.wrapDegrees(heading - b.heading), -4f, 4f);
        }
        if (b.ground >= 6) {
            if (b.lyingDir == null) {
                Vec3d dir = flat(chest.subtract(hips));
                b.lyingDir = dir.lengthSquared() < 0.01 ? forward : dir.normalize();
                Vec3d across = new Vec3d(-b.lyingDir.z, 0, b.lyingDir.x);
                b.lie = b.p[SR].subtract(b.p[SL]).dotProduct(across) >= 0 ? 1 : -1;
            }
            b.heading = (float) Math.toDegrees(Math.atan2(-b.lyingDir.x, b.lyingDir.z));
        }
        heading = b.yaw + MathHelper.wrapDegrees(b.heading - b.yaw);
        double turn = Math.toRadians(heading - b.yaw), cos = Math.cos(turn), sin = Math.sin(turn);
        Vec3d[] goal = new Vec3d[N];
        for (int i = 0; i < N; i++) {
            Vec3d rel = b.target[i].subtract(b.origin);
            goal[i] = anchor.add(rel.x * cos - rel.z * sin, rel.y, rel.x * sin + rel.z * cos);
        }
        if (standing) {
            for (int i = 0; i < 2; i++) {
                int point = i == 0 ? FR : FL;
                double lift = flat(b.foot[i].subtract(b.p[point])).length() > 0.12 ? 0.18 : 0;
                goal[point] = new Vec3d(b.foot[i].x, b.foot[i].y + lift, b.foot[i].z);
            }
        }

        float[] muscle = new float[N];
        for (int i = 0; i < N; i++) muscle[i] = b.strength * (i == AR || i == AL ? 0.12f : i >= FR ? 0.3f : 0.2f);
        double fallSpeed = velocity.length();
        boolean lying = com.y - ground(world, hips) < 0.45;
        Vec3d crawl = b.lyingDir != null ? b.lyingDir : flat(chest.subtract(hips));
        crawl = crawl.lengthSquared() < 0.01 ? forward : crawl.normalize();
        Vec3d right = new Vec3d(-crawl.z, 0, crawl.x).multiply(b.ground >= 6 ? b.lie : 1);
        boolean crawling = !dead && b.crawler && b.ground >= 30 && b.ground < riseAt && b.burst < 2;
        double pulling = 0;

        boolean rising = !dead && b.ground >= riseAt && b.burst < 2;
        if (rising) {
            getUp(b, goal, muscle, crawl, right, chest, hips, floor);
        } else if (!dead && b.ground >= 6 && b.burst < 2) {
            // лежит вытянувшись, а не комком
            Vec3d base = new Vec3d(hips.x, floor, hips.z);
            Vec3d[] flatPose = layout(base, crawl, 0.12, 0.62, crawling ? 0.25 : 0.15, 1.2, crawling ? 0.5 : 0.2,
                    0.5, 0.05, -0.75, 0.04);
            for (int i = 0; i < N; i++) {
                goal[i] = flatPose[i];
                if (b.lie < 0 && i > HEAD) goal[i] = flatPose[i % 2 == 1 ? i + 1 : i - 1]; // правые и левые местами
                muscle[i] = crawling ? (i <= HL ? 0.14f : 0.05f) : i <= HL ? 0.025f : 0.015f;
            }
            if (crawling) {
                for (int i = 0; i < 2; i++) { // руки по очереди: вынос, упор, тяга
                    double phase = ((b.ground + i * 32) % 64) / 64.0;
                    boolean reaching = phase < 0.5;
                    double ahead = reaching ? -0.1 + 1.6 * phase : 0.7 - 1.6 * (phase - 0.5);
                    Vec3d to = base.add(crawl.multiply(0.62 + ahead)).add(right.multiply(i == 0 ? 0.42 : -0.42));
                    goal[i == 0 ? AR : AL] = new Vec3d(to.x, floor + (reaching ? 0.3 : 0.02), to.z);
                    muscle[i == 0 ? AR : AL] = 0.18f;
                    if (!reaching) pulling = 0.0022;
                }
                muscle[FR] = muscle[FL] = 0.02f;
                if (solid(world, base.add(crawl.multiply(1.35)).add(0, 0.3, 0))) {
                    pulling = 0; // впереди стена: не долбится в неё, а плавно сворачивает
                    double c = Math.cos(0.06), n = Math.sin(0.06);
                    b.lyingDir = new Vec3d(crawl.x * c - crawl.z * n, 0, crawl.x * n + crawl.z * c);
                }
            } else if (b.pain > 0.1f) { // разные раны — разное поведение на земле
                double rock = 0.5 * Math.sin((b.ground + e.getId()) * 0.05);
                switch (b.zone) {
                    case Wound.HEAD -> {
                        goal[AR] = b.p[HEAD].add(right.multiply(0.15));
                        goal[AL] = b.p[HEAD].subtract(right.multiply(0.15));
                        goal[HEAD] = goal[HEAD].add(right.multiply(0.25 * rock));
                        muscle[AR] = muscle[AL] = 0.1f;
                    }
                    case Wound.RARM, Wound.LARM -> {
                        int free = b.zone == Wound.RARM ? AL : AR, hurt = b.zone == Wound.RARM ? SR : SL;
                        goal[free] = b.p[hurt].add(0, 0.05, 0);
                        muscle[free] = 0.12f;
                        goal[SR] = goal[SR].add(0, 0.12 * rock, 0);
                    }
                    case Wound.RLEG, Wound.LLEG -> {
                        int hip = b.zone == Wound.RLEG ? HR : HL, foot = b.zone == Wound.RLEG ? FR : FL;
                        goal[SR] = goal[SR].add(0, 0.3, 0); // приподнимается взглянуть на ногу
                        goal[SL] = goal[SL].add(0, 0.3, 0);
                        goal[HEAD] = goal[HEAD].add(0, 0.45, 0);
                        muscle[HEAD] = muscle[SR] = muscle[SL] = 0.06f;
                        goal[AR] = goal[AL] = b.p[hip].lerp(b.p[foot], 0.35);
                        muscle[AR] = muscle[AL] = 0.1f;
                    }
                    default -> {
                        goal[AR] = goal[AL] = chest.lerp(hips, 0.6).add(0, 0.12, 0);
                        muscle[AR] = muscle[AL] = 0.1f;
                        goal[FR] = base.subtract(crawl.multiply(0.4)).add(0, 0.25 + 0.15 * rock, 0);
                        muscle[FR] = 0.04f;
                    }
                }
            }
        } else if (!dead && b.burst >= 2) {
            if (lying) { // закрывает голову
                goal[AR] = b.p[HEAD].add(sideways.multiply(0.15));
                goal[AL] = b.p[HEAD].subtract(sideways.multiply(0.15));
                muscle[AR] = muscle[AL] = 0.2f;
            } else { // пятится, руки безвольно опущены
                goal[AR] = b.p[SR].add(0, -0.5, 0);
                goal[AL] = b.p[SL].add(0, -0.5, 0);
                muscle[AR] = muscle[AL] = 0.04f;
            }
        } else if (!dead && fallSpeed > 0.09 && !lying) {
            Vec3d ahead = flat(velocity).normalize().multiply(0.6);
            goal[AR] = b.p[SR].add(ahead).add(0, -0.2, 0);
            goal[AL] = b.p[SL].add(ahead).add(0, -0.2, 0);
            muscle[AR] = muscle[AL] = 0.18f;
        } else if (!dead && b.pain > 0.08f) {
            stagger(b, goal, muscle, forward, sideways, chest, hips);
            if (standing) { // опирается свободной рукой о стену рядом
                for (int i = 0; i < 2; i++) {
                    int hand = i == 0 ? AR : AL;
                    Vec3d out = sideways.multiply(i == 0 ? 1 : -1), from = b.p[i == 0 ? SR : SL];
                    boolean hurt = b.zone == (i == 0 ? Wound.RARM : Wound.LARM);
                    if (!hurt && solid(world, from.add(out.multiply(0.65)))) {
                        goal[hand] = from.add(out.multiply(0.4)).add(0, -0.05, 0);
                        muscle[hand] = 0.22f;
                        break;
                    }
                }
            }
        }

        // при смертельных ранах: дрожит и тянет руку к стрелку
        if (!dead && lying && !crawling && !rising && e.getHealth() < e.getMaxHealth() * 0.3f && b.burst < 2) {
            int hand = b.zone == Wound.RARM ? AL : AR;
            if ((b.ground + e.getId() * 11) % 70 < 35) {
                goal[hand] = chest.add(forward.multiply(0.5)).add(0, 0.45 + 0.015 * Math.sin(b.age * 0.9), 0);
                muscle[hand] = 0.1f;
            }
        }

        // раненая конечность слабее
        if (standing && e.getHealth() < e.getMaxHealth() * 0.4f) { // кружится голова, ведёт из стороны в сторону
            Vec3d sway = sideways.multiply(0.07 * Math.sin((b.age + e.getId()) * 0.06));
            for (int i = HEAD; i <= HL; i++) goal[i] = goal[i].add(sway);
        }
        // раненая нога не держит: таз проседает на эту сторону и заваливается по ходу пули
        if (standing && b.buckle > 0 && (b.zone == Wound.RLEG || b.zone == Wound.LLEG)) {
            float give = Math.min(1, b.buckle / 30f);
            int hip = b.zone == Wound.RLEG ? HR : HL;
            goal[hip] = goal[hip].add(0, -0.22 * give, 0);
            for (int i = HEAD; i <= HL; i++) goal[i] = goal[i].add(b.shot.multiply(0.12 * give)).add(0, -0.06 * give, 0);
            muscle[b.zone == Wound.RLEG ? FR : FL] *= 0.4f;
        }
        // простреленная рука висит и болтается сама по себе
        if (b.deadArm > 0 && b.zone == Wound.RARM) muscle[AR] = 0;
        if (b.deadArm > 0 && b.zone == Wound.LARM) muscle[AL] = 0;
        // при смерти: редкие слабые судороги
        if (lying && !dead && e.getHealth() < e.getMaxHealth() * 0.25f && (b.age + e.getId() * 3) % 37 == 0) {
            int limb = AR + e.getRandom().nextInt(4);
            b.old[limb] = b.old[limb].add((e.getRandom().nextDouble() - 0.5) * 0.06, -0.02,
                    (e.getRandom().nextDouble() - 0.5) * 0.06);
        }
        float weak = 1 - 0.75f * b.pain;
        if (b.zone == Wound.RARM) muscle[AR] *= weak;
        if (b.zone == Wound.LARM) muscle[AL] *= weak;
        if (b.zone == Wound.RLEG) { muscle[FR] *= weak; muscle[HR] *= weak; }
        if (b.zone == Wound.LLEG) { muscle[FL] *= weak; muscle[HL] *= weak; }

        // мышцы не тянут точку внутрь блока, иначе она дрожит у стены
        for (int i = 0; i < N; i++) if (solid(world, goal[i])) muscle[i] = 0;

        double[] length = new double[LINKS.length];
        for (int l = 0; l < LINKS.length; l++) length[l] = rest(LINKS[l][0]).distanceTo(rest(LINKS[l][1]));

        for (int sub = 0; sub < 3; sub++) {
            for (int i = 0; i < N; i++) {
                Vec3d move = b.p[i].subtract(b.old[i]).multiply(0.985);
                if (b.ground >= 0) move = move.multiply(0.85); // лежащее тело быстро успокаивается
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
                // тело не сворачивается в комок
                apart(b, HEAD, HR, 1.05);
                apart(b, HEAD, HL, 1.05);
                apart(b, FR, SR, 0.9);
                apart(b, FL, SL, 0.9);
                apart(b, FR, HEAD, 1.5);
                apart(b, FL, HEAD, 1.5);
                keepSide(b, FR, 1);
                keepSide(b, FL, -1);
                apart(b, AR, HL, 0.25);
                apart(b, AL, HR, 0.25);
                apart(b, AR, AL, 0.15);
                for (int i = 0; i < N; i++) collide(world, b, i);
            }
        }
        Vec3d now = mid(b.p[HR], b.p[HL]);
        sync(world, e, b, heading);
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

    private static void sync(ClientWorld world, LivingEntity e, Body b, float heading) {
        Vec3d now = mid(b.p[HR], b.p[HL]);
        if (b.owner && e.deathTime == 0) {
            double y = ground(world, now);
            boolean down = mid(mid(b.p[SR], b.p[SL]), now).y - y < 0.45;
            if (ClientPlayNetworking.canSend(Report.ID)) {
                ClientPlayNetworking.send(new Report(e.getId(), now.x, y, now.z, heading, down));
            }
        } else if (!b.owner) {
            Vec3d shift = flat(e.getPos().subtract(now)).multiply(0.15);
            for (int i = 0; i < N; i++) {
                b.p[i] = b.p[i].add(shift);
                b.old[i] = b.old[i].add(shift);
            }
        }
    }

    // поза из высот и выносов вперёд: таз, грудь, голова, кисти, стопы
    private static Vec3d[] layout(Vec3d base, Vec3d f, double hipY, double chestF, double chestY, double headF,
                                  double headY, double handF, double handY, double footF, double footY) {
        Vec3d r = new Vec3d(-f.z, 0, f.x);
        double[][] spec = {{0, headF, headY}, {0.31, chestF, chestY}, {-0.31, chestF, chestY},
                {0.12, 0, hipY}, {-0.12, 0, hipY}, {0.36, handF, handY}, {-0.36, handF, handY},
                {0.14, footF, footY}, {-0.14, footF, footY}};
        Vec3d[] out = new Vec3d[N];
        for (int i = 0; i < N; i++) {
            out[i] = base.add(r.multiply(spec[i][0])).add(f.multiply(spec[i][1])).add(0, spec[i][2], 0);
        }
        return out;
    }

    // подъём без заготовленных поз: каждый тик цель чуть выше того, где тело находится сейчас
    private static void getUp(Body b, Vec3d[] goal, float[] muscle, Vec3d f, Vec3d right,
                              Vec3d chest, Vec3d hips, double floor) {
        b.effort = Math.min(1, b.effort + 0.012f);
        double chestH = chest.y - floor, hipH = hips.y - floor;
        Vec3d under = new Vec3d(hips.x, floor, hips.z);
        double feetGap = flat(mid(b.p[FR], b.p[FL]).subtract(hips)).length();
        float power = 0.06f + 0.2f * b.effort;
        for (int i = 0; i < N; i++) muscle[i] = 0;

        boolean onFeet = feetGap < 0.35 && chestH > 0.5;
        // грудь: сначала отжимается, потом выпрямляется над тазом
        double chestUp = Math.min(chestH + 0.14, onFeet ? hipH + 0.62 : 0.65);
        double lean = onFeet ? Math.max(0, 1.3 - hipH) * 0.5 : 0.6;
        Vec3d chestGoal = under.add(f.multiply(lean)).add(0, chestUp, 0);
        goal[SR] = chestGoal.add(right.multiply(0.31));
        goal[SL] = chestGoal.subtract(right.multiply(0.31));
        goal[HEAD] = chestGoal.add(f.multiply(0.2)).add(0, 0.6, 0);
        muscle[SR] = muscle[SL] = power;
        muscle[HEAD] = power * 0.6f;

        // таз поднимается только когда есть на что опереться
        double hipUp = onFeet ? Math.min(hipH + 0.1, 0.78) : chestH > 0.4 ? 0.5 : hipH;
        goal[HR] = under.add(right.multiply(0.12)).add(0, hipUp, 0);
        goal[HL] = under.subtract(right.multiply(0.12)).add(0, hipUp, 0);
        muscle[HR] = muscle[HL] = power;

        // ладони упираются там, где были, и отпускаются, когда тело над ногами
        if (b.handRight == null) {
            b.handRight = new Vec3d(b.p[SR].x, floor + 0.03, b.p[SR].z);
            b.handLeft = new Vec3d(b.p[SL].x, floor + 0.03, b.p[SL].z);
        }
        if (hipH < 0.65) {
            goal[AR] = b.handRight;
            goal[AL] = b.handLeft;
            muscle[AR] = muscle[AL] = power;
        }

        // ноги по одной подтягиваются под себя
        if (chestH > 0.35) {
            goal[FR] = under.add(f.multiply(0.1)).add(right.multiply(0.14)).add(0, 0.02, 0);
            muscle[FR] = power;
            if (flat(b.p[FR].subtract(goal[FR])).length() < 0.3 || b.effort > 0.7f) {
                goal[FL] = under.subtract(f.multiply(0.1)).subtract(right.multiply(0.14)).add(0, 0.02, 0);
                muscle[FL] = power;
            }
        }

        // встал, или долго не выходит: дальше держит обычное равновесие
        boolean upright = chestH > 1.15 && hipH > 0.62;
        if (upright || b.ground > 400) {
            b.ground = -1;
            b.strength = upright ? 0.95f : 0.6f;
            b.burst = 0;
            b.foot[0] = b.p[FR];
            b.foot[1] = b.p[FL];
        }
    }

    public static boolean isLying(int id) {
        Body b = BODIES.get(id);
        return b != null && b.ground >= 6;
    }

    public static double floorY(ClientWorld world, Vec3d p) { return ground(world, p); }

    public static boolean solid(ClientWorld world, Vec3d p) {
        BlockPos pos = BlockPos.ofFloored(p.x, p.y, p.z);
        for (Box box : world.getBlockState(pos).getCollisionShape(world, pos).getBoundingBoxes()) {
            if (box.offset(pos).contains(p)) return true;
        }
        return false;
    }

    // на ногах: у каждой зоны по три разных реакции
    private static void stagger(Body b, Vec3d[] goal, float[] muscle, Vec3d forward, Vec3d sideways,
                                Vec3d chest, Vec3d hips) {
        float grip = Math.min(0.3f, b.pain * 0.4f);
        boolean right = b.zone == Wound.RARM || b.zone == Wound.RLEG;
        int hand = right ? AL : AR;
        double kneel = 0;
        switch (b.zone) {
            case Wound.HEAD -> {
                goal[AR] = b.p[HEAD].add(sideways.multiply(0.15));
                muscle[AR] = grip;
                if (b.variant == 0) { goal[AL] = b.p[HEAD].subtract(sideways.multiply(0.15)); muscle[AL] = grip; }
                if (b.variant == 1) goal[HEAD] = goal[HEAD].add(sideways.multiply(0.12 * Math.sin(b.age * 0.08)));
                if (b.variant == 2) kneel = 0.3;
            }
            case Wound.RARM, Wound.LARM -> {
                Vec3d arm = right ? b.p[SR].lerp(b.p[AR], 0.4) : b.p[SL].lerp(b.p[AL], 0.4);
                goal[hand] = arm;
                muscle[hand] = grip;
                if (b.variant == 1) { // плечо отбрасывает назад
                    int shoulder = right ? SR : SL;
                    goal[shoulder] = goal[shoulder].subtract(forward.multiply(0.3 * b.pain));
                }
                if (b.variant == 2) { // прижимает руку к животу
                    goal[right ? AR : AL] = chest.lerp(hips, 0.6).add(forward.multiply(0.2));
                    muscle[right ? AR : AL] = grip;
                }
            }
            case Wound.RLEG, Wound.LLEG -> {
                int foot = right ? FR : FL, hip = right ? HR : HL;
                goal[right ? AR : AL] = b.p[hip].lerp(b.p[foot], 0.35);
                muscle[right ? AR : AL] = grip;
                if (b.variant == 0) goal[foot] = goal[foot].add(0, 0.25 * b.pain, 0).subtract(forward.multiply(0.25));
                if (b.variant == 1) kneel = 0.35;
                if (b.variant == 2) { goal[hand] = b.p[hip]; muscle[hand] = grip; kneel = 0.15; }
            }
            default -> {
                Vec3d belly = chest.lerp(hips, 0.45).add(forward.multiply(0.18));
                goal[AR] = belly;
                muscle[AR] = grip;
                if (b.variant != 1) { goal[AL] = belly; muscle[AL] = grip; }
                else { goal[AL] = chest.add(forward.multiply(0.6)); muscle[AL] = 0.1f; }
                if (b.variant == 2) kneel = 0.4;
            }
        }
        // переводит взгляд на рану
        Vec3d look = switch (b.zone) {
            case Wound.RARM -> b.p[AR];
            case Wound.LARM -> b.p[AL];
            case Wound.RLEG -> b.p[FR];
            case Wound.LLEG -> b.p[FL];
            default -> null;
        };
        if (look != null) goal[HEAD] = goal[HEAD].lerp(look, 0.22 * b.pain);
        // в первый миг вскидывает свободную руку, закрываясь от стрелка
        if (b.front && b.age < 9 && b.zone != Wound.HEAD) {
            goal[hand] = chest.add(forward.multiply(0.55)).add(0, 0.3, 0);
            muscle[hand] = 0.22f;
        }
        if (b.variant == 3) { // разворачивает от удара, переступает вполоборота
            double angle = (right || b.zone == Wound.HEAD ? 0.9 : -0.9) * b.pain;
            for (int i : new int[] {SR, SL}) {
                Vec3d rel = goal[i].subtract(chest);
                goal[i] = chest.add(rel.x * Math.cos(angle) - rel.z * Math.sin(angle), rel.y,
                        rel.x * Math.sin(angle) + rel.z * Math.cos(angle));
            }
        }
        if (b.variant == 4 && b.age > 12 && b.age < 45) { // выставляет ладонь: «не стреляй»
            goal[hand] = chest.add(forward.multiply(0.65)).add(0, 0.2, 0);
            muscle[hand] = 0.2f;
        }
        if (b.zone == Wound.HEAD && b.age < 10) kneel = 0.45; // оглушён: подгибаются ноги
        double bend = b.variant == 0 ? 0.3 * b.pain : 0.1 * b.pain;
        for (int i : new int[] {HEAD, SR, SL}) goal[i] = goal[i].add(forward.multiply(bend)).add(0, -kneel * b.pain, 0);
        goal[HR] = goal[HR].add(0, -kneel * b.pain, 0);
        goal[HL] = goal[HL].add(0, -kneel * b.pain, 0);
    }

    // стопа не может перейти на чужую сторону от таза
    // какая доля толчка достаётся каждой точке тела
    private static float share(int zone, int i) {
        return switch (zone) {
            case Wound.HEAD -> i == HEAD ? 1f : i <= SL ? 0.45f : i <= HL ? 0.15f : 0.05f;
            case Wound.RARM -> i == AR ? 1f : i == SR ? 0.8f : i == SL ? 0.25f : i == HEAD ? 0.2f : 0.1f;
            case Wound.LARM -> i == AL ? 1f : i == SL ? 0.8f : i == SR ? 0.25f : i == HEAD ? 0.2f : 0.1f;
            case Wound.RLEG -> i == FR ? 1f : i == HR ? 0.85f : i == HL ? 0.4f : i <= SL ? 0.25f : 0.1f;
            case Wound.LLEG -> i == FL ? 1f : i == HL ? 0.85f : i == HR ? 0.4f : i <= SL ? 0.25f : 0.1f;
            default -> i == SR || i == SL ? 1f : i == HEAD ? 0.55f : i <= HL ? 0.35f : i <= AL ? 0.3f : 0.05f;
        };
    }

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
            Vec3d old = b.old[i];
            double up = box.maxY - (p.y - r);
            if (old.y - r >= box.maxY - 0.05 || up <= 0.2) { // легла сверху: гасим падение и скольжение
                b.p[i] = new Vec3d(p.x, box.maxY + r, p.z);
                b.old[i] = new Vec3d(MathHelper.lerp(0.5, old.x, p.x), box.maxY + r, MathHelper.lerp(0.5, old.z, p.z));
            } else { // стена: вернуть на ту сторону, откуда пришла, и остановить по этой оси
                double west = p.x - box.minX, east = box.maxX - p.x, north = p.z - box.minZ, south = box.maxZ - p.z;
                double near = Math.min(Math.min(west, east), Math.min(north, south));
                double x = p.x, z = p.z;
                if (old.x <= box.minX) x = box.minX - 0.002;
                else if (old.x >= box.maxX) x = box.maxX + 0.002;
                else if (old.z <= box.minZ) z = box.minZ - 0.002;
                else if (old.z >= box.maxZ) z = box.maxZ + 0.002;
                else if (near == west) x = box.minX - 0.002;
                else if (near == east) x = box.maxX + 0.002;
                else if (near == north) z = box.minZ - 0.002;
                else z = box.maxZ + 0.002;
                b.p[i] = new Vec3d(x, p.y, z);
                b.old[i] = new Vec3d(x, old.y, z);
            }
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
