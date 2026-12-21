package dev.euphoria.client;

import dev.euphoria.Wound;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.entity.LivingEntity;

public class EuphoriaClient implements ClientModInitializer {
    public static final int DURATION = 80;
    public record Hit(int zone, float damage, long start) {
        public float age(LivingEntity e, float tickDelta) { return e.getWorld().getTime() - start + tickDelta; }
        public float weight(LivingEntity e, float tickDelta) {
            float age = age(e, tickDelta);
            return Math.max(0, Math.min(1, Math.min(age / 4f, (DURATION - age) / 15f)));
        }
    }
    public static final Map<Integer, Hit> HITS = new HashMap<>();

    public record Mark(int zone, boolean front, float dx, float dy, long start) {}
    public static final Map<Integer, List<Mark>> MARKS = new HashMap<>();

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
            HITS.values().removeIf(h -> world.getTime() - h.start() > DURATION);
            Hit old = HITS.get(wound.entityId());
            float damage = wound.damage();
            if (old != null && old.zone() >= Wound.RLEG && old.damage() >= 6
                    && world.getTime() - old.start() < 50 && damage < 6) return;
            if (old != null && old.zone() == wound.zone() && world.getTime() - old.start() < 40) {
                damage = Math.max(damage, old.damage());
            }
            // очередь из автомата не должна перезапускать анимацию каждый выстрел
            long start = old != null && old.zone() == wound.zone() && world.getTime() - old.start() < 40
                    ? world.getTime() - 4 : world.getTime();
            HITS.put(wound.entityId(), new Hit(wound.zone(), damage, start));
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> { HITS.clear(); MARKS.clear(); });
    }
}
