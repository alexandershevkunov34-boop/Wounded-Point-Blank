package dev.euphoria;

import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/** Сервер говорит клиентам, лежит ли моб (для хитбокса). */
public record Posture(int entityId, boolean down) implements CustomPayload {
    public static final CustomPayload.Id<Posture> ID = new CustomPayload.Id<>(Identifier.of("pb_euphoria", "posture"));
    public static final PacketCodec<RegistryByteBuf, Posture> CODEC = PacketCodec.tuple(
            PacketCodecs.VAR_INT, Posture::entityId, PacketCodecs.BOOL, Posture::down, Posture::new);

    @Override
    public CustomPayload.Id<? extends CustomPayload> getId() { return ID; }
}
