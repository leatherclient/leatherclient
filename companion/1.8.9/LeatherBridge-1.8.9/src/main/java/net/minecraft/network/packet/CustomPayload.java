package net.minecraft.network.packet;

import net.minecraft.util.Identifier;
import net.minecraft.network.codec.PacketCodec;

public interface CustomPayload {
    public Id<? extends CustomPayload> getId();

    default byte[] data() {
        return new byte[0];
    }

    public static class Id<T extends CustomPayload> {
        private final Identifier id;
        public Id(Identifier id) { this.id = id; }
        public Identifier id() { return id; }
    }

    @FunctionalInterface
    public interface Encoder<B, T> {
        void encode(T value, B buf);
    }

    @FunctionalInterface
    public interface Decoder<B, T> {
        T decode(B buf);
    }

    public static <B, T> PacketCodec<B, T> codecOf(Encoder<B, T> encoder, Decoder<B, T> decoder) {
        return new PacketCodec<B, T>() {};
    }
}
