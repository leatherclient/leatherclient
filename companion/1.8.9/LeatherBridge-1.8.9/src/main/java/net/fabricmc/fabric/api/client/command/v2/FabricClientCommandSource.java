package net.fabricmc.fabric.api.client.command.v2;

public interface FabricClientCommandSource {
    void sendFeedback(Object text);
    void sendError(Object text);
}
