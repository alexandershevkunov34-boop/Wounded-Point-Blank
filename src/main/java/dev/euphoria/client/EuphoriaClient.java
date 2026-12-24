package dev.euphoria.client;

import dev.euphoria.Downed;
import dev.euphoria.Posture;
import dev.euphoria.Wound;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import java.util.Map;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.entity.LivingEntity;
import net.minecraft.util.math.Vec3d;

public class EuphoriaClient implements ClientModInitializer {
    public static final int DURATION = 80;
    public record Hit(int zone, float damage, long start, boolean front) {
        public float age(LivingEntity e, float tickDelta) { return e.getWorld().getTime() - start + tickDelta; }
        public float weight(LivingEntity e, float tickDelta) {
            float age = age(e, tickDelta);
            return Math.max(0, Math.min(1, Math.min(age / 4f, (DURATION - age) / 15f)));
        }
    }
    public static final Map<Integer, Hit> HITS = new HashMap<>();

    public static final class Mark {
        final int zone;
        final boolean front;
        final float dx, dy;
        final long start;
        public boolean artery;
        public float acc, last = -1; // накопленная длина подтёка, время последнего обновления
        public java.util.List<float[]> pts; // путь подтёка в координатах части тела

        Mark(int zone, boolean front, float dx, float dy, long start) {
            this.zone = zone; this.front = front; this.dx = dx; this.dy = dy; this.start = start;
        }
        public int zone() { return zone; }
        public boolean front() { return front; }
        public float dx() { return dx; }
        public float dy() { return dy; }
        public long start() { return start; }
    }
    public static final Map<Integer, List<Mark>> MARKS = new HashMap<>();

    /** Тело как перевёрнутый маятник: тяжесть валит, мышцы держат. Градусы. */
    public static final class Balance {
        float back, side, prevBack, prevSide, vBack, vSide;
        float strength = 1, pain;
        int limp, zone;
        public float back(float t) { return prevBack + (back - prevBack) * t; }
        public float side(float t) { return prevSide + (side - prevSide) * t; }
        void hurt(boolean down, int zone, float damage) {
            this.zone = zone;
            pain = Math.min(1.5f, pain + 0.5f + Math.min(damage, 10) * 0.05f);
            strength = down ? 0 : Math.min(strength, 0.75f);
            if (down) {
                limp = 30;
                vBack += vBack >= 0 ? 4 : -4;
            }
        }
        boolean step() {
            prevBack = back; prevSide = side;
            if (limp > 0) limp--; else strength += (1 - strength) * 0.045f;
            pain *= 0.975f;
            vBack += 3.2f * (float) Math.sin(Math.toRadians(back)) - 0.12f * strength * back - 0.22f * vBack;
            vSide += 3.2f * (float) Math.sin(Math.toRadians(side)) - 0.12f * strength * side - 0.22f * vSide;
            back += vBack;
            side = Math.max(-35, Math.min(35, side + vSide));
            if (Math.abs(back) > 85) { // удар о землю
                back = Math.copySign(85, back);
                vBack *= -0.25f;
            }
            return strength > 0.98f && pain < 0.03f && Math.abs(back) + Math.abs(vBack) + Math.abs(side) < 0.3f;
        }
    }
    public static final Map<Integer, Balance> BALANCE = new HashMap<>();

    @Override
    public void onInitializeClient() {
        ClientPlayNetworking.registerGlobalReceiver(Wound.ID, (wound, context) -> {
            var world = context.client().world;
            if (world == null) return;
            long now = world.getTime();
            MARKS.values().forEach(list -> list.removeIf(m -> now - m.start() > 1200));
            MARKS.values().removeIf(List::isEmpty);
            List<Mark> marks = MARKS.computeIfAbsent(wound.entityId(), id -> new ArrayList<>());
            if (marks.size() >= 6) marks.remove(0);
            marks.add(new Mark(wound.zone(), wound.front(),
                    ((wound.point() & 0xFFFF) / 256 - 100) / 100f, ((wound.point() & 0xFFFF) % 256 - 100) / 100f, now));
            Balance balance = BALANCE.computeIfAbsent(wound.entityId(), id -> new Balance());
            float push = 3 + Math.min(wound.damage(), 10) * 0.6f;
            balance.vBack += wound.front() ? push : -push;
            int zone = wound.zone();
            double angle = Math.toRadians(wound.point() >> 17 & 511);
            Vec3d shot = new Vec3d(-Math.sin(angle), 0, Math.cos(angle)); // куда летела пуля
            marks.get(marks.size() - 1).artery = Blood.hit(world, wound.entityId(), zone, wound.front(), wound.damage(), (wound.point() >> 16 & 1) == 1, shot);
            Skeleton.hit(wound.entityId(), zone, wound.front(), wound.damage(),
                    context.client().player != null && context.client().player.getId() == wound.shooter(), shot);
            balance.hurt(wound.damage() >= 100, zone, wound.damage() >= 100 ? 10 : wound.damage());
            boolean rightSide = zone == Wound.RARM || zone == Wound.RLEG || zone == Wound.RFRONT;
            balance.vSide += zone <= Wound.TORSO ? (float) (Math.random() - 0.5) * 3 : (rightSide ? -3 : 3);
            HITS.values().removeIf(h -> world.getTime() - h.start() > DURATION);
            Hit old = HITS.get(wound.entityId());
            float damage = wound.damage();
            if (old != null && old.zone() >= Wound.RLEG && old.damage() >= 100
                    && world.getTime() - old.start() < 50 && damage < 100) return;
            if (old != null && old.zone() == wound.zone() && world.getTime() - old.start() < 40) {
                damage = Math.max(damage, old.damage());
            }
            // очередь из автомата не должна перезапускать анимацию каждый выстрел
            long start = old != null && old.zone() == wound.zone() && world.getTime() - old.start() < 40
                    ? world.getTime() - 4 : world.getTime();
            HITS.put(wound.entityId(), new Hit(wound.zone(), damage, start, wound.front()));
        });
        ClientPlayNetworking.registerGlobalReceiver(Posture.ID, (posture, context) -> {
            if (context.client().world != null
                    && context.client().world.getEntityById(posture.entityId()) instanceof LivingEntity e) {
                ((Downed) e).euphoria$setDown(posture.down());
            }
        });
        net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents.AFTER_ENTITIES.register(Blood::render);
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.isPaused()) return;
            BALANCE.values().removeIf(Balance::step);
            if (client.world != null) {
                Skeleton.tickAll(client.world);
                Blood.tick(client.world);
            }
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> { HITS.clear(); MARKS.clear(); BALANCE.clear(); Springs.clear(); Skeleton.clear(); Blood.clear(); });
    }
}
