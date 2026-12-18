package com.leatherclient.mod.hud.modules;

import com.leatherclient.mod.hud.HudModule;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.BlockPos;

public class CoordinatesModule extends HudModule {
    public CoordinatesModule() {
        super("Coordinates", 10, 70);
    }

    @Override
    public void render(GuiGraphicsExtractor context, net.minecraft.client.DeltaTracker tickCounter) {
        Minecraft client = Minecraft.getInstance();
        Object player = com.leatherclient.bridge.RenderCompat.getPlayer(client);
        if (player == null) return;
        
        int x = (int) Math.floor(com.leatherclient.bridge.EntityCompat.getX(player));
        int y = (int) Math.floor(com.leatherclient.bridge.EntityCompat.getY(player));
        int z = (int) Math.floor(com.leatherclient.bridge.EntityCompat.getZ(player));
        drawPanel(context, "[Leather] XYZ: " + x + ", " + y + ", " + z, 0xFFFFFFFF);
    }

    @Override
    public void renderDummy(GuiGraphicsExtractor context) {
        drawPanel(context, "[Leather] XYZ: 100, 64, -200", 0xFFFFFFFF);
    }
}
