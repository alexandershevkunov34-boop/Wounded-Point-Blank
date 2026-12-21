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
import net.minecraft.util.math.Vec3d;

public class Euphoria implements ModInitializer {
    @Override
    public void onInitialize() {
        PayloadTypeRegistry.playS2C().register(Wound.ID, Wound.CODEC);
        Holds.register();
        ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, base, taken, blocked) -> {
            if (blocked || !(entity instanceof MobEntity mob) || !isGunHit(source)) return;
            LivingEntity shooter = (LivingEntity) source.getAttacker();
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
            float load = taken + (old == null ? 0 : old.load * Math.max(0, 1 - old.age / 30f));
            boolean down = (leg && taken >= 6) || load >= 24 || mob.getHealth() < mob.getMaxHealth() * 0.25f;

            if (old == null || down || !(old.down && old.age < 50)) {
                if (leg) mob.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, down ? 160 : 120, 2, false, false));
                int time = down ? 75 : 35;
                mob.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, time, 6, false, false));
                if (down) mob.addStatusEffect(new StatusEffectInstance(StatusEffects.WEAKNESS, time, 4, false, false));
                Vec3d away = new Vec3d(-toShooter.x, 0, -toShooter.z).normalize();
                // при ранении в ногу стоит на месте, иначе чаще пятится
                boolean back = !leg && !down;
                double force = Math.min(0.17, 0.06 + taken * 0.012);
                STUNS.put(mob, new Stun(back ? away.multiply(force) : Vec3d.ZERO, point[0].subtract(mob.getPos()),
                        time, down, load, shooter.getPos()));
            }
            if (zone == Wound.RARM || zone == Wound.LARM) {
                mob.addStatusEffect(new StatusEffectInstance(StatusEffects.WEAKNESS, 80, 1, false, false));
            }
            stopKnockback(mob);
            blood((ServerWorld) mob.getWorld(), point[0], 6, 0.07);

            Wound wound = new Wound(mob.getId(), zone, down ? 100 : taken, front, shooter.getId());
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
            blood((ServerWorld) mob.getWorld(), mob.getBoundingBox().getCenter(), 10, 0.1);
            Wound wound = new Wound(mob.getId(), Wound.TORSO, 100, front, source.getAttacker().getId());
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
        if (stun.age % 9 == 0) blood((ServerWorld) mob.getWorld(), mob.getPos().add(stun.offset), 1, 0.01);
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

    private static boolean isGunHit(DamageSource source) {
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

        if (mob instanceof AnimalEntity) {
            if (height < 0.5) {
                if (front > 0) return right ? Wound.RFRONT : Wound.LFRONT;
                return right ? Wound.RLEG : Wound.LLEG;
            }
            return height > 0.75 && front > 0 ? Wound.HEAD : Wound.TORSO;
        }
        if (height > 0.75) return Wound.HEAD;
        if (height < 0.4) return right ? Wound.RLEG : Wound.LLEG;
        if (Math.abs(side) > mob.getWidth() * 0.25) return right ? Wound.RARM : Wound.LARM;
        return Wound.TORSO;
    }
}
