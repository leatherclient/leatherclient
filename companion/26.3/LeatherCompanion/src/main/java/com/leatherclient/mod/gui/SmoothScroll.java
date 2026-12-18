package com.leatherclient.mod.gui;

import com.leatherclient.mod.util.UiRender;

// Eased scroll position for one scrollable area. The wheel moves the target (clamped to 0..max); the drawn
// position follows it with an exponential ease using the real frame time (Anim), and snaps once it's within a
// fraction of a unit so text comes to rest on whole units. tick() once per frame before drawing, setMax() once
// the content height is known. With animations off it just jumps.
final class SmoothScroll {

    static final float STEP = 32f;           // GUI units per wheel notch
    private static final float SPEED = 18f;  // ~90% of the way in ~130ms

    private float target, current, max;
    private long tickedFrame = -1L;
    private long activeAt = 0L;              // last wheel use, for the scrollbar highlight

    // Wheel input: `amount` as given by the game (positive = up).
    void wheel(double amount) {
        setTarget(target - (float) amount * STEP);
    }

    void by(float delta) { setTarget(target + delta); }

    void setTarget(float t) {
        target = Math.max(0f, Math.min(max, t));
        activeAt = System.currentTimeMillis();
    }

    // Instant move (new content, tab switch), no easing.
    void jump(float v) {
        target = current = Math.max(0f, Math.min(max, v));
    }

    void reset() { target = current = 0f; }

    void setMax(float m) {
        max = Math.max(0f, m);
        if (target > max) target = max;
        if (current > max && !MenuTheme.ANIMATIONS) current = max;
    }

    float max() { return max; }

    float target() { return target; }

    boolean scrollable() { return max > 0.5f; }

    // Advance one frame (repeat calls in the same frame are no-ops). Returns the position to draw at.
    float tick() {
        long f = Anim.frameId();
        if (f != tickedFrame) {
            tickedFrame = f;
            float d = target - current;
            if (!MenuTheme.ANIMATIONS || Math.abs(d) < 0.3f) current = target;
            else current += d * Anim.ease(SPEED);
        }
        return current;
    }

    // Whole-unit offset for layout/hit tests, and the leftover fraction to translate the drawing by.
    int offset() { return (int) Math.floor(current); }

    float frac() { return current - (float) Math.floor(current); }

    // Thin scrollbar along the right edge of a viewport. `fromBottom` for chats anchored at the newest message.
    void drawBar(int x, int y, int viewH, boolean fromBottom) {
        if (!scrollable() || viewH < 12) return;
        float pos = Math.max(0f, Math.min(1f, current / max));
        if (fromBottom) pos = 1f - pos;
        int thumbH = Math.max(14, Math.round(viewH * (viewH / (viewH + max))));
        int thumbY = y + Math.round((viewH - thumbH) * pos);
        long since = System.currentTimeMillis() - activeAt;
        float hot = since < 600 ? 1f : since < 900 ? 1f - (since - 600) / 300f : 0f;
        int base = MenuTheme.LIGHT ? 0x000000 : 0xFFFFFF;
        int alpha = Math.round(0x30 + (0x80 - 0x30) * hot);
        UiRender.roundedRect(x, thumbY, 3, thumbH, 1.5f, (alpha << 24) | base);
    }
}
