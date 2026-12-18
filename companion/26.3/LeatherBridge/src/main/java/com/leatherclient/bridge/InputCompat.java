package com.leatherclient.bridge;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

// Screen/ParentElement's charTyped/keyPressed dispatch moved from raw (char,int)/(int,int,int)
// parameters to CharInput/KeyInput records somewhere between 1.21.8 and 1.21.9 - a type that
// doesn't exist in the 1.21.1 mappings this project compiles against, so a mod screen can't
// implement the new shape the way KeyBindCompat/TextCompat implement whichever *game* API shape
// is present (this is the reverse direction: the GAME calls INTO the mod, so there's no method to
// reflectively probe-and-invoke - a compiled class simply has no override for a descriptor it was
// never compiled against, and the JVM never dispatches to it).
//
// On 1.21.x that was bypassed by chaining onto the raw GLFW callbacks. 26.4 runs on SDL, and the
// window no longer exposes settable key callbacks, so the fallback has nothing to hook: the mod's
// screens implement the modern KeyEvent/CharacterEvent overrides directly instead. The install
// methods are kept (no-ops) so callers don't need a version check of their own.
public class InputCompat {

    private static Boolean legacyCharTyped;
    private static Boolean legacyKeyPressed;

    public static boolean legacyCharTypedSupported() {
        if (legacyCharTyped == null) {
            legacyCharTyped = hasMethod("net.minecraft.client.gui.screens.Screen", "charTyped", char.class, int.class);
        }
        return legacyCharTyped;
    }

    public static boolean legacyKeyPressedSupported() {
        if (legacyKeyPressed == null) {
            legacyKeyPressed = hasMethod("net.minecraft.client.gui.screens.Screen", "keyPressed", int.class, int.class, int.class);
        }
        return legacyKeyPressed;
    }

    private static boolean hasMethod(String className, String name, Class<?>... paramTypes) {
        try {
            Class.forName(className).getMethod(name, paramTypes);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    // Input's forward-movement state was a flat "float movementForward" field through 1.21.1.
    // Some later release folded it into a nested PlayerInput record of booleans instead
    // ("playerInput" field, boolean forward() accessor). Reflect for whichever shape the running
    // client actually has - a mod compiled against 1.21.1 mappings GETFIELDs movementForward
    // directly and NoSuchFieldErrors the moment that field is gone.
    public static boolean isMovingForward(Object input) {
        if (input == null) return false;
        try {
            Field movementForward = input.getClass().getField("movementForward");
            return movementForward.getFloat(input) > 0.0f;
        } catch (Throwable ignored) {
        }
        try {
            Field playerInputField = input.getClass().getField("playerInput");
            Object playerInput = playerInputField.get(input);
            Method forward = playerInput.getClass().getMethod("forward");
            return (boolean) forward.invoke(playerInput);
        } catch (Throwable ignored) {
        }
        return false;
    }

    public interface CharForwarder {
        void onChar(int codepoint, int modifiers);
    }

    public interface KeyForwarder {
        void onKey(int key, int scancode, int action, int modifiers);
    }

    // 26.4 is SDL-based and the window no longer hands out settable GLFW callbacks. Screens that
    // need raw typing implement KeyEvent/CharacterEvent overrides instead, so there is nothing to
    // install here.
    public static void installCharFallback(long windowHandle, CharForwarder forwarder) {
    }

    public static void installKeyFallback(long windowHandle, KeyForwarder forwarder) {
    }

    // Key codes are InputConstants values (SDL scancodes on 26.4). Callers pass the same
    // constants the game's own KeyMappings use, so this matches what the keybind settings show.
    public static boolean isKeyPressed(int key) {
        try {
            return InputConstants.isKeyDown(key);
        } catch (Throwable t) {
            return false;
        }
    }

    // 26.4 dropped MouseHandler's isLeftPressed-style getters (the SDL event only carries the
    // active button), so ask SDL for the current button mask directly. Callers keep the old
    // GLFW numbering: 0 = left, 1 = right, 2 = middle.
    public static boolean isMouseDown(int button) {
        try {
            int mask = org.lwjgl.sdl.SDLMouse.SDL_GetMouseState(null, null);
            int bit = switch (button) {
                case 0 -> org.lwjgl.sdl.SDLMouse.SDL_BUTTON_LMASK;
                case 1 -> org.lwjgl.sdl.SDLMouse.SDL_BUTTON_RMASK;
                case 2 -> org.lwjgl.sdl.SDLMouse.SDL_BUTTON_MMASK;
                default -> 0;
            };
            return (mask & bit) != 0;
        } catch (Throwable t) {
            return false;
        }
    }
}
