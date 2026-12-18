package net.fabricmc.fabric.api.client.networking.v1;

public class ClientPlayConnectionEvents {
    @FunctionalInterface
    public interface Join {
        void onPlayReady(Object handler, Object sender, Object client);
    }
    @FunctionalInterface
    public interface Disconnect {
        void onPlayDisconnect(Object handler, Object client);
    }

    public static class JoinEvent {
        public void register(Join listener) {}
    }
    public static class DisconnectEvent {
        public void register(Disconnect listener) {}
    }

    public static final JoinEvent JOIN = new JoinEvent();
    public static final DisconnectEvent DISCONNECT = new DisconnectEvent();
}
