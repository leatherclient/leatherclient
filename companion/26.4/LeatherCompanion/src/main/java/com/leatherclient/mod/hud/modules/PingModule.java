package com.leatherclient.mod.hud.modules;

import com.leatherclient.mod.hud.HudModule;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.PlayerInfo;

public class PingModule extends HudModule {

    public PingModule() {
        super("Ping", 10, 30);
    }

    @Override
    public void render(GuiGraphicsExtractor context, net.minecraft.client.DeltaTracker tickCounter) {
        Minecraft client = Minecraft.getInstance();
        Object player = com.leatherclient.bridge.RenderCompat.getPlayer(client);
        int ping = com.leatherclient.bridge.RenderCompat.getPing(client, player);
        drawPanel(context, "Ping: " + ping + "ms", 0xFFFFFFFF);
    }
    
    @Override
    public void renderDummy(GuiGraphicsExtractor context) {
        drawPanel(context, "Ping: 25ms", 0xFFFFFFFF);
    }
}
