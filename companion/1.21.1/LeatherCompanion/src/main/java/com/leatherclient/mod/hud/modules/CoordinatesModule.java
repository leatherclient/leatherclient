package com.leatherclient.mod.hud.modules;

import com.leatherclient.mod.hud.HudModule;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import java.util.List;

public class CoordinatesModule extends HudModule {
    public CoordinatesModule() {
        super("Coordinates", 10, 70);
    }

    @Override
    protected void defineOptions(List<Option> out) {
        out.add(Option.choice("format", "Format", "How the coordinates are laid out.", 0, "Detailed", "Compact", "Minimal"));
    }

    private String format(int x, int y, int z) {
        switch (getOption("format")) {
            case 1: return x + ", " + y + ", " + z;
            case 2: return "XYZ " + x + " " + y + " " + z;
            default: return "[Leather] XYZ: " + x + ", " + y + ", " + z;
        }
    }

    @Override
    public void render(DrawContext context, net.minecraft.client.render.RenderTickCounter tickCounter) {
        MinecraftClient client = MinecraftClient.getInstance();
        Object player = com.leatherclient.bridge.RenderCompat.getPlayer(client);
        if (player == null) return;
        
        int x = (int) Math.floor(com.leatherclient.bridge.EntityCompat.getX(player));
        int y = (int) Math.floor(com.leatherclient.bridge.EntityCompat.getY(player));
        int z = (int) Math.floor(com.leatherclient.bridge.EntityCompat.getZ(player));
        drawPanel(context, format(x, y, z), 0xFFFFFFFF);
    }

    @Override
    public void renderDummy(DrawContext context) {
        drawPanel(context, format(100, 64, -200), 0xFFFFFFFF);
    }
}
