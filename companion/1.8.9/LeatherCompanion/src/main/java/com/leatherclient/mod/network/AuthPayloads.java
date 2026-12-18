package com.leatherclient.mod.network;

import net.minecraft.network.PacketByteBuf;
import net.minecraft.network.codec.PacketCodec;
import net.minecraft.network.packet.CustomPayload;
import net.minecraft.util.Identifier;

public class AuthPayloads {
    public static final class AuthReqPayload implements CustomPayload {
        private final byte[] data;
        public static final Id<AuthReqPayload> ID = new Id<>(com.leatherclient.bridge.RenderCompat.textureIdentifier("leather", "auth_req"));
        public static final PacketCodec<PacketByteBuf, AuthReqPayload> CODEC = CustomPayload.codecOf(AuthReqPayload::write, AuthReqPayload::new);

        public AuthReqPayload(byte[] data) {
            this.data = data;
        }

        private AuthReqPayload(PacketByteBuf buf) {
            this(readAllBytes(buf));
        }

        public byte[] data() {
            return data;
        }

        private static byte[] readAllBytes(PacketByteBuf buf) {
            byte[] bytes = new byte[buf.readableBytes()];
            buf.readBytes(bytes);
            return bytes;
        }

        public void write(PacketByteBuf buf) {
            buf.writeBytes(data);
        }

        @Override
        public Id<? extends CustomPayload> getId() {
            return ID;
        }
    }

    public static final class AuthResPayload implements CustomPayload {
        private final byte[] data;
        public static final Id<AuthResPayload> ID = new Id<>(com.leatherclient.bridge.RenderCompat.textureIdentifier("leather", "auth_res"));
        public static final PacketCodec<PacketByteBuf, AuthResPayload> CODEC = CustomPayload.codecOf(AuthResPayload::write, AuthResPayload::new);

        public AuthResPayload(byte[] data) {
            this.data = data;
        }

        private AuthResPayload(PacketByteBuf buf) {
            this(readAllBytes(buf));
        }

        public byte[] data() {
            return data;
        }

        private static byte[] readAllBytes(PacketByteBuf buf) {
            byte[] bytes = new byte[buf.readableBytes()];
            buf.readBytes(bytes);
            return bytes;
        }

        public void write(PacketByteBuf buf) {
            buf.writeBytes(data);
        }

        @Override
        public Id<? extends CustomPayload> getId() {
            return ID;
        }
    }
}
