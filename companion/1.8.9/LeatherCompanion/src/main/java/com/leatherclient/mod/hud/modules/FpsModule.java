package com.leatherclient.mod.hud.modules;

import com.leatherclient.mod.hud.HudModule;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;

public class FpsModule extends HudModule {

    public FpsModule() {
        super("FPS Counter", 10, 10);
    }

    @Override
    public void render(DrawContext context, net.minecraft.client.render.RenderTickCounter tickCounter) {
        MinecraftClient client = MinecraftClient.getInstance();
        int fps = com.leatherclient.bridge.RenderCompat.getFps(client);
        drawPanel(context, "FPS: " + fps, 0xFFFFFFFF);
    }
    
    @Override
    public void renderDummy(DrawContext context) {
        drawPanel(context, "FPS: 144", 0xFFFFFFFF);
    }
}
