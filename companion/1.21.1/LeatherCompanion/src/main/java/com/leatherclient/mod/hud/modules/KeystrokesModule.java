package com.leatherclient.mod.hud.modules;

import com.leatherclient.mod.hud.HudModule;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.option.GameOptions;
import net.minecraft.client.option.KeyBinding;

import java.util.List;

public class KeystrokesModule extends HudModule {

    private static final java.util.Map<String, Integer> WIDTH_CACHE = new java.util.HashMap<>();

    public KeystrokesModule() {
        super("Keystrokes", 10, 40);
    }

    @Override
    protected void defineOptions(List<Option> out) {
        out.add(Option.stepper("size", "Key size", "Width and height of each key.", 20, 14, 30, 2, "px"));
        out.add(Option.stepper("gap", "Key gap", "Space between keys.", 2, 1, 6, 1, "px"));
        out.add(Option.toggle("mouse", "Show mouse buttons", "Draw LMB and RMB below WASD.", true));
    }

    private int keySize() {
        return getOption("size");
    }

    private int keyGap() {
        return getOption("gap");
    }

    private boolean showMouse() {
        return getOption("mouse") != 0;
    }

    @Override
    public void render(DrawContext context, net.minecraft.client.render.RenderTickCounter tickCounter) {
        MinecraftClient client = MinecraftClient.getInstance();
        GameOptions options = com.leatherclient.bridge.RenderCompat.getOptions(client);

        int x = getX();
        int y = getY();
        int size = keySize();
        int gap = keyGap();

        KeyBinding forward = (options != null) ? options.forwardKey : null;
        KeyBinding left = (options != null) ? options.leftKey : null;
        KeyBinding back = (options != null) ? options.backKey : null;
        KeyBinding right = (options != null) ? options.rightKey : null;
        KeyBinding attack = (options != null) ? options.attackKey : null;
        KeyBinding use = (options != null) ? options.useKey : null;

        drawKey(context, forward, x + size + gap, y, size, size, "W");
        drawKey(context, left, x, y + size + gap, size, size, "A");
        drawKey(context, back, x + size + gap, y + size + gap, size, size, "S");
        drawKey(context, right, x + (size + gap) * 2, y + size + gap, size, size, "D");

        if (showMouse()) {
            int mouseWidth = (size * 3 + gap * 2 - gap) / 2;
            drawKey(context, attack, x, y + (size + gap) * 2, mouseWidth, size, "LMB");
            drawKey(context, use, x + mouseWidth + gap, y + (size + gap) * 2, mouseWidth, size, "RMB");
        }
    }

    @Override
    public void renderDummy(DrawContext context) {
        render(context, null);
    }

    @Override
    public int boundsW() {
        return keySize() * 3 + keyGap() * 2;
    }

    @Override
    public int boundsH() {
        return showMouse() ? (keySize() + keyGap()) * 3 : (keySize() + keyGap()) * 2;
    }

    private void drawKey(DrawContext context, KeyBinding keyBinding, int x, int y, int width, int height, String name) {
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

        boolean backgrounds = !com.leatherclient.mod.config.LeatherConfig.isSuperDuperFastMode()
                && com.leatherclient.mod.config.LeatherConfig.isHudBackgrounds() && getOption(OPT_BG) != 0;
        int bgColor = styledBackgroundColor();
        if (pressed) bgColor = (bgColor & 0xFF000000) | (~bgColor & 0xFFFFFF);
        if (backgrounds) {
            com.leatherclient.mod.util.RoundedUtil.drawRoundedRect(context, x, y, width, height, styledCornerRadius(), bgColor);
        }

        int textWidth = WIDTH_CACHE.computeIfAbsent(name, n -> com.leatherclient.bridge.RenderCompat.getStringWidth(client.textRenderer, n));
        drawStyledText(context, client.textRenderer, name, x + (width - textWidth) / 2, y + (height - 8) / 2,
                pressed && backgrounds ? 0xFF000000 : 0xFFFFFFFF);
    }
}
