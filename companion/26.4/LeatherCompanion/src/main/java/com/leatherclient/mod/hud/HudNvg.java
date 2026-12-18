package com.leatherclient.mod.hud;

import com.leatherclient.mod.config.LeatherConfig;
import com.leatherclient.mod.util.NanoVgRenderer;

import java.util.ArrayList;
import java.util.List;

// Lets screens that draw during the game's own render pass (like the title-screen button) queue smooth NanoVG
// drawing for the end-of-frame hook (see FramebufferMixin), where NanoVG can actually be shown. HUD mods do NOT use
// this: they stay on the game's normal drawing so they layer correctly under inventories and menus.
// enabled() is false until the hook has run recently (or in Performance mode), so callers fall back to normal drawing.
public final class HudNvg {
    private HudNvg() {}

    private static final List<Runnable> extras = new ArrayList<>();
    private static volatile long lastHook = 0;

    public static void hookSeen() { lastHook = System.currentTimeMillis(); }

    public static boolean hasCommands() { return !extras.isEmpty(); }

    public static boolean enabled() {
        return false; // NanoVG is limited to the Leather menu (see FramebufferMixin); callers use the game's own drawing
    }

    // Queue NanoVG drawing for this frame's hook (render thread). Capped so it can't grow if the hook isn't running.
    public static void later(Runnable drawing) {
        if (extras.size() > 32) extras.clear();
        extras.add(drawing);
    }

    // Inside an open NanoVG frame: runs and clears everything queued.
    public static void flush() {
        for (Runnable r : extras) { try { r.run(); } catch (Throwable ignored) {} }
        extras.clear();
    }
}
