package dev.euphoria.client;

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

    public record Mark(int zone, boolean front, float dx, float dy, long start) {}
    public static final Map<Integer, List<Mark>> MARKS = new HashMap<>();

    /** Тело как маятник: толчки складываются, пружина мышц возвращает равновесие. */
    public static final class Balance {
        float back, side, prevBack, prevSide, vBack, vSide;
        public float back(float t) { return prevBack + (back - prevBack) * t; }
        public float side(float t) { return prevSide + (side - prevSide) * t; }
        boolean step() {
            prevBack = back; prevSide = side;
            vBack += -0.12f * back - 0.28f * vBack;
            vSide += -0.12f * side - 0.28f * vSide;
            back = Math.max(-35, Math.min(35, back + vBack));
            side = Math.max(-25, Math.min(25, side + vSide));
            return Math.abs(back) + Math.abs(vBack) + Math.abs(side) + Math.abs(vSide) < 0.05f;
        }
    }
    public static final Map<Integer, Balance> BALANCE = new HashMap<>();

    @Override
    public void onInitializeClient() {
        ClientPlayNetworking.registerGlobalReceiver(Wound.ID, (wound, context) -> {
            var world = context.client().world;
            if (world == null) return;
            long now = world.getTime();
            MARKS.values().forEach(list -> list.removeIf(m -> now - m.start() > 600));
            MARKS.values().removeIf(List::isEmpty);
            List<Mark> marks = MARKS.computeIfAbsent(wound.entityId(), id -> new ArrayList<>());
            if (marks.size() >= 6) marks.remove(0);
            marks.add(new Mark(wound.zone(), wound.front(),
                    (float) Math.random() * 2 - 1, (float) Math.random() * 2 - 1, now));
            Balance balance = BALANCE.computeIfAbsent(wound.entityId(), id -> new Balance());
            float push = 3 + Math.min(wound.damage(), 10) * 0.6f;
            balance.vBack += wound.front() ? push : -push;
            int zone = wound.zone();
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
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (!client.isPaused()) BALANCE.values().removeIf(Balance::step);
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> { HITS.clear(); MARKS.clear(); BALANCE.clear(); Springs.clear(); });
    }
}
