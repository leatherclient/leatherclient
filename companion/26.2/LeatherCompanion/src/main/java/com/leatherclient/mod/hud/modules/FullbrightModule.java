package com.leatherclient.mod.hud.modules;

import com.leatherclient.mod.hud.HudModule;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

public class FullbrightModule extends HudModule {

    @Override
    public boolean isMovable() { return false; } // not a draggable HUD element
    private Double originalGamma = null;

    public FullbrightModule() {
        super("Fullbright", 0, 0); 
    }

    @Override
    public void render(GuiGraphicsExtractor context, net.minecraft.client.DeltaTracker tickCounter) {}
    
    @Override
    public void renderDummy(GuiGraphicsExtractor context) {}

    @Override
    public void tick(Minecraft client) {
        if (isEnabled()) {
            if (originalGamma == null) {
                originalGamma = com.leatherclient.bridge.RenderCompat.getGamma(client);
            }
            com.leatherclient.bridge.RenderCompat.setGamma(client, 1.0); // 26.x caps Brightness at 1.0
        } else {
            if (originalGamma != null) {
                com.leatherclient.bridge.RenderCompat.setGamma(client, originalGamma);
                originalGamma = null;
            }
        }
    }
}
