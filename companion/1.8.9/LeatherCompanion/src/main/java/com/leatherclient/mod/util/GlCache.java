package com.leatherclient.mod.util;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;

// Minecraft keeps a Java-side copy of GL state (bound textures, blend/depth/cull/scissor toggles, colour mask) and
// skips calls it thinks are redundant. After drawing with raw GL (NanoVG) the copy has to be re-synced or the game keeps
// drawing and uploading with the wrong textures, which shows up as garbage text. Same idea as OneConfig's StoredGLState:
// push every toggle through GlStateManager. That class moved package in newer versions, so it's found by name; linking
// against one location fails on the other, and that failure must never be silent.
final class GlCache {
    private GlCache() {}

    private static final Class<?> STATE = find();
    private static final Map<String, Method> METHODS = new HashMap<>();

    private static Class<?> find() {
        for (String name : new String[]{"com.mojang.blaze3d.opengl.GlStateManager", "com.mojang.blaze3d.platform.GlStateManager"}) {
            try {
                return Class.forName(name, false, GlCache.class.getClassLoader());
            } catch (Throwable ignored) {}
        }
        System.out.println("[Leather] NanoVG: GlStateManager not found, game textures may corrupt");
        return null;
    }

    private static void call(String name, Object... args) {
        if (STATE == null) return;
        try {
            Method method = METHODS.get(name);
            if (method == null) {
                for (Method m : STATE.getMethods()) {
                    if (m.getName().equals(name) && m.getParameterCount() == args.length) method = m;
                }
                if (method == null) {
                    System.out.println("[Leather] NanoVG: GlStateManager." + name + " not found");
                    return;
                }
                METHODS.put(name, method);
            }
            method.invoke(null, args);
        } catch (Throwable t) {
            System.out.println("[Leather] NanoVG: GlStateManager." + name + " failed: " + t);
        }
    }

    private static void toggle(String enable, String disable, boolean on) {
        call(on ? disable : enable);
        call(on ? enable : disable);
    }

    static void resync(boolean blend, boolean depth, boolean cull, boolean scissor, int depthFunc, boolean depthMask, boolean[] colorMask, int activeUnit) {
        toggle("_enableBlend", "_disableBlend", blend);
        toggle("_enableDepthTest", "_disableDepthTest", depth);
        toggle("_enableCull", "_disableCull", cull);
        toggle("_enableScissorTest", "_disableScissorTest", scissor);
        call("_depthFunc", depthFunc == 0x0207 ? 0x0203 : 0x0207);
        call("_depthFunc", depthFunc);
        call("_depthMask", !depthMask);
        call("_depthMask", depthMask);
        call("_colorMask", !colorMask[0], !colorMask[1], !colorMask[2], !colorMask[3]);
        call("_colorMask", colorMask[0], colorMask[1], colorMask[2], colorMask[3]);
        // forget every texture binding it believes in; the game rebinds before each draw
        for (int unit = 7; unit >= 0; unit--) {
            call("_activeTexture", 0x84C0 + unit);
            call("_bindTexture", 0);
        }
        call("_activeTexture", activeUnit);
    }
}
