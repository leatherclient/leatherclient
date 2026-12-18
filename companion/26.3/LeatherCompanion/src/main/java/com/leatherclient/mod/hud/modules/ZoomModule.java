package com.leatherclient.mod.hud.modules;

import com.leatherclient.mod.hud.HudModule;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import com.mojang.blaze3d.platform.InputConstants;

public class ZoomModule extends HudModule {

    @Override
    public boolean isMovable() { return false; } // not a draggable HUD element
    private Integer originalFov = null;
    public boolean holdToZoom = true; // Default to hold-to-zoom (stops the second key is released)

    public ZoomModule() {
        super("Zoom", 0, 0); 
    }

    @Override
    public void render(GuiGraphicsExtractor context, net.minecraft.client.DeltaTracker tickCounter) {}
    
    @Override
    public void renderDummy(GuiGraphicsExtractor context) {}

    @Override
    public void tick(Minecraft client) {
        if (getKeybind() > 0 && client.gui.screen() == null) {
            boolean isKeyPressed = com.leatherclient.bridge.InputCompat.isKeyPressed(getKeybind());
            if (holdToZoom) {
                setEnabled(isKeyPressed);
            }
        }
        
        if (isEnabled()) {
            if (originalFov == null) {
                originalFov = (int) com.leatherclient.bridge.RenderCompat.getFov(client);
            }
            com.leatherclient.bridge.RenderCompat.setFov(client, 30.0);
        } else {
            if (originalFov != null) {
                com.leatherclient.bridge.RenderCompat.setFov(client, (double) originalFov);
                originalFov = null;
            }
        }
    }
}
