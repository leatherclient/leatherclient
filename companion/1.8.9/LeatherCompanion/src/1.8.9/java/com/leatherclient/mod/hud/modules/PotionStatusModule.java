package com.leatherclient.mod.hud.modules;

import com.leatherclient.mod.hud.HudModule;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;

public class PotionStatusModule extends HudModule {
    public PotionStatusModule() {
        super("Potion Status", 10, 150);
    }

    @Override
    public void render(DrawContext context, net.minecraft.client.render.RenderTickCounter tickCounter) {
        MinecraftClient client = MinecraftClient.getInstance();
        Object player = com.leatherclient.bridge.RenderCompat.getPlayer(client);
        if (player == null) return;
        java.util.List<String> effects = com.leatherclient.bridge.EntityCompat.getActivePotionStrings(player);
        if (effects.isEmpty()) return;

        int currentY = getY() + 3;
        drawBackground(context, 135, effects.size() * 16 + 4);
        for (String label : effects) {
            com.leatherclient.bridge.RenderCompat.fill(context, getX() + 5, currentY + 2, getX() + 15, currentY + 12, 0xFF8B5CF6);
            com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.textRenderer, label, getX() + 20, currentY + 3, 0xFFFFFFFF);
            currentY += 16;
        }
    }

    @Override
    public void renderDummy(DrawContext context) {
        MinecraftClient client = MinecraftClient.getInstance();
        drawBackground(context, 135, 36);
        int y = getY() + 4;
        com.leatherclient.bridge.RenderCompat.fill(context, getX() + 5, y + 1, getX() + 17, y + 13, 0xFF3B82F6);
        com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.textRenderer, "Speed II: 1:30", getX() + 21, y + 3, 0xFFFFFFFF);
        y += 16;
        com.leatherclient.bridge.RenderCompat.fill(context, getX() + 5, y + 1, getX() + 17, y + 13, 0xFFEF4444);
        com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.textRenderer, "Strength: 0:45", getX() + 21, y + 3, 0xFFFFFFFF);
    }
}
