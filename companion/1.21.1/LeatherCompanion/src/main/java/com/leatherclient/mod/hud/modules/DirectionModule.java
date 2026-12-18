package com.leatherclient.mod.hud.modules;

import com.leatherclient.mod.hud.HudModule;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.math.Direction;

public class DirectionModule extends HudModule {
    public DirectionModule() {
        super("Direction", 10, 110);
    }

    @Override
    public void render(DrawContext context, net.minecraft.client.render.RenderTickCounter tickCounter) {
        MinecraftClient client = MinecraftClient.getInstance();
        Object player = com.leatherclient.bridge.RenderCompat.getPlayer(client);
        if (player == null) return;
        
        float yaw = (com.leatherclient.bridge.EntityCompat.getYaw(player) % 360.0f + 360.0f) % 360.0f;
        int quadrant = Math.round(yaw / 90.0f) % 4;
        String facing;
        switch (quadrant) {
            case 0: facing = "South"; break;
            case 1: facing = "West"; break;
            case 2: facing = "North"; break;
            case 3: facing = "East"; break;
            default: facing = "South"; break;
        }
        
        String text = "[Leather] Facing: " + facing;
        drawPanel(context, text, 0xFFFFFFFF);
    }

    @Override
    public void renderDummy(DrawContext context) {
        drawPanel(context, "[Leather] Facing: North", 0xFFFFFFFF);
    }
}
