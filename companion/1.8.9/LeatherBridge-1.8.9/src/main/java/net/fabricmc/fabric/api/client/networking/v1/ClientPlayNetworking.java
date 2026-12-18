package net.fabricmc.fabric.api.client.networking.v1;

import net.minecraft.client.MinecraftClient;
import net.minecraft.network.packet.CustomPayload;

public class ClientPlayNetworking {
    public static class Context {
        public MinecraftClient client() {
            return MinecraftClient.getInstance();
        }
    }

    @FunctionalInterface
    public interface PlayChannelHandler<T extends CustomPayload> {
        void receive(T payload, Context context);
    }

    public static <T extends CustomPayload> void registerGlobalReceiver(Object id, PlayChannelHandler<T> handler) {}
    public static void registerGlobalReceiver(Object id, Object handler) {}
    public static void send(Object payload) {}
}
