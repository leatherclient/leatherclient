package com.leatherclient.mod.hud.modules;

import com.leatherclient.mod.hud.HudModule;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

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
        int currentY = getY();
        for (int i = 3; i >= 0; i--) {
            if (!(armor[i] instanceof ItemStack stack) || stack.isEmpty()) continue;
            int maxDamage = stack.getMaxDamage();
            String text = "";
            int color = 0xFFFFFFFF;
            if (maxDamage > 0) {
                int remaining = maxDamage - stack.getDamage();
                text = remaining + "/" + maxDamage;
                float ratio = (float) remaining / maxDamage;
                color = ratio > 0.5f ? 0xFF00FF00 : ratio > 0.2f ? 0xFFFFFF00 : 0xFFFF0000;
            } else if (stack.getCount() > 1) {
                text = "x" + stack.getCount();
            }
            com.leatherclient.bridge.RenderCompat.drawItem(context, stack, getX() + 1, currentY + 1);
            com.leatherclient.bridge.RenderCompat.drawItemInSlot(context, client.textRenderer, stack, getX() + 1, currentY + 1);
            if (!text.isEmpty()) {
                com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.textRenderer, text, getX() + 20, currentY + 5, color);
            }
            currentY += 20;
        }
    }

    @Override
    public void renderDummy(DrawContext context) {
        MinecraftClient client = MinecraftClient.getInstance();
        int currentY = getY();
        String[] dummyNames = {"Helmet: 360/360", "Chest: 520/528", "Legs: 480/495", "Boots: 410/429"};
        int[] colors = {0xFF00FF00, 0xFF00FF00, 0xFFFFFF00, 0xFF00FF00};

        drawBackground(context, 100, 4 * 20);

        for (int i = 0; i < 4; i++) {
            com.leatherclient.bridge.RenderCompat.fill(context, getX() + 4, currentY + 4, getX() + 16, currentY + 16, 0xFF3B82F6);
            com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.textRenderer, dummyNames[i], getX() + 20, currentY + 5, colors[i]);
            currentY += 20;
        }
    }
}
