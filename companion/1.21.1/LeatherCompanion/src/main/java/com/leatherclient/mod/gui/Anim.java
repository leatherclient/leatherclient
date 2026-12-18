package com.leatherclient.mod.gui;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

// Shared frame clock for the menu's small animations (scrolling, hover fades). frame() runs once at the start of
// every menu draw, so everything eases by the real time between frames and stays smooth at any FPS.
// With animations off (MenuTheme.ANIMATIONS) every value snaps to its target.
final class Anim {

    private Anim() {}

    private static long lastNanos = 0L;
    private static float dt = 0f;
    private static long frame = 0L;

    static void frame() {
        long now = System.nanoTime();
        // First frame, or the menu was closed / stalled: no catch-up jump.
        dt = lastNanos == 0L ? 0f : Math.min(0.1f, (now - lastNanos) / 1_000_000_000f);
        lastNanos = now;
        frame++;
    }

    static float dt() { return dt; }

    static long frameId() { return frame; }

    // Fraction of the remaining distance to cover this frame for an exponential ease at `speed` (1/s).
    static float ease(float speed) {
        return 1f - (float) Math.exp(-speed * dt);
    }

    // Color with its alpha multiplied by t (fade an overlay in/out).
    static int fade(int argb, float t) {
        int a = Math.round(((argb >>> 24) & 0xFF) * Math.max(0f, Math.min(1f, t)));
        return (a << 24) | (argb & 0xFFFFFF);
    }

    // Per-page hover fades, keyed by any stable object (a module, a chat id, a constant label).
    static final class Group {
        private static final float SPEED = 22f; // ~90% in ~100ms

        private static final class Entry {
            float v;
            long seen;
        }

        private final Map<Object, Entry> map = new HashMap<>();
        private long lastPrune = 0L;

        // 0..1, easing toward 1 while `on`.
        float value(Object key, boolean on) {
            if (key == null) return on ? 1f : 0f;
            float target = on ? 1f : 0f;
            Entry e = map.get(key);
            if (e == null) {
                e = new Entry();
                e.v = target; // first sight: no fade from a made-up state
                map.put(key, e);
            } else if (!MenuTheme.ANIMATIONS) {
                e.v = target;
            } else if (e.seen != frame && e.v != target) {
                e.v += (target - e.v) * ease(SPEED);
                if (Math.abs(target - e.v) < 0.02f) e.v = target;
            }
            e.seen = frame;
            if (frame - lastPrune > 600) prune();
            return e.v;
        }

        // Blend between two colors by the hover value.
        int color(Object key, boolean on, int off, int onColor) {
            float t = value(key, on);
            return t <= 0f ? off : t >= 1f ? onColor : MenuTheme.mix(off, onColor, t);
        }

        private void prune() {
            lastPrune = frame;
            for (Iterator<Entry> it = map.values().iterator(); it.hasNext(); ) if (frame - it.next().seen > 600) it.remove();
        }
    }
}
