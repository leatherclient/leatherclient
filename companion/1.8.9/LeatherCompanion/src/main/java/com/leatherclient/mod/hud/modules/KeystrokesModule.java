package com.leatherclient.mod.hud.modules;

import com.leatherclient.mod.hud.HudModule;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.option.GameOptions;
import net.minecraft.client.option.KeyBinding;

public class KeystrokesModule extends HudModule {

    private static final java.util.Map<String, Integer> WIDTH_CACHE = new java.util.HashMap<>();

    public KeystrokesModule() {
        super("Keystrokes", 10, 40);
    }

    @Override
    public void render(DrawContext context, net.minecraft.client.render.RenderTickCounter tickCounter) {
        MinecraftClient client = MinecraftClient.getInstance();
        GameOptions options = com.leatherclient.bridge.RenderCompat.getOptions(client);

        int x = getX();
        int y = getY();
        int size = 20;
        int gap = 2;

        KeyBinding forward = (options != null) ? options.forwardKey : null;
        KeyBinding left = (options != null) ? options.leftKey : null;
        KeyBinding back = (options != null) ? options.backKey : null;
        KeyBinding right = (options != null) ? options.rightKey : null;
        KeyBinding attack = (options != null) ? options.attackKey : null;
        KeyBinding use = (options != null) ? options.useKey : null;

        // W, A, S, D
        drawKey(context, forward, x + size + gap, y, size, "W");
        drawKey(context, left, x, y + size + gap, size, "A");
        drawKey(context, back, x + size + gap, y + size + gap, size, "S");
        drawKey(context, right, x + (size + gap) * 2, y + size + gap, size, "D");

        // Mouse buttons
        int mouseWidth = (size * 3 + gap * 2 - gap) / 2;
        drawKey(context, attack, x, y + (size + gap) * 2, mouseWidth, "LMB");
        drawKey(context, use, x + mouseWidth + gap, y + (size + gap) * 2, mouseWidth, "RMB");
    }

    @Override
    public void renderDummy(DrawContext context) {
        render(context, null);
    }

    // Three 20px keys and two 2px gaps each way; keys draw themselves, so nothing reports this through drawBackground.
    @Override
    public int boundsW() { return 64; }

    @Override
    public int boundsH() { return 64; }

    private void drawKey(DrawContext context, KeyBinding keyBinding, int x, int y, int width, String name) {
        MinecraftClient client = MinecraftClient.getInstance();
        boolean pressed = com.leatherclient.bridge.KeyBindCompat.isPressed(keyBinding);
        if (!pressed) {
            if ("W".equals(name)) pressed = com.leatherclient.bridge.InputCompat.isKeyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_W);
            else if ("A".equals(name)) pressed = com.leatherclient.bridge.InputCompat.isKeyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_A);
            else if ("S".equals(name)) pressed = com.leatherclient.bridge.InputCompat.isKeyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_S);
            else if ("D".equals(name)) pressed = com.leatherclient.bridge.InputCompat.isKeyPressed(org.lwjgl.glfw.GLFW.GLFW_KEY_D);
            else if ("LMB".equals(name)) pressed = com.leatherclient.bridge.InputCompat.isMouseDown(0);
            else if ("RMB".equals(name)) pressed = com.leatherclient.bridge.InputCompat.isMouseDown(1);
        }

        int bgColor = pressed ? 0x88FFFFFF : 0x88000000;
        int textColor = pressed ? 0xFF000000 : 0xFFFFFFFF;

        if (!com.leatherclient.mod.config.LeatherConfig.isSuperDuperFastMode()) {
            com.leatherclient.bridge.RenderCompat.fill(context, x, y, x + width, y + 20, bgColor);
        }

        int textWidth = WIDTH_CACHE.computeIfAbsent(name, n -> com.leatherclient.bridge.RenderCompat.getStringWidth(client.textRenderer, n));
        com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.textRenderer, name, x + (width - textWidth) / 2, y + 6, textColor);
    }
}
