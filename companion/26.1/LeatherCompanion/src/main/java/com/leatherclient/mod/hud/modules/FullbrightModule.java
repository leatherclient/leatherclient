package com.leatherclient.mod.hud.modules;

import com.leatherclient.mod.hud.HudModule;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.List;

public class FullbrightModule extends HudModule {

    @Override
    public boolean isMovable() { return false; } // not a draggable HUD element
    private Double originalGamma = null;

    public FullbrightModule() {
        super("Fullbright", 0, 0); 
    }

    @Override
    protected void defineOptions(List<Option> out) {
        out.add(Option.stepper("level", "Brightness", "Gamma strength while active.", 100, 10, 100, 10, "%"));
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
            com.leatherclient.bridge.RenderCompat.setGamma(client, getOption("level") / 100.0);
        } else {
            if (originalGamma != null) {
                com.leatherclient.bridge.RenderCompat.setGamma(client, originalGamma);
                originalGamma = null;
            }
        }
    }
}
