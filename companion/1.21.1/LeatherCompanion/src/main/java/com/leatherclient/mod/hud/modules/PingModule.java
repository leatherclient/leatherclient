package com.leatherclient.mod.hud.modules;

import com.leatherclient.mod.hud.HudModule;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.network.PlayerListEntry;

public class PingModule extends HudModule {

    public PingModule() {
        super("Ping", 10, 30);
    }

    @Override
    public void render(DrawContext context, net.minecraft.client.render.RenderTickCounter tickCounter) {
        MinecraftClient client = MinecraftClient.getInstance();
        Object player = com.leatherclient.bridge.RenderCompat.getPlayer(client);
        int ping = com.leatherclient.bridge.RenderCompat.getPing(client, player);
        drawPanel(context, "Ping: " + ping + "ms", 0xFFFFFFFF);
    }
    
    @Override
    public void renderDummy(DrawContext context) {
        drawPanel(context, "Ping: 25ms", 0xFFFFFFFF);
    }
}
