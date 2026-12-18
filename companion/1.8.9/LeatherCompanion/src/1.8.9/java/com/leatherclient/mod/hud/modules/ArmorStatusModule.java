package com.leatherclient.mod.hud.modules;

import com.leatherclient.mod.hud.HudModule;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;

public class ArmorStatusModule extends HudModule {
    public ArmorStatusModule() {
        super("Armor Status", 10, 90);
    }

    @Override
    public void render(DrawContext context, net.minecraft.client.render.RenderTickCounter tickCounter) {
        MinecraftClient client = MinecraftClient.getInstance();
        Object player = com.leatherclient.bridge.RenderCompat.getPlayer(client);
        if (player == null) return;
        Object[] armor = com.leatherclient.bridge.EntityCompat.getPlayerArmor(player);
        int pieces = 0;
        for (Object stack : armor) if (stack != null) pieces++;
        if (pieces == 0) return;

        drawBackground(context, 110, pieces * 18 + 4);
        int y = getY() + 2;
        String[] names = {"Boots", "Legs", "Chest", "Helmet"};
        for (int i = 3; i >= 0; i--) {
            String info = com.leatherclient.bridge.EntityCompat.getArmorInfo(armor[i]);
            if (info == null) continue;
            com.leatherclient.bridge.RenderCompat.fill(context, getX() + 2, y + 2, getX() + 14, y + 14, 0xFF3B82F6);
            com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.textRenderer, names[i] + ": " + info, getX() + 18, y + 4, 0xFF00FF00);
            y += 18;
        }
    }

    @Override
    public void renderDummy(DrawContext context) {
        MinecraftClient client = MinecraftClient.getInstance();
        String[] names = {"Helmet: 360/360", "Chest: 520/528", "Legs: 480/495", "Boots: 410/429"};
        int[] colors = {0xFF00FF00, 0xFF00FF00, 0xFFFFFF00, 0xFF00FF00};
        int y = getY();
        drawBackground(context, 100, 80);
        for (int i = 0; i < names.length; i++) {
            com.leatherclient.bridge.RenderCompat.fill(context, getX() + 4, y + 4, getX() + 16, y + 16, 0xFF3B82F6);
            com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.textRenderer, names[i], getX() + 20, y + 5, colors[i]);
            y += 20;
        }
    }
}
