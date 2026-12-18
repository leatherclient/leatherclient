package com.leatherclient.mod.gui;

import com.leatherclient.mod.util.UiRender;

import java.util.HashMap;
import java.util.Map;

// The one on/off switch every menu page uses: a pill track (accent when on) with a knob that slides
// across in ~120ms. Each switch is identified by a key (the module, or the row label) so its knob
// remembers where it was between frames; with animations off (MenuTheme.ANIMATIONS) it just snaps.
final class MenuToggle {

    private MenuToggle() {}

    static final int W = 26, H = 14;
    private static final float DURATION_MS = 120f;

    private static final class State {
        float t;      // 0 = off, 1 = on (linear; eased when drawn)
        long last;
    }

    private static final Map<Object, State> STATES = new HashMap<>();

    static void draw(Object key, int x, int y, boolean on, boolean hover) {
        float target = on ? 1f : 0f;
        long now = System.nanoTime();
        State s = STATES.get(key);
        if (s == null) {
            s = new State();
            s.t = target; // first sight: no animation from a made-up previous state
            STATES.put(key, s);
        } else if (!MenuTheme.ANIMATIONS) {
            s.t = target;
        } else if (s.t != target) {
            float step = Math.min(1f, (now - s.last) / 1_000_000f / DURATION_MS);
            s.t = on ? Math.min(1f, s.t + step) : Math.max(0f, s.t - step);
        }
        s.last = now;

        float e = s.t * s.t * (3f - 2f * s.t); // smoothstep
        int track = MenuTheme.mix(MenuTheme.TRACK_OFF, MenuTheme.ACCENT, e);
        if (hover) track = MenuTheme.mix(track, MenuTheme.LIGHT ? 0xFF000000 : 0xFFFFFFFF, 0.08f);
        UiRender.roundedRect(x, y, W, H, H / 2f, track);
        int knob = H - 4;
        int kx = Math.round(x + 2 + e * (W - knob - 4));
        UiRender.roundedRect(kx, y + 2, knob, knob, knob / 2f, 0xFFFFFFFF);
    }
}
