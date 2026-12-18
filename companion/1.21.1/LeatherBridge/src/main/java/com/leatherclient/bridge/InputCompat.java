package com.leatherclient.bridge;

import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWCharModsCallback;
import org.lwjgl.glfw.GLFWCharModsCallbackI;
import org.lwjgl.glfw.GLFWKeyCallback;
import org.lwjgl.glfw.GLFWKeyCallbackI;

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
// Bypasses the whole churn instead of chasing it: chains onto the raw GLFW char/key callbacks,
// one layer below every Mojang Screen/Keyboard/Input rewrite, since GLFW's C callback shape is
// fixed by LWJGL and isn't Mojang's to change. Only installed as a fallback when the legacy
// dispatch shape is confirmed missing, so versions where it still works (like 1.21.1) are
// untouched.
public class InputCompat {

    private static Boolean legacyCharTyped;
    private static Boolean legacyKeyPressed;

    public static boolean legacyCharTypedSupported() {
        if (legacyCharTyped == null) {
            legacyCharTyped = hasMethod("net.minecraft.client.gui.screen.Screen", "charTyped", char.class, int.class);
        }
        return legacyCharTyped;
    }

    public static boolean legacyKeyPressedSupported() {
        if (legacyKeyPressed == null) {
            legacyKeyPressed = hasMethod("net.minecraft.client.gui.screen.Screen", "keyPressed", int.class, int.class, int.class);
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

    // Calls through to whatever callback GLFW already had installed (vanilla's own dispatch)
    // first, so normal gameplay and vanilla chat typing are unaffected, then forwards the raw
    // event to the fallback too.
    public static void installCharFallback(long windowHandle, CharForwarder forwarder) {
        try {
            // The callback needs to reference "whatever was previously installed", but that's the
            // very value glfwSetCharModsCallback is about to return - a plain local can't be read
            // by a lambda defined inside its own initializer (definite-assignment analysis can't
            // see that the lambda body only ever runs later, on a future GLFW poll). A one-element
            // holder sidesteps the circularity: the array reference is effectively final at lambda
            // creation time, only its contents get filled in afterward.
            GLFWCharModsCallback[] previous = new GLFWCharModsCallback[1];
            previous[0] = GLFW.glfwSetCharModsCallback(windowHandle, (window, codepoint, mods) -> {
                try {
                    GLFWCharModsCallbackI prev = previous[0];
                    if (prev != null) prev.invoke(window, codepoint, mods);
                } catch (Throwable ignored) {
                }
                try {
                    forwarder.onChar(codepoint, mods);
                } catch (Throwable ignored) {
                }
            });
        } catch (Throwable t) {
            System.out.println("[LeatherBridge] InputCompat.installCharFallback threw: " + t);
        }
    }

    public static void installKeyFallback(long windowHandle, KeyForwarder forwarder) {
        try {
            GLFWKeyCallback[] previous = new GLFWKeyCallback[1];
            previous[0] = GLFW.glfwSetKeyCallback(windowHandle, (window, key, scancode, action, mods) -> {
                try {
                    GLFWKeyCallbackI prev = previous[0];
                    if (prev != null) prev.invoke(window, key, scancode, action, mods);
                } catch (Throwable ignored) {
                }
                try {
                    forwarder.onKey(key, scancode, action, mods);
                } catch (Throwable ignored) {
                }
            });
        } catch (Throwable t) {
            System.out.println("[LeatherBridge] InputCompat.installKeyFallback threw: " + t);
        }
    }

    public static boolean isKeyPressed(int glfwKey) {
        try {
            long window = net.minecraft.client.MinecraftClient.getInstance().getWindow().getHandle();
            return org.lwjgl.glfw.GLFW.glfwGetKey(window, glfwKey) == org.lwjgl.glfw.GLFW.GLFW_PRESS;
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean isMouseDown(int button) {
        try {
            long window = net.minecraft.client.MinecraftClient.getInstance().getWindow().getHandle();
            return org.lwjgl.glfw.GLFW.glfwGetMouseButton(window, button) == org.lwjgl.glfw.GLFW.GLFW_PRESS;
        } catch (Throwable t) {
            return false;
        }
    }
}
