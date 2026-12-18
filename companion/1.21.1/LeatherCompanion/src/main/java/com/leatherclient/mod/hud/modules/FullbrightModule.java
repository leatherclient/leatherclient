package com.leatherclient.mod.hud.modules;

import com.leatherclient.mod.hud.HudModule;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;

public class FullbrightModule extends HudModule {

    @Override
    public boolean isMovable() { return false; } // not a draggable HUD element
    private Double originalGamma = null;

    public FullbrightModule() {
        super("Fullbright", 0, 0); 
    }

    @Override
    public void render(DrawContext context, net.minecraft.client.render.RenderTickCounter tickCounter) {}
    
    @Override
    public void renderDummy(DrawContext context) {}

    @Override
    public void tick(MinecraftClient client) {
        if (isEnabled()) {
            if (originalGamma == null) {
                originalGamma = com.leatherclient.bridge.RenderCompat.getGamma(client);
            }
            com.leatherclient.bridge.RenderCompat.setGamma(client, 100.0);
        } else {
            if (originalGamma != null) {
                com.leatherclient.bridge.RenderCompat.setGamma(client, originalGamma);
                originalGamma = null;
            }
        }
    }
}
