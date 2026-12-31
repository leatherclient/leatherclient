package com.leatherclient.mod.hud.modules;

import com.leatherclient.mod.hud.HudModule;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.List;

public class ZoomModule extends HudModule {

    @Override
    public boolean isMovable() { return false; } // not a draggable HUD element
    private Integer originalFov = null;

    public ZoomModule() {
        super("Zoom", 0, 0);
    }

    @Override
    protected void defineOptions(List<Option> out) {
        out.add(Option.toggle("hold", "Hold to zoom", "Hold the key to zoom; off switches it on and off.", true));
        out.add(Option.stepper("fov", "Zoom FOV", "Field of view while zoomed.", 30, 10, 90, 5, "\u00B0"));
    }

    @Override
    public void render(GuiGraphicsExtractor context, net.minecraft.client.DeltaTracker tickCounter) {}
    
    @Override
    public void renderDummy(GuiGraphicsExtractor context) {}

    @Override
    public void tick(Minecraft client) {
        if (getKeybind() > 0 && client.gui.screen() == null) {
            boolean isKeyPressed = com.leatherclient.bridge.InputCompat.isKeyPressed(getKeybind());
            if (getOption("hold") != 0) {
                setEnabled(isKeyPressed);
            }
        }
        
        if (isEnabled()) {
            if (originalFov == null) {
                originalFov = (int) com.leatherclient.bridge.RenderCompat.getFov(client);
            }
            com.leatherclient.bridge.RenderCompat.setFov(client, getOption("fov"));
        } else {
            if (originalFov != null) {
                com.leatherclient.bridge.RenderCompat.setFov(client, (double) originalFov);
                originalFov = null;
            }
        }
    }
}
