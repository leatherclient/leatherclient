package com.leatherclient.mod.hud.modules;

import com.leatherclient.mod.hud.HudModule;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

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
        if (!isEnabled() || getOption("hud") == 0) return;
        Minecraft client = Minecraft.getInstance();
        Object player = com.leatherclient.bridge.RenderCompat.getPlayer(client);
        if (player == null) return;
        
        drawPanel(context, "[Sprinting (Toggled)]", 0xFFFFFFFF);
    }

    @Override
    public void renderDummy(GuiGraphicsExtractor context) {
        if (getOption("hud") != 0) drawPanel(context, "[Sprinting (Toggled)]", 0xFFFFFFFF);
    }
}
