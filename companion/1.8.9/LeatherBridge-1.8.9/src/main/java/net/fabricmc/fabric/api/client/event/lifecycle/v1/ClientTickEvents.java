package net.fabricmc.fabric.api.client.event.lifecycle.v1;

import net.minecraft.client.MinecraftClient;
import java.util.concurrent.CopyOnWriteArrayList;

public class ClientTickEvents {
    public interface EndTick {
        void onEndTick(MinecraftClient client);
    }

    /** Real event bus - replaces the previous no-op DummyEvent. */
    public static class Event {
        private final CopyOnWriteArrayList<EndTick> listeners = new CopyOnWriteArrayList<>();

        public void register(EndTick listener) {
            if (listener != null) listeners.add(listener);
        }

        // Accept Object so existing LeatherCompanionClient.register(new EndTick(){...}) still compiles
        public void register(Object listener) {
            if (listener instanceof EndTick) listeners.add((EndTick) listener);
        }

        /** Call once per game tick from MinecraftClientMixin. */
        public void invoker(MinecraftClient client) {
            for (EndTick listener : listeners) {
                try { listener.onEndTick(client); } catch (Throwable ignored) {}
            }
        }
    }

    public static final Event END_CLIENT_TICK = new Event();
}

