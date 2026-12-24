package com.leatherclient.mod.util;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.HashMap;
import java.util.Map;

// NanoVG draws with raw GL, so Minecraft's own GL state cache can end up disagreeing with the
// driver afterwards (that used to show up as garbage text). 26.x moved the GUI onto an explicit
// command encoder that binds state per draw, and GlStateManager's helpers changed shape (blend and
// colour-mask calls now take mask ints, and 26.3 uses static helpers while 26.4 hangs them off the
// backend's GlDevice). We replay through whatever helpers MC has so both its cache and the driver
// end up on the state we restored; anything missing is skipped rather than failing the frame.
final class GlCache {
    private GlCache() {}

    private static final Class<?> STATE = find();
    private static final boolean STATIC_CALLS = isStaticManager();
    private static final boolean INDEXED_BLEND = hasMethod("_enableBlend", 1);
    private static final boolean INDEXED_COLOR_MASK = hasMethod("_colorMask", 2);
    private static final Map<String, Method> METHODS = new HashMap<>();
    private static boolean warnedMissing;
    private static boolean instanceTried;
    private static Object stateInstance;

    private static Class<?> find() {
        for (String name : new String[]{
                "com.mojang.renderpearl.backend.opengl.GlStateManager",
                "com.mojang.blaze3d.opengl.GlStateManager",
                "com.mojang.blaze3d.platform.GlStateManager"}) {
            try {
                return Class.forName(name, false, GlCache.class.getClassLoader());
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    private static boolean hasMethod(String name, int argc) {
        if (STATE == null) return false;
        try {
            for (Method m : STATE.getMethods()) {
                if (m.getName().equals(name) && m.getParameterCount() == argc) return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static boolean isStaticManager() {
        if (STATE == null) return true;
        try {
            for (Method m : STATE.getMethods()) {
                if (m.getName().equals("_enableScissorTest")) return Modifier.isStatic(m.getModifiers());
            }
        } catch (Throwable ignored) {
        }
        return true;
    }

    // 26.4: RenderSystem.getDevice() is a FrontendGpuDevice wrapping the backend GlDevice, whose
    // stateManager() returns the single GlStateManager instance the render passes use.
    private static Object instance() {
        if (STATIC_CALLS) return null;
        if (stateInstance != null || instanceTried) return stateInstance;
        instanceTried = true;
        try {
            Object device = com.mojang.blaze3d.systems.RenderSystem.getDevice();
            if (device == null) return null;
            Object backend = device;
            try {
                Field f = device.getClass().getDeclaredField("backend");
                f.setAccessible(true);
                Object b = f.get(device);
                if (b != null) backend = b;
            } catch (Throwable ignored) {
            }
            try {
                Method sm = backend.getClass().getMethod("stateManager");
                sm.setAccessible(true);
                Object inst = sm.invoke(backend);
                if (inst != null && STATE.isInstance(inst)) stateInstance = inst;
            } catch (Throwable ignored) {
                // 26.3's GlStateManager is static, so there is no instance to find.
            }
        } catch (Throwable ignored) {
        }
        return stateInstance;
    }

    private static void call(String name, Object... args) {
        if (STATE == null) return;
        try {
            Object target = STATIC_CALLS ? null : instance();
            if (!STATIC_CALLS && target == null) return;
            String key = name + "/" + args.length;
            Method method = METHODS.get(key);
            if (method == null) {
                for (Method m : STATE.getMethods()) {
                    if (m.getName().equals(name) && m.getParameterCount() == args.length) {
                        method = m;
                        break;
                    }
                }
                if (method == null) {
                    if (!warnedMissing) {
                        warnedMissing = true;
                        System.out.println("[Leather] NanoVG: GlStateManager helper " + name
                                + " missing; skipping that part of the GL state-cache resync");
                    }
                    return;
                }
                method.setAccessible(true);
                METHODS.put(key, method);
            }
            method.invoke(target, args);
        } catch (Throwable ignored) {
        }
    }

    static void resync(boolean[] blendEnable, boolean depth, boolean cull, boolean scissor,
                       int depthFunc, boolean depthMask, boolean[] colorMask, int activeUnit,
                       int blendSrcRgb, int blendDstRgb, int blendSrcA, int blendDstA,
                       int blendEqRgb, int blendEqA) {
        if (STATE == null) return;
        try {
            if (blendEnable != null) {
                if (INDEXED_BLEND) {
                    for (int i = 0; i < blendEnable.length; i++) {
                        if (blendEnable[i]) call("_enableBlend", i);
                        else call("_disableBlend", i);
                    }
                } else if (blendEnable.length > 0) {
                    if (blendEnable[0]) call("_enableBlend");
                    else call("_disableBlend");
                }
            }
            call("_blendFuncSeparate", blendSrcRgb, blendDstRgb, blendSrcA, blendDstA);
            if (hasMethod("_blendEquationSeparate", 2))
                call("_blendEquationSeparate", blendEqRgb, blendEqA);
            if (depth) call("_enableDepthTest"); else call("_disableDepthTest");
            call("_depthFunc", depthFunc);
            call("_depthMask", depthMask);
            if (cull) call("_enableCull"); else call("_disableCull");
            if (scissor) call("_enableScissorTest"); else call("_disableScissorTest");
            int cm = (colorMask != null && colorMask.length >= 4)
                    ? ((colorMask[0] ? 1 : 0) | (colorMask[1] ? 2 : 0)
                    | (colorMask[2] ? 4 : 0) | (colorMask[3] ? 8 : 0))
                    : 15;
            if (INDEXED_COLOR_MASK) call("_colorMask", 0, cm);
            else call("_colorMask", cm);
            // forget every texture binding it believes in; the game rebinds before each draw
            for (int unit = 11; unit >= 0; unit--) {
                call("_activeTexture", 0x84C0 + unit);
                call("_bindTexture", 0);
            }
            call("_activeTexture", activeUnit);
        } catch (Throwable ignored) {
        }
    }
}
