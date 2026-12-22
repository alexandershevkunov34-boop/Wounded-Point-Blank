package dev.euphoria;

import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

public record Wound(int entityId, int zone, float damage, boolean front, int shooter, int point) implements CustomPayload {
    public static final int HEAD = 0, TORSO = 1, RARM = 2, LARM = 3, RLEG = 4, LLEG = 5, RFRONT = 6, LFRONT = 7;
    public static final CustomPayload.Id<Wound> ID = new CustomPayload.Id<>(Identifier.of("pb_euphoria", "wound"));
    public static final PacketCodec<RegistryByteBuf, Wound> CODEC = PacketCodec.tuple(
            PacketCodecs.VAR_INT, Wound::entityId,
            PacketCodecs.VAR_INT, Wound::zone,
            PacketCodecs.FLOAT, Wound::damage,
            PacketCodecs.BOOL, Wound::front,
            PacketCodecs.VAR_INT, Wound::shooter,
            PacketCodecs.VAR_INT, Wound::point,
            Wound::new);

    @Override
    public CustomPayload.Id<? extends CustomPayload> getId() { return ID; }
}
