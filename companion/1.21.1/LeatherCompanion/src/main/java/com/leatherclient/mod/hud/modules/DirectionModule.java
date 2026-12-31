package com.leatherclient.mod.hud.modules;

import com.leatherclient.mod.hud.HudModule;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;

import java.util.List;

public class DirectionModule extends HudModule {
    public DirectionModule() {
        super("Direction", 10, 110);
    }

    @Override
    protected void defineOptions(List<Option> out) {
        out.add(Option.choice("format", "Format", "Full label, direction name, or axis.", 0, "Full", "Direction", "Axis"));
        out.add(Option.toggle("yaw", "Show yaw", "Add the exact yaw angle.", false));
    }

    private String format(float yaw) {
        float wrapped = (yaw % 360.0f + 360.0f) % 360.0f;
        int quadrant = Math.round(wrapped / 90.0f) % 4;
        String facing;
        String axis;
        switch (quadrant) {
            case 0: facing = "South"; axis = "Z+"; break;
            case 1: facing = "West"; axis = "X-"; break;
            case 2: facing = "North"; axis = "Z-"; break;
            case 3: facing = "East"; axis = "X+"; break;
            default: facing = "South"; axis = "Z+"; break;
        }
        String mode = getOption("format") == 1 ? facing : getOption("format") == 2 ? axis : "[Leather] Facing: " + facing;
        return getOption("yaw") != 0 ? mode + " (" + Math.round(wrapped) + " deg)" : mode;
    }

    @Override
    public void render(DrawContext context, net.minecraft.client.render.RenderTickCounter tickCounter) {
        MinecraftClient client = MinecraftClient.getInstance();
        Object player = com.leatherclient.bridge.RenderCompat.getPlayer(client);
        if (player == null) return;

        drawPanel(context, format(com.leatherclient.bridge.EntityCompat.getYaw(player)), 0xFFFFFFFF);
    }

    @Override
    public void renderDummy(DrawContext context) {
        drawPanel(context, format(180f), 0xFFFFFFFF);
    }
}
