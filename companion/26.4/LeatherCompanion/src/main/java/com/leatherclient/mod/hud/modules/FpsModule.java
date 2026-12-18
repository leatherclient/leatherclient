package com.leatherclient.mod.hud.modules;

import com.leatherclient.mod.hud.HudModule;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

public class FpsModule extends HudModule {

    public FpsModule() {
        super("FPS Counter", 10, 10);
    }

    @Override
    public void render(GuiGraphicsExtractor context, net.minecraft.client.DeltaTracker tickCounter) {
        Minecraft client = Minecraft.getInstance();
        int fps = com.leatherclient.bridge.RenderCompat.getFps(client);
        drawPanel(context, "FPS: " + fps, 0xFFFFFFFF);
    }
    
    @Override
    public void renderDummy(GuiGraphicsExtractor context) {
        drawPanel(context, "FPS: 144", 0xFFFFFFFF);
    }
}
