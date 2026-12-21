package dev.euphoria;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.entity.MovementType;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.Vec3d;

/** Пока тело в рэгдолле, моб не ходит сам, а следует за телом. */
public final class Holds {
    private static final class Hold {
        UUID owner;
        Vec3d start;
        int silent;
        boolean reported;
    }
    private static final Map<MobEntity, Hold> HOLDS = new HashMap<>();

    public static void start(MobEntity mob, UUID owner) {
        Hold hold = HOLDS.computeIfAbsent(mob, m -> new Hold());
        hold.owner = owner;
        hold.start = mob.getPos();
        hold.silent = 0;
    }

    /** Мобом уже управляет тело с клиента. */
    public static boolean driven(MobEntity mob) {
        Hold hold = HOLDS.get(mob);
        return hold != null && hold.reported;
    }

    public static void register() {
        PayloadTypeRegistry.playS2C().register(Posture.ID, Posture.CODEC);
        PayloadTypeRegistry.playC2S().register(Report.ID, Report.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Report.ID, (report, context) -> {
            if (!(context.player().getServerWorld().getEntityById(report.entityId()) instanceof MobEntity mob)) return;
            Hold hold = HOLDS.get(mob);
            // принимаем только от стрелка и только правдоподобные перемещения
            if (hold == null || !mob.isAlive() || !hold.owner.equals(context.player().getUuid())) return;
            Vec3d to = new Vec3d(report.x(), report.y(), report.z());
            if (!Double.isFinite(to.lengthSquared()) || !Float.isFinite(report.yaw())) return;
            Vec3d delta = to.subtract(mob.getPos());
            if (to.distanceTo(hold.start) > 16) return;
            // большой разрыв догоняется постепенно, а не отбрасывается
            if (delta.length() > 0.5) delta = delta.normalize().multiply(0.5);
            hold.silent = 0;
            hold.reported = true;
            mob.move(MovementType.SELF, delta); // move не пускает сквозь стены
            mob.setVelocity(Vec3d.ZERO);
            mob.setYaw(report.yaw());
            mob.setBodyYaw(report.yaw());
            mob.setHeadYaw(report.yaw());
            mob.velocityModified = true;
            setDown(mob, report.down());
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> HOLDS.entrySet().removeIf(entry -> {
            MobEntity mob = entry.getKey();
            if (!mob.isAlive() || mob.isRemoved() || ++entry.getValue().silent > 40) {
                if (entry.getValue().reported && mob.isAlive()) { // после подъёма ещё долго ковыляет
                    mob.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOWNESS, 300, 2, false, false));
                }
                setDown(mob, false);
                return true;
            }
            mob.getNavigation().stop();
            return false;
        }));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> HOLDS.clear());
    }

    private static void setDown(MobEntity mob, boolean down) {
        Downed body = (Downed) mob;
        if (body.euphoria$isDown() == down) return;
        body.euphoria$setDown(down);
        for (ServerPlayerEntity player : PlayerLookup.tracking(mob)) {
            ServerPlayNetworking.send(player, new Posture(mob.getId(), down));
        }
    }
}
