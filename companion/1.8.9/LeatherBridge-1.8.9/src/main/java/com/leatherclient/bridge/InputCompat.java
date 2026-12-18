package com.leatherclient.bridge;

import net.minecraft.client.input.Input;

public class InputCompat {

    public static boolean legacyCharTypedSupported() {
        return true;
    }

    public static boolean legacyKeyPressedSupported() {
        return true;
    }

    public static boolean isKeyPressed(int glfwKey) {
        int lwjglKey = KeyBindCompat.mapGlfwToLwjgl2(glfwKey);
        try {
            return org.lwjgl.input.Keyboard.isKeyDown(lwjglKey);
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean isMouseDown(int button) {
        try {
            return org.lwjgl.input.Mouse.isButtonDown(button);
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean isMovingForward(Object input) {
        if (input instanceof Input) {
            return ((Input) input).movementForward > 0.0f;
        }
        return false;
    }

    public interface CharForwarder {
        void onChar(int codepoint, int modifiers);
    }

    public interface KeyForwarder {
        void onKey(int key, int scancode, int action, int modifiers);
    }

    public static void installCharFallback(long windowHandle, CharForwarder forwarder) {
    }

    public static void installKeyFallback(long windowHandle, KeyForwarder forwarder) {
    }
}
