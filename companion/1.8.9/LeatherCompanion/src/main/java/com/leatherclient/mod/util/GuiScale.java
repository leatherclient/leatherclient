package com.leatherclient.mod.util;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;

import java.lang.reflect.Method;

// Draws DrawContext content at a scale other than the GUI scale. The matrix stack changed type between
// MatrixStack (1.21.1) and Matrix3x2fStack (1.21.11), so it's driven by reflection; if anything about it
// isn't found, push() returns false and callers just draw at GUI scale like before.
public final class GuiScale {
    private GuiScale() {}

    private static boolean resolved, ok;
    private static Method getMatrices, push, pop, scale3, scale2;

    private static void resolve(DrawContext ctx) {
        if (resolved) return;
        resolved = true;
        try {
            getMatrices = find(ctx.getClass(), 0, "method_51448", "getMatrices");
            Object stack = getMatrices.invoke(ctx);
            Class<?> c = stack.getClass();
            push = find(c, 0, "method_22903", "push", "pushMatrix");
            pop = find(c, 0, "method_22909", "pop", "popMatrix");
            scale3 = find(c, 3, "method_22905", "scale");
            if (scale3 == null || scale3.getParameterTypes()[0] != float.class) scale3 = null;
            scale2 = find(c, 2, "scale");
            if (scale2 != null && scale2.getParameterTypes()[0] != float.class) scale2 = null;
            ok = getMatrices != null && push != null && pop != null && (scale3 != null || scale2 != null);
        } catch (Throwable t) {
            ok = false;
        }
    }

    private static Method find(Class<?> c, int params, String... names) {
        for (String n : names) {
            for (Method m : c.getMethods()) {
                if (m.getName().equals(n) && m.getParameterCount() == params) return m;
            }
        }
        return null;
    }

    private static Method scaleFactor;

    // Real framebuffer pixels per GUI unit (the GUI scale), or 1 if unknown. Window.getScaleFactor() returns a
    // double on 1.21.1 but an int on 1.21.11, so a direct call fails there; read it by reflection instead.
    public static float guiScale() {
        try {
            Object window = MinecraftClient.getInstance().getWindow();
            if (scaleFactor == null) scaleFactor = find(window.getClass(), 0, "method_4495", "getScaleFactor");
            double s = ((Number) scaleFactor.invoke(window)).doubleValue();
            return s >= 1 ? (float) s : 1f;
        } catch (Throwable t) {
            return 1f;
        }
    }

    // After a true return, one GUI unit equals `realPixelsPerUnit` real pixels. Must be paired with pop().
    public static boolean push(DrawContext ctx, float realPixelsPerUnit) {
        resolve(ctx);
        if (!ok) return false;
        try {
            Object stack = getMatrices.invoke(ctx);
            push.invoke(stack);
            float s = realPixelsPerUnit / guiScale();
            if (scale3 != null) scale3.invoke(stack, s, s, 1f); else scale2.invoke(stack, s, s);
            return true;
        } catch (Throwable t) {
            ok = false;
            return false;
        }
    }

    public static void pop(DrawContext ctx) {
        try { pop.invoke(getMatrices.invoke(ctx)); } catch (Throwable ignored) {}
    }
}
