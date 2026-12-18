package com.leatherclient.mod.hud.modules;

import com.leatherclient.mod.hud.HudModule;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.item.ItemStack;

public class DurabilityModule extends HudModule {
    public DurabilityModule() {
        super("Durability", 10, 250);
    }

    @Override
    public void render(DrawContext context, RenderTickCounter tickCounter) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (client.player == null) return;
        String info = com.leatherclient.bridge.EntityCompat.getArmorInfo(client.player.getMainHandStack());

        if (info != null) {
            drawPanel(context, info, 0xFF55FF55);
        }
    }

    @Override
    public void renderDummy(DrawContext context) {
        drawPanel(context, "1247/1561", 0xFF55FF55);
    }

    private static int color(float ratio) {
        if (ratio > 0.5f) return 0xFF55FF55;
        if (ratio > 0.2f) return 0xFFFFFF00;
        return 0xFFFF5555;
    }
}
