package dev.euphoria;

import net.fabricmc.api.ModInitializer;
import java.util.HashMap;
import java.util.Map;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.particle.DustParticleEffect;
import net.minecraft.server.world.ServerWorld;
import org.joml.Vector3f;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.ai.NoPenaltyTargeting;
import net.minecraft.entity.passive.PassiveEntity;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.passive.AnimalEntity;
import net.minecraft.registry.Registries;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Vec3d;

public class Euphoria implements ModInitializer {
    @Override
    public void onInitialize() {
        PayloadTypeRegistry.playS2C().register(Wound.ID, Wound.CODEC);
        Config.load();
        Holds.register();
        ServerTickEvents.END_SERVER_TICK.register(server -> BLEEDS.entrySet().removeIf(entry -> {
            MobEntity mob = entry.getKey();
            if (!mob.isAlive() || mob.isRemoved()) return true;
            int left = entry.getValue() - 1;
            entry.setValue(left);
            if (left % 10 == 0) { // кровотечение отнимает здоровье
                float health = mob.getHealth() - Config.bleedPerSecond * 0.5f;
                if (health <= 0.5f) mob.damage(mob.getWorld().getDamageSources().generic(), 100f);
                else mob.setHealth(health);
            }
            return left <= 0;
        }));
        ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, base, taken, blocked) -> {
            if (blocked || !(entity instanceof MobEntity mob) || !isGunHit(source)) return;
            LivingEntity shooter = (LivingEntity) source.getAttacker();
            float strong = taken / Config.damageMultiplier; // сила попадания без учёта ослабления урона
            Vec3d[] point = new Vec3d[1];
            int zone = findZone(mob, shooter, point);
            double yaw = Math.toRadians(mob.bodyYaw);
            Vec3d toShooter = shooter.getPos().subtract(mob.getPos());
            boolean front = toShooter.x * -Math.sin(yaw) + toShooter.z * Math.cos(yaw) > 0;
            if (((Downed) mob).euphoria$isDown()) zone = Wound.TORSO;
            if (shooter instanceof ServerPlayerEntity) Holds.start(mob, shooter.getUuid());
            boolean leg = zone >= Wound.RLEG;
            Stun old = STUNS.get(mob);
            // равновесие: частые попадания накапливаются и в итоге валят с ног
            float load = strong + (old == null ? 0 : old.load * Math.max(0, 1 - old.age / 30f));
            boolean down = (leg && strong >= 6) || load >= 24 || mob.getHealth() < mob.getMaxHealth() * 0.25f;

            if (old == null || down || !(old.down && old.age < 50)) {
                if (leg) mob.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, down ? 160 : 120, 2, false, false));
                int time = down ? 75 : 35;
                mob.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, time, 6, false, false));
                if (down) mob.addStatusEffect(new StatusEffectInstance(StatusEffects.WEAKNESS, time, 4, false, false));
                Vec3d shot = point[0].subtract(shooter.getEyePos());
                Vec3d away = new Vec3d(shot.x, 0, shot.z).normalize(); // пятится туда, куда летела пуля
                // при ранении в ногу стоит на месте, иначе чаще пятится
                boolean back = !down;
                double force = Math.min(0.17, 0.06 + strong * 0.012);
                STUNS.put(mob, new Stun(back ? away.multiply(leg ? force * 0.5 : force) : Vec3d.ZERO, point[0].subtract(mob.getPos()),
                        time, down, load, shooter.getPos()));
            }
            if (zone == Wound.RARM || zone == Wound.LARM) {
                mob.addStatusEffect(new StatusEffectInstance(StatusEffects.WEAKNESS, 80, 1, false, false));
            }
            stopKnockback(mob);

            int packed = pack(mob, point[0]) | shotAngle(shooter.getEyePos(), point[0]) << 17;
            if ((packed >> 16 & 1) == 1 && Config.bleedPerSecond > 0) BLEEDS.put(mob, Config.bleedSeconds * 20);
            Wound wound = new Wound(mob.getId(), zone, down ? 100 : strong, front, shooter.getId(), packed);
            for (ServerPlayerEntity player : PlayerLookup.tracking(mob)) {
                ServerPlayNetworking.send(player, wound);
            }
        });
        // смертельный выстрел: направление падения и кровь
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (!(entity instanceof MobEntity mob) || !isGunHit(source)) return;
            Vec3d to = source.getAttacker().getPos().subtract(mob.getPos());
            double yaw = Math.toRadians(mob.bodyYaw);
            boolean front = to.x * -Math.sin(yaw) + to.z * Math.cos(yaw) > 0;
            Wound wound = new Wound(mob.getId(), Wound.TORSO, 100, front, source.getAttacker().getId(),
                    25700 | shotAngle(source.getAttacker().getEyePos(), mob.getBoundingBox().getCenter()) << 17);
            for (ServerPlayerEntity player : PlayerLookup.tracking(mob)) {
                ServerPlayNetworking.send(player, wound);
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> STUNS.entrySet().removeIf(e -> tick(e.getKey(), e.getValue())));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> STUNS.clear());
    }

    private static final class Stun {
        final Vec3d away, offset;
        final int time;
        final boolean down;
        final float load;
        final Vec3d threat;
        int age;
        Stun(Vec3d away, Vec3d offset, int time, boolean down, float load, Vec3d threat) {
            this.load = load; this.threat = threat;
            this.away = away; this.offset = offset; this.time = time; this.down = down;
        }
    }
    private static final Map<MobEntity, Stun> STUNS = new HashMap<>();

    private static boolean tick(MobEntity mob, Stun stun) {
        if (!mob.isAlive() || mob.isRemoved()) return true;
        stun.age++;
        if (stun.age <= 3) stopKnockback(mob); // на случай отбрасывания от самого оружия
        if (stun.age < stun.time) mob.getNavigation().stop();
        // два коротких неровных шага назад
        boolean step = (stun.age >= 2 && stun.age <= 7) || (stun.age >= 11 && stun.age <= 15);
        if (step && !Holds.driven(mob) && mob.isOnGround() && stun.away != Vec3d.ZERO) {
            double fade = stun.age <= 7 ? 1 : 0.55;
            mob.setVelocity(stun.away.x * fade, mob.getVelocity().y, stun.away.z * fade);
            mob.velocityModified = true;
        }
        // мирные жители и животные после шока убегают от стрелка
        if (stun.age == stun.time && mob instanceof PassiveEntity passive) {
            Vec3d to = NoPenaltyTargeting.findFrom(passive, 12, 6, stun.threat);
            if (to != null) passive.getNavigation().startMovingTo(to.x, to.y, to.z, 1.35);
        }
        return stun.age >= Math.max(70, stun.time + 1);
    }

    // пуля не должна подбрасывать и отшвыривать моба
    private static void stopKnockback(MobEntity mob) {
        mob.setVelocity(0, Math.min(mob.getVelocity().y, 0), 0);
        mob.velocityModified = true;
    }

    private static void blood(ServerWorld world, Vec3d at, int count, double speed) {
        world.spawnParticles(new DustParticleEffect(new Vector3f(0.45f, 0.0f, 0.0f), 0.8f),
                at.x, at.y, at.z, count, 0.05, 0.05, 0.05, speed);
    }

    // коробки частей тела в системе моба: {вбок от, снизу, спереди от, вбок до, верх, спереди до}
    private static final double[][] PARTS = {
            {-0.25, 1.5, -0.25, 0.25, 2.0, 0.25},    // голова
            {-0.25, 0.75, -0.13, 0.25, 1.5, 0.13},   // корпус
            {0.25, 0.75, -0.13, 0.5, 1.5, 0.13},     // правая рука
            {-0.5, 0.75, -0.13, -0.25, 1.5, 0.13},   // левая рука
            {0, 0, -0.13, 0.25, 0.75, 0.13},         // правая нога
            {-0.25, 0, -0.13, 0, 0.75, 0.13}};       // левая нога

    private static int bipedZone(MobEntity mob, Vec3d from, Vec3d to, Vec3d[] out) {
        double yaw = Math.toRadians(mob.bodyYaw), k = mob.getHeight() / 1.95;
        Vec3d right = new Vec3d(-Math.cos(yaw), 0, -Math.sin(yaw)), forward = new Vec3d(-Math.sin(yaw), 0, Math.cos(yaw));
        Vec3d a = from.subtract(mob.getPos()), b = to.subtract(mob.getPos());
        Vec3d start = new Vec3d(a.dotProduct(right), a.y, a.dotProduct(forward)).multiply(1 / k);
        Vec3d end = new Vec3d(b.dotProduct(right), b.y, b.dotProduct(forward)).multiply(1 / k);
        Vec3d dir = end.subtract(start).normalize();
        int best = 1;
        double nearest = Double.MAX_VALUE, miss = Double.MAX_VALUE;
        Vec3d hit = null;
        for (int i = 0; i < PARTS.length; i++) {
            double[] p = PARTS[i];
            Box box = new Box(p[0], p[1], p[2], p[3], p[4], p[5]);
            Vec3d point = box.raycast(start, end).orElse(null);
            if (point != null && point.distanceTo(start) < nearest) {
                nearest = point.distanceTo(start);
                best = i;
                hit = point;
            } else if (hit == null) { // разброс увёл луч мимо: берём ближайшую часть
                Vec3d center = box.getCenter();
                Vec3d closest = start.add(dir.multiply(center.subtract(start).dotProduct(dir)));
                if (closest.distanceTo(center) < miss) {
                    miss = closest.distanceTo(center);
                    best = i;
                }
            }
        }
        if (hit == null) hit = new Box(PARTS[best][0], PARTS[best][1], PARTS[best][2],
                PARTS[best][3], PARTS[best][4], PARTS[best][5]).getCenter();
        out[0] = mob.getPos().add(right.multiply(hit.x * k)).add(forward.multiply(hit.z * k)).add(0, hit.y * k, 0);
        return best; // номера частей совпадают с зонами
    }

    // место раны внутри части тела, от -1 до 1 по ширине и высоте
    // горизонтальное направление выстрела в градусах (как yaw)
    private static int shotAngle(Vec3d from, Vec3d to) {
        Vec3d d = to.subtract(from);
        return ((int) Math.round(Math.toDegrees(Math.atan2(-d.x, d.z))) + 360) % 360;
    }

    private static final java.util.Map<MobEntity, Integer> BLEEDS = new java.util.HashMap<>();

    // опасные зоны: шея, внутренняя сторона руки и бедра, область сердца
    private static boolean artery(int part, double u, double v) {
        return switch (part) {
            case 0 -> v < -0.35;
            case 1 -> (v > 0.72 && Math.abs(u) < 0.6) || (v > 0.15 && v < 0.55 && Math.abs(u) < 0.28);
            case 2 -> v > -0.5 && v < 0.5 && u < -0.3;
            case 3 -> v > -0.5 && v < 0.5 && u > 0.3;
            case 4 -> v > 0.1 && u < -0.2;
            case 5 -> v > 0.1 && u > 0.2;
            default -> false;
        };
    }

    private static int pack(MobEntity mob, Vec3d at) {
        double yaw = Math.toRadians(mob.bodyYaw), k = mob.getHeight() / 1.95;
        Vec3d d = at.subtract(mob.getPos()).multiply(1 / k);
        double side = d.x * -Math.cos(yaw) + d.z * -Math.sin(yaw);
        double u = 0, v = 0;
        boolean vessel = mob.getRandom().nextFloat() < Config.arteryChance;
        for (int i = 0; i < PARTS.length; i++) {
            double[] p = PARTS[i];
            if (side >= p[0] && side <= p[3] && d.y >= p[1] && d.y <= p[4]) {
                u = (side - (p[0] + p[3]) / 2) / ((p[3] - p[0]) / 2);
                v = ((p[1] + p[4]) / 2 - d.y) / ((p[4] - p[1]) / 2);
                vessel |= artery(i, u, v);
                break;
            }
        }
        return (vessel ? 65536 : 0) + ((int) (u * 100) + 100) * 256 + (int) (v * 100) + 100;
    }

    public static boolean isGunHit(DamageSource source) {
        if (!(source.getAttacker() instanceof LivingEntity shooter)) return false;
        return Registries.ITEM.getId(shooter.getMainHandStack().getItem()).getNamespace().contains("pointblank");
    }

    // Точка попадания восстанавливается по линии взгляда стрелка
    private static int findZone(MobEntity mob, LivingEntity shooter, Vec3d[] out) {
        Vec3d from = shooter.getEyePos();
        Vec3d to = from.add(shooter.getRotationVec(1f).multiply(256));
        Vec3d hit = mob.getBoundingBox().expand(0.3).raycast(from, to).orElse(mob.getBoundingBox().getCenter());

        out[0] = hit;
        double yaw = Math.toRadians(mob.bodyYaw);
        Vec3d offset = hit.subtract(mob.getPos());
        double side = offset.x * -Math.cos(yaw) + offset.z * -Math.sin(yaw);   // > 0: правый бок
        double front = offset.x * -Math.sin(yaw) + offset.z * Math.cos(yaw);   // > 0: перед
        double height = offset.y / mob.getHeight();
        boolean right = side > 0;

        if (!(mob instanceof AnimalEntity)) return bipedZone(mob, from, to, out);
        if (height < 0.5) {
            if (front > 0) return right ? Wound.RFRONT : Wound.LFRONT;
            return right ? Wound.RLEG : Wound.LLEG;
        }
        return height > 0.75 && front > 0 ? Wound.HEAD : Wound.TORSO;
    }
}
