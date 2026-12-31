package com.leatherclient.mod.hud.modules;

import com.leatherclient.mod.hud.HudModule;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;

import java.util.List;

public class CrosshairModule extends HudModule {

    @Override
    public boolean isMovable() { return false; } // not a draggable HUD element

    public int color = 0xFFFFFFFF; // White
    public int size = 2; // Pixel scale multiplier
    public boolean[][] grid = new boolean[7][7];

    public CrosshairModule() {
        super("Custom Crosshair", 0, 0); // Position is always center, x/y ignored
        resetToDefault();
    }

    @Override
    protected void defineOptions(List<Option> out) {
        out.add(Option.toggle("attack", "Attack indicator", "Show the vanilla attack cooldown bar under the crosshair.", true));
    }
    
    public void resetToDefault() {
        grid = new boolean[7][7];
        grid[3][1] = true;
        grid[3][2] = true;
        
        grid[3][4] = true;
        grid[3][5] = true;
        
        grid[1][3] = true;
        grid[2][3] = true;
        
        grid[4][3] = true;
        grid[5][3] = true;
    }

    @Override
    public void render(DrawContext context, net.minecraft.client.render.RenderTickCounter tickCounter) {
        MinecraftClient client = MinecraftClient.getInstance();

        int width = com.leatherclient.bridge.RenderCompat.getScaledWidth(client);
        int height = com.leatherclient.bridge.RenderCompat.getScaledHeight(client);
        
        int cx = width / 2;
        int cy = height / 2;

        int totalSize = 7 * size;
        int startX = cx - (totalSize / 2);
        int startY = cy - (totalSize / 2);

        for (int y = 0; y < 7; y++) {
            for (int x = 0; x < 7; x++) {
                if (grid[x][y]) {
                    int px = startX + (x * size);
                    int py = startY + (y * size);
                    com.leatherclient.bridge.RenderCompat.fill(context, px, py, px + size, py + size, color);
                }
            }
        }
        drawAttackIndicator(context, client, cx, cy);
    }

    // The game draws its attack indicator inside the crosshair method we cancel, so it's drawn here instead, in the
    // same place. Plain fills, because the sprite calls differ between versions.
    private void drawAttackIndicator(DrawContext context, MinecraftClient client, int cx, int cy) {
        if (getOption("attack") == 0) return;
        if (client.player == null || !client.options.getPerspective().isFirstPerson()) return;
        if (client.options.getAttackIndicator().getValue() != net.minecraft.client.option.AttackIndicator.CROSSHAIR) return;
        float progress = client.player.getAttackCooldownProgress(0f);
        if (progress >= 1f) return;
        int x = cx - 8, y = cy + 9;
        com.leatherclient.bridge.RenderCompat.fill(context, x, y, x + 16, y + 2, 0xFF3A3A3A);
        com.leatherclient.bridge.RenderCompat.fill(context, x, y, x + Math.round(progress * 16), y + 2, 0xFFFFFFFF);
    }
}
