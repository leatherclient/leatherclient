package com.leatherclient.mod.mixin;

import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Screen.class)
public abstract class ScreenMixin {
    @Inject(method = {"keyPressed", "method_1024"}, at = @At("HEAD"), cancellable = true, require = 0)
    private void onKeyPressed189(char character, int code, CallbackInfo ci) {
        Screen screen = (Screen) (Object) this;
        if (!(screen instanceof com.leatherclient.bridge.MenuScreenCompat)) return;
        com.leatherclient.bridge.MenuScreenCompat menu = (com.leatherclient.bridge.MenuScreenCompat) screen;
        int glfwKey = com.leatherclient.bridge.KeyBindCompat.mapLwjgl2ToGlfw(code);
        int modifiers = 0;
        try {
            if (org.lwjgl.input.Keyboard.isKeyDown(29) || org.lwjgl.input.Keyboard.isKeyDown(157)) modifiers |= 2;
            if (org.lwjgl.input.Keyboard.isKeyDown(42) || org.lwjgl.input.Keyboard.isKeyDown(54)) modifiers |= 1;
            if (org.lwjgl.input.Keyboard.isKeyDown(56) || org.lwjgl.input.Keyboard.isKeyDown(184)) modifiers |= 4;
        } catch (Throwable ignored) {}

        boolean handled = false;
        try {
            handled = menu.keyPressed(glfwKey, code, modifiers);
        } catch (Throwable ignored) {}
        if (!handled && character >= 32 && character != 127) {
            try {
                handled = menu.charTyped(character, modifiers);
            } catch (Throwable ignored) {}
        }
        if (handled) ci.cancel();
    }
}
