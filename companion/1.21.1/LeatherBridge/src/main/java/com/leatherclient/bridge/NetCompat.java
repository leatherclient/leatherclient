package com.leatherclient.bridge;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;

// The CustomPayload/PacketCodec networking API is post-1.20.5 and has already been reshaped
// more than once. Centralizes the registration boilerplate every custom payload repeats.
public class NetCompat {

    public static byte[] readAllBytes(PacketByteBuf buf) {
        byte[] bytes = new byte[buf.readableBytes()];
        buf.readBytes(bytes);
        return bytes;
    }

    public static <T extends CustomPayload> void registerS2C(CustomPayload.Id<T> id, PacketCodec<? super PacketByteBuf, T> codec) {
        PayloadTypeRegistry.playS2C().register(id, codec);
    }

    public static <T extends CustomPayload> void registerC2S(CustomPayload.Id<T> id, PacketCodec<? super PacketByteBuf, T> codec) {
        PayloadTypeRegistry.playC2S().register(id, codec);
    }
}
