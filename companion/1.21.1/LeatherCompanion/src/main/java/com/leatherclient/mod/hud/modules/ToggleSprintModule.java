package com.leatherclient.mod.hud.modules;

import com.leatherclient.bridge.InputCompat;
import com.leatherclient.mod.hud.HudModule;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;

public class ToggleSprintModule extends HudModule {

    @Override
    public boolean isMovable() { return false; } // not a draggable HUD element

    public ToggleSprintModule() {
        super("Toggle Sprint", 10, 150);
    }

    @Override
    public void tick(MinecraftClient client) {
        if (!isEnabled()) return;
        try {
            Object player = com.leatherclient.bridge.RenderCompat.getPlayer(client);
            if (player == null) return;
            net.minecraft.client.option.GameOptions options = com.leatherclient.bridge.RenderCompat.getOptions(client);
            if (options != null && options.sprintKey != null) {
                options.sprintKey.setPressed(true);
            }
        } catch (Throwable ignored) {}
    }

    @Override
    public void render(DrawContext context, net.minecraft.client.render.RenderTickCounter tickCounter) {
        if (!isEnabled()) return;
        MinecraftClient client = MinecraftClient.getInstance();
        Object player = com.leatherclient.bridge.RenderCompat.getPlayer(client);
        if (player == null) return;
        
        drawPanel(context, "[Sprinting (Toggled)]", 0xFFFFFFFF);
    }

    @Override
    public void renderDummy(DrawContext context) {
        drawPanel(context, "[Sprinting (Toggled)]", 0xFFFFFFFF);
    }
}
