package net.fabricmc.fabric.api.client.message.v1;

public class ClientSendMessageEvents {
    @FunctionalInterface
    public interface AllowChat {
        boolean allowSend(String message);
    }

    public static final DummyEvent CHAT = new DummyEvent();
    public static final DummyEvent ALLOW_CHAT = new DummyEvent();

    public static class DummyEvent {
        public void register(Object handler) {}
        public void register(AllowChat handler) {}
    }
}
