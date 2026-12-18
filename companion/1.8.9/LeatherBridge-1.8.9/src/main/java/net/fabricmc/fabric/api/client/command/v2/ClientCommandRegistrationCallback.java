package net.fabricmc.fabric.api.client.command.v2;

import com.mojang.brigadier.CommandDispatcher;

@FunctionalInterface
public interface ClientCommandRegistrationCallback {
    void register(CommandDispatcher<Object> dispatcher, Object registryAccess);

    public static class DummyEvent {
        public void register(ClientCommandRegistrationCallback listener) {}
    }
    public static final DummyEvent EVENT = new DummyEvent();
}
