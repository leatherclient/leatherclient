package com.leatherclient.mod.util;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;

// NanoVG draws with raw GL, so Minecraft's own GL state cache can end up disagreeing with the
// driver afterwards (that used to show up as garbage text). 26.x moved the GUI onto an explicit
// command encoder that binds state per draw, and GlStateManager's helpers changed shape (blend and
// colour-mask calls now take mask ints), so only the pieces that still mean the same thing are
// replayed here: the texture-binding cache is invalidated so the next draw rebinds, and the
// remaining toggles are pushed when the method still exists with a compatible shape. Nothing here
// is load-bearing any more, so a missing method is not an error.
final class GlCache {
    private GlCache() {}

    private static final Class<?> STATE = find();
    private static final Map<String, Method> METHODS = new HashMap<>();
    private static boolean warnedMissing;

    private static Class<?> find() {
        for (String name : new String[]{"com.mojang.blaze3d.opengl.GlStateManager", "com.mojang.blaze3d.platform.GlStateManager"}) {
            try {
                return Class.forName(name, false, GlCache.class.getClassLoader());
            } catch (Throwable ignored) {
            }
        }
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
                    if (!warnedMissing) {
                        warnedMissing = true;
                        System.out.println("[Leather] NanoVG: GlStateManager helpers changed shape; "
                            + "skipping state-cache replay (the 26.x encoder binds state per draw)");
                    }
                    return;
                }
                METHODS.put(name, method);
            }
            method.invoke(null, args);
        } catch (Throwable ignored) {
        }
    }

    static void resync(boolean blend, boolean depth, boolean cull, boolean scissor, int depthFunc, boolean depthMask, boolean[] colorMask, int activeUnit) {
        if (STATE == null) return;
        try {
            if (blend) call("_enableBlend"); else call("_disableBlend");
            if (depth) call("_enableDepthTest"); else call("_disableDepthTest");
            if (cull) call("_enableCull");
            if (scissor) call("_enableScissorTest"); else call("_disableScissorTest");
            // forget every texture binding it believes in; the game rebinds before each draw
            for (int unit = 7; unit >= 0; unit--) {
                call("_activeTexture", 0x84C0 + unit);
                call("_bindTexture", 0);
            }
            call("_activeTexture", activeUnit);
        } catch (Throwable ignored) {
        }
    }
}
