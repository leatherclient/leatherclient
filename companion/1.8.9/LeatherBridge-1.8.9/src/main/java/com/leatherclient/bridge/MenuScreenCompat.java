package com.leatherclient.bridge;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;

/** Implements modern menu callbacks on the legacy screen's no-argument constructor. */
public class MenuScreenCompat extends Screen {
    protected MenuScreenCompat(String title) { super(); }
    public void render(DrawContext context, int x, int y, float delta) {}
    public boolean mouseScrolled(double x, double y, double horizontal, double vertical) { return false; }
    public boolean charTyped(char character, int modifiers) { return false; }
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (key == 256) { close(); return true; }
        return false;
    }
    public void close() { MinecraftClient.getInstance().openScreen(null); }
    public boolean shouldPauseGame() { return false; }
}
