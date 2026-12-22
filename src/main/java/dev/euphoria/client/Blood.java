package dev.euphoria.client;

import dev.euphoria.Wound;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.block.Blocks;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.entity.LivingEntity;
import net.minecraft.particle.BlockStateParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.util.math.Vec3d;

/** Кровотечение: артерия хлещет толчками в такт сердцу, обычная рана сочится. */
public final class Blood {
    private static final class Source {
        int entity, zone, age;
        boolean artery, front;
    }
    private static final List<Source> SOURCES = new ArrayList<>();

    public static void clear() { SOURCES.clear(); }

    public static void hit(ClientWorld world, int entity, int zone, boolean front, float damage) {
        var random = ThreadLocalRandom.current();
        Source s = new Source();
        s.entity = entity;
        s.zone = zone;
        s.front = front;
        // шея/голова и конечности чаще задевают артерию, сильная пуля — тоже
        float chance = zone == Wound.HEAD ? 0.6f : zone >= Wound.RARM ? 0.25f : 0.12f;
        s.artery = random.nextFloat() < chance + (damage >= 7 ? 0.2f : 0);
        SOURCES.add(s);
        if (SOURCES.size() > 40) SOURCES.remove(0);
        if (world.getEntityById(entity) instanceof LivingEntity e) { // брызги на выходе пули
            Vec3d at = place(e, zone), dir = facing(e).multiply(front ? -1 : 1);
            for (int i = 0; i < 14; i++) drop(world, at, dir.multiply(0.1 + random.nextDouble() * 0.15), 0.07);
        }
    }

    public static void tick(ClientWorld world) {
        var random = ThreadLocalRandom.current();
        SOURCES.removeIf(s -> {
            if (!(world.getEntityById(s.entity) instanceof LivingEntity e) || ++s.age > (s.artery ? 160 : 260)) return true;
            Vec3d at = place(e, s.zone);
            float left = 1 - s.age / (s.artery ? 160f : 260f); // давление падает
            if (s.artery) {
                int beat = s.age % 14;
                if (beat < 4) {
                    Vec3d dir = facing(e).multiply((s.front ? 1 : -1) * 0.22 * left).add(0, 0.16 * left, 0);
                    for (int i = 0; i < 3; i++) drop(world, at, dir.multiply(1 - beat * 0.18), 0.02);
                }
            } else if (random.nextFloat() < 0.3f * left) {
                drop(world, at.add(0, -0.05, 0), Vec3d.ZERO, 0.005);
            }
            return false;
        });
    }

    private static void drop(ClientWorld world, Vec3d at, Vec3d v, double spread) {
        var r = ThreadLocalRandom.current();
        world.addParticle(new BlockStateParticleEffect(ParticleTypes.BLOCK, Blocks.REDSTONE_BLOCK.getDefaultState()),
                at.x, at.y, at.z, v.x + (r.nextDouble() - 0.5) * spread, v.y + (r.nextDouble() - 0.5) * spread,
                v.z + (r.nextDouble() - 0.5) * spread);
    }

    private static Vec3d facing(LivingEntity e) {
        double yaw = Math.toRadians(e.bodyYaw);
        return new Vec3d(-Math.sin(yaw), 0, Math.cos(yaw));
    }

    // где сейчас раненое место: по скелету, а без него — по стойке моба
    private static Vec3d place(LivingEntity e, int zone) {
        Vec3d body = Skeleton.woundPoint(e.getId(), zone);
        if (body != null) return body;
        double h = zone == Wound.HEAD ? 0.85 : zone >= Wound.RLEG ? 0.25 : 0.6;
        return e.getPos().add(0, e.getHeight() * h, 0).add(facing(e).multiply(0.15));
    }
}
