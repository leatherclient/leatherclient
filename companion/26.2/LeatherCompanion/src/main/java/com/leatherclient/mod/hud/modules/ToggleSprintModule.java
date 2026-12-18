package com.leatherclient.mod.hud.modules;

import com.leatherclient.bridge.InputCompat;
import com.leatherclient.mod.hud.HudModule;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

public class ToggleSprintModule extends HudModule {

    @Override
    public boolean isMovable() { return false; } // not a draggable HUD element

    public ToggleSprintModule() {
        super("Toggle Sprint", 10, 150);
    }

    @Override
    public void tick(Minecraft client) {
        if (!isEnabled()) return;
        try {
            Object player = com.leatherclient.bridge.RenderCompat.getPlayer(client);
            if (player == null) return;
            net.minecraft.client.Options options = com.leatherclient.bridge.RenderCompat.getOptions(client);
            if (options != null && options.keySprint != null) {
                options.keySprint.setDown(true);
            }
        } catch (Throwable ignored) {}
    }

    @Override
    public void render(GuiGraphicsExtractor context, net.minecraft.client.DeltaTracker tickCounter) {
        if (!isEnabled()) return;
        Minecraft client = Minecraft.getInstance();
        Object player = com.leatherclient.bridge.RenderCompat.getPlayer(client);
        if (player == null) return;
        
        drawPanel(context, "[Sprinting (Toggled)]", 0xFFFFFFFF);
    }

    @Override
    public void renderDummy(GuiGraphicsExtractor context) {
        drawPanel(context, "[Sprinting (Toggled)]", 0xFFFFFFFF);
    }
}
