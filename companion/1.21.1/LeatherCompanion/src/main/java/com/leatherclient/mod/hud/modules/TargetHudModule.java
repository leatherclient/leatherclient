package com.leatherclient.mod.hud.modules;

import com.leatherclient.mod.hud.HudModule;
import com.leatherclient.mod.util.PvPTracker;
import com.leatherclient.mod.util.TextUtil;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.render.RenderTickCounter;
import net.minecraft.entity.LivingEntity;

public class TargetHudModule extends HudModule {
    private static final int WIDTH = 118;
    private static final int HEIGHT = 34;

    public TargetHudModule() {
        super("Target HUD", 10, 150);
    }

    @Override
    public void render(DrawContext context, RenderTickCounter tickCounter) {
        LivingEntity target = PvPTracker.getLastTarget();
        if (target == null) return;

        MinecraftClient client = MinecraftClient.getInstance();
        Object player = com.leatherclient.bridge.RenderCompat.getPlayer(client);
        if (player == null) return;

        float maxHealth = Math.max(target.getMaxHealth(), 1.0f);
        float ratio = Math.min(Math.max(target.getHealth() / maxHealth, 0.0f), 1.0f);
        String name = "Player";
        try {
            Object n = target.getName();
            if (n != null) {
                name = com.leatherclient.bridge.TextCompat.asString(n);
            }
        } catch (Throwable ignored) {}

        drawCard(
            context,
            client,
            name,
            target.getHealth(),
            ratio,
            (float) com.leatherclient.bridge.EntityCompat.distance(player, target)
        );
    }

    @Override
    public void renderDummy(DrawContext context) {
        drawCard(context, MinecraftClient.getInstance(), "Notch", 14.0f, 0.7f, 3.2f);
    }

    private void drawCard(DrawContext context, MinecraftClient client, String name, float health, float ratio, float distance) {
        drawBackground(context, WIDTH, HEIGHT);

        TextUtil.drawTextWithShadow(context, client.textRenderer, name, getX() + 5, getY() + 4, 0xFFFFFFFF);

        int barX = getX() + 5;
        int barY = getY() + 16;
        int barWidth = WIDTH - 10;

        com.leatherclient.bridge.RenderCompat.fill(context, barX, barY, barX + barWidth, barY + 4, 0xFF303030);
        com.leatherclient.bridge.RenderCompat.fill(context, barX, barY, barX + (int) (barWidth * ratio), barY + 4, healthColor(ratio));

        String stats = round(health, 10.0) + "hp  " + round(distance, 10.0) + "m";
        TextUtil.drawTextWithShadow(context, client.textRenderer, stats, getX() + 5, getY() + 23, 0xFFAAAAAA);
    }

    private static int healthColor(float ratio) {
        if (ratio > 0.5f) return 0xFF55FF55;
        if (ratio > 0.25f) return 0xFFFFAA00;
        return 0xFFFF5555;
    }

    private static double round(double value, double scale) {
        return Math.round(value * scale) / scale;
    }
}
