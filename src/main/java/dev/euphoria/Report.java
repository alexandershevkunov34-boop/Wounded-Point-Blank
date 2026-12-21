package dev.euphoria;

import net.minecraft.network.RegistryByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.codec.PacketCodecs;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

/** Клиент стрелка сообщает, где сейчас тело. */
public record Report(int entityId, double x, double y, double z, float yaw, boolean down) implements CustomPayload {
    public static final CustomPayload.Id<Report> ID = new CustomPayload.Id<>(Identifier.of("pb_euphoria", "report"));
    public static final PacketCodec<RegistryByteBuf, Report> CODEC = PacketCodec.tuple(
            PacketCodecs.VAR_INT, Report::entityId, PacketCodecs.DOUBLE, Report::x,
            PacketCodecs.DOUBLE, Report::y, PacketCodecs.DOUBLE, Report::z,
            PacketCodecs.FLOAT, Report::yaw, PacketCodecs.BOOL, Report::down, Report::new);

    @Override
    public CustomPayload.Id<? extends CustomPayload> getId() { return ID; }
}
