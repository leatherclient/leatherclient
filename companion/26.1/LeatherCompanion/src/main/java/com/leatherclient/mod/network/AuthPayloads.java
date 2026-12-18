package com.leatherclient.mod.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

public class AuthPayloads {
    public static final class AuthReqPayload implements CustomPacketPayload {
        private final byte[] data;
        public static final Type<AuthReqPayload> ID = new Type<>(com.leatherclient.bridge.RenderCompat.textureIdentifier("leather", "auth_req"));
        public static final StreamCodec<RegistryFriendlyByteBuf, AuthReqPayload> CODEC = CustomPacketPayload.codec(AuthReqPayload::write, AuthReqPayload::new);

        public AuthReqPayload(byte[] data) {
            this.data = data;
        }

        private AuthReqPayload(RegistryFriendlyByteBuf buf) {
            this(readAllBytes(buf));
        }

        public byte[] data() {
            return data;
        }

        private static byte[] readAllBytes(RegistryFriendlyByteBuf buf) {
            byte[] bytes = new byte[buf.readableBytes()];
            buf.readBytes(bytes);
            return bytes;
        }

        public void write(RegistryFriendlyByteBuf buf) {
            buf.writeBytes(data);
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return ID;
        }
    }

    public static final class AuthResPayload implements CustomPacketPayload {
        private final byte[] data;
        public static final Type<AuthResPayload> ID = new Type<>(com.leatherclient.bridge.RenderCompat.textureIdentifier("leather", "auth_res"));
        public static final StreamCodec<RegistryFriendlyByteBuf, AuthResPayload> CODEC = CustomPacketPayload.codec(AuthResPayload::write, AuthResPayload::new);

        public AuthResPayload(byte[] data) {
            this.data = data;
        }

        private AuthResPayload(RegistryFriendlyByteBuf buf) {
            this(readAllBytes(buf));
        }

        public byte[] data() {
            return data;
        }

        private static byte[] readAllBytes(RegistryFriendlyByteBuf buf) {
            byte[] bytes = new byte[buf.readableBytes()];
            buf.readBytes(bytes);
            return bytes;
        }

        public void write(RegistryFriendlyByteBuf buf) {
            buf.writeBytes(data);
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return ID;
        }
    }
}
