package dev.euphoria;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.LivingEntity;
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
        ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, base, taken, blocked) -> {
            if (blocked || !(entity instanceof MobEntity mob) || !isGunHit(source)) return;
            int zone = findZone(mob, (LivingEntity) source.getAttacker());
            if (zone >= Wound.RLEG) {
                int power = taken >= 6 ? 6 : 2; // сильное попадание в ногу валит с ног
                mob.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 60, power, false, false));
                mob.getNavigation().stop();
                if (power == 6) mob.addStatusEffect(new StatusEffectInstance(StatusEffects.WEAKNESS, 60, 4, false, false));
            } else if (zone == Wound.RARM || zone == Wound.LARM) {
                mob.addStatusEffect(new StatusEffectInstance(StatusEffects.WEAKNESS, 80, 1, false, false));
            }
            Wound wound = new Wound(mob.getId(), zone, taken);
            for (ServerPlayerEntity player : PlayerLookup.tracking(mob)) {
                ServerPlayNetworking.send(player, wound);
            }
        });
    }

    private static boolean isGunHit(DamageSource source) {
        if (!(source.getAttacker() instanceof LivingEntity shooter)) return false;
        return Registries.ITEM.getId(shooter.getMainHandStack().getItem()).getNamespace().contains("pointblank");
    }

    // Точка попадания восстанавливается по линии взгляда стрелка
    private static int findZone(MobEntity mob, LivingEntity shooter) {
        Vec3d from = shooter.getEyePos();
        Vec3d to = from.add(shooter.getRotationVec(1f).multiply(256));
        Vec3d hit = mob.getBoundingBox().expand(0.3).raycast(from, to).orElse(mob.getBoundingBox().getCenter());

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
