package com.leatherclient.mod.hud.modules;

import com.mojang.blaze3d.platform.InputConstants;
import com.leatherclient.mod.hud.HudModule;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.Options;
import net.minecraft.client.KeyMapping;

public class KeystrokesModule extends HudModule {

    private static final java.util.Map<String, Integer> WIDTH_CACHE = new java.util.HashMap<>();

    public KeystrokesModule() {
        super("Keystrokes", 10, 40);
    }

    @Override
    public void render(GuiGraphicsExtractor context, net.minecraft.client.DeltaTracker tickCounter) {
        Minecraft client = Minecraft.getInstance();
        Options options = com.leatherclient.bridge.RenderCompat.getOptions(client);

        int x = getX();
        int y = getY();
        int size = 20;
        int gap = 2;

        KeyMapping forward = (options != null) ? options.keyUp : null;
        KeyMapping left = (options != null) ? options.keyLeft : null;
        KeyMapping back = (options != null) ? options.keyDown : null;
        KeyMapping right = (options != null) ? options.keyRight : null;
        KeyMapping attack = (options != null) ? options.keyAttack : null;
        KeyMapping use = (options != null) ? options.keyUse : null;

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
    public void renderDummy(GuiGraphicsExtractor context) {
        render(context, null);
    }

    // Three 20px keys and two 2px gaps each way; keys draw themselves, so nothing reports this through drawBackground.
    @Override
    public int boundsW() { return 64; }

    @Override
    public int boundsH() { return 64; }

    private void drawKey(GuiGraphicsExtractor context, KeyMapping keyBinding, int x, int y, int width, String name) {
        Minecraft client = Minecraft.getInstance();
        boolean pressed = com.leatherclient.bridge.KeyBindCompat.isPressed(keyBinding);
        if (!pressed) {
            if ("W".equals(name)) pressed = com.leatherclient.bridge.InputCompat.isKeyPressed(InputConstants.KEY_W);
            else if ("A".equals(name)) pressed = com.leatherclient.bridge.InputCompat.isKeyPressed(InputConstants.KEY_A);
            else if ("S".equals(name)) pressed = com.leatherclient.bridge.InputCompat.isKeyPressed(InputConstants.KEY_S);
            else if ("D".equals(name)) pressed = com.leatherclient.bridge.InputCompat.isKeyPressed(InputConstants.KEY_D);
            else if ("LMB".equals(name)) pressed = com.leatherclient.bridge.InputCompat.isMouseDown(0);
            else if ("RMB".equals(name)) pressed = com.leatherclient.bridge.InputCompat.isMouseDown(1);
        }

        int bgColor = pressed ? 0x88FFFFFF : 0x88000000;
        int textColor = pressed ? 0xFF000000 : 0xFFFFFFFF;

        if (!com.leatherclient.mod.config.LeatherConfig.isSuperDuperFastMode()) {
            com.leatherclient.bridge.RenderCompat.fill(context, x, y, x + width, y + 20, bgColor);
        }

        int textWidth = WIDTH_CACHE.computeIfAbsent(name, n -> com.leatherclient.bridge.RenderCompat.getStringWidth(client.font, n));
        com.leatherclient.mod.util.TextUtil.drawTextWithShadow(context, client.font, name, x + (width - textWidth) / 2, y + 6, textColor);
    }
}
