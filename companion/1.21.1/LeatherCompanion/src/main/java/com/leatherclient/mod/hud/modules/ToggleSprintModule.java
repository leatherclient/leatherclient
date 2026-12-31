package com.leatherclient.mod.hud.modules;

import com.leatherclient.mod.hud.HudModule;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;

import java.util.List;

public class ToggleSprintModule extends HudModule {

    public ToggleSprintModule() {
        super("Toggle Sprint", 10, 150);
    }

    @Override
    protected void defineOptions(List<Option> out) {
        out.add(Option.toggle("hud", "Show sprint HUD", "Draw the sprinting status label.", true));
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
        if (!isEnabled() || getOption("hud") == 0) return;
        MinecraftClient client = MinecraftClient.getInstance();
        Object player = com.leatherclient.bridge.RenderCompat.getPlayer(client);
        if (player == null) return;
        
        drawPanel(context, "[Sprinting (Toggled)]", 0xFFFFFFFF);
    }

    @Override
    public void renderDummy(DrawContext context) {
        if (getOption("hud") != 0) drawPanel(context, "[Sprinting (Toggled)]", 0xFFFFFFFF);
    }
}
