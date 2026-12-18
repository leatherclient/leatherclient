package com.leatherclient.mod.gui;

// The menu's look in one place. The Leather launcher passes its theme as JVM system properties
// (leather.theme.*); they are read once here and every menu page draws with these values instead of
// hard-coded colors. Each property is optional: missing or malformed ones keep the built-in look, and
// everything is clamped so a bad value can't make the menu unreadable. Explicit in-game settings (menu
// backdrop, HUD corner radius) still win: launcher values only replace their defaults (see LeatherConfig).
public final class MenuTheme {

    private MenuTheme() {}

    public static final boolean FROM_LAUNCHER = "launcher".equalsIgnoreCase(prop("leather.theme.source"));

    private static final Integer ACCENT_PROP = color(prop("leather.theme.accent"));
    private static final Integer PANEL_PROP = color(prop("leather.theme.panel"));
    private static final Float OPACITY_PROP = number(prop("leather.theme.opacity"), 0.35f, 1f); // below ~0.35 text stops being readable over the game
    private static final Float RADIUS_PROP = number(prop("leather.theme.radius"), 0f, 16f);
    private static final Boolean BACKDROP_PROP = bool(prop("leather.theme.backdrop"));
    private static final Boolean ANIMATIONS_PROP = bool(prop("leather.theme.animations"));
    private static final Float FONT_SCALE_PROP = number(prop("leather.theme.fontScale"), 0.8f, 1.3f);

    private static final int PANEL_RGB = PANEL_PROP != null ? PANEL_PROP : 0x0B0B0D;
    // Text flips to dark on a light panel.
    public static final boolean LIGHT = luminance(PANEL_RGB) > 0.18f; // ~where dark text starts out-contrasting white

    // Surfaces
    // With no launcher panel color these are exactly the original hand-picked shades; with one, they're
    // derived from it by stepping toward the text color, so cards/controls always read against the panel.
    public static final int PANEL = withAlpha(PANEL_RGB, OPACITY_PROP != null ? OPACITY_PROP : 0xF2 / 255f);
    public static final int PANEL_SOLID = 0xFF000000 | (PANEL_RGB & 0xFFFFFF);
    public static final int CARD = surface(0xFF141418, 0.045f);
    public static final int CARD_HOVER = surface(0xFF1A1A1F, 0.07f);
    public static final int INPUT = surface(0xFF0F0F12, 0.02f);
    public static final int DIVIDER = surface(0xFF222226, 0.09f);
    public static final int CONTROL = surface(0xFF26262C, 0.11f);
    public static final int CONTROL_HOVER = surface(0xFF3A3A42, 0.18f);
    public static final int TRACK_OFF = CONTROL_HOVER;

    // Accent
    public static final int ACCENT = 0xFF000000 | (ACCENT_PROP != null ? ACCENT_PROP : 0xF97316);
    public static final int ACCENT_HOVER = ACCENT_PROP != null ? mix(ACCENT, 0xFFFFFFFF, 0.15f) : 0xFFFB8A3E;
    public static final int ON_ACCENT = luminance(ACCENT) > 0.18f ? 0xFF1A1206 : 0xFFFFFFFF; // text/icons on an accent fill
    public static final int ACCENT_TINT = ACCENT_PROP != null || PANEL_PROP != null ? mix(0xFF000000 | PANEL_RGB, ACCENT, 0.12f) : 0xFF221A0F;

    // Text
    public static final int TEXT = LIGHT ? 0xFF111114 : 0xFFFFFFFF;
    public static final int TEXT_SOFT = LIGHT ? 0xFF33333A : 0xFFCCCCCC;
    public static final int TEXT2 = LIGHT ? 0xFF55555C : 0xFF9A9AA0;
    public static final int MUTED = LIGHT ? 0xFF77777E : 0xFF66666C;
    public static final int DISABLED = LIGHT ? 0xFFAAAAB0 : 0xFF4A4A4A;

    // Outgoing chat bubble: light on a dark panel, dark on a light one, with matching text.
    public static final int BUBBLE_OUT = LIGHT ? 0xFF2A2A30 : 0xFFEDEDED;
    public static final int BUBBLE_OUT_TEXT = LIGHT ? 0xFFFFFFFF : 0xFF1A1A1A;

    // Status (fixed: they mean something)
    public static final int ONLINE = 0xFF22C55E;
    public static final int DANGER = 0xFFEF4444;
    public static final int WARNING = 0xFFF59E0B;

    // Behaviour
    public static final boolean ANIMATIONS = ANIMATIONS_PROP == null || ANIMATIONS_PROP;
    public static final float FONT_SCALE = FONT_SCALE_PROP != null ? FONT_SCALE_PROP : 1f;
    // Multiplies the menu's corner radii (the built-in look is tuned around a 7px card radius).
    public static final float RADIUS_SCALE = RADIUS_PROP != null ? RADIUS_PROP / 7f : 1f;

    // Launcher defaults for the two in-game settings it can seed; null = launcher didn't say.
    public static Boolean launcherBackdrop() { return BACKDROP_PROP; }

    public static Integer launcherHudRadius() {
        return RADIUS_PROP == null ? null : Math.max(0, Math.min(10, Math.round(RADIUS_PROP))); // HUD setting's own range
    }

    // helpers
    private static String prop(String key) {
        try {
            String v = System.getProperty(key);
            return v == null ? null : v.trim();
        } catch (SecurityException e) {
            return null;
        }
    }

    // "#RRGGBB" (or "RRGGBB") -> 0xRRGGBB, else null.
    private static Integer color(String v) {
        if (v == null) return null;
        String hex = v.startsWith("#") ? v.substring(1) : v;
        if (hex.length() != 6) return null;
        try {
            return Integer.parseInt(hex, 16);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Float number(String v, float min, float max) {
        if (v == null || v.isEmpty()) return null;
        try {
            float f = Float.parseFloat(v);
            if (Float.isNaN(f) || Float.isInfinite(f)) return null;
            return Math.max(min, Math.min(max, f));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Boolean bool(String v) {
        if ("true".equalsIgnoreCase(v)) return Boolean.TRUE;
        if ("false".equalsIgnoreCase(v)) return Boolean.FALSE;
        return null;
    }

    private static int surface(int builtIn, float step) {
        if (PANEL_PROP == null) return builtIn;
        return mix(0xFF000000 | PANEL_RGB, LIGHT ? 0xFF000000 : 0xFFFFFFFF, step);
    }

    private static int withAlpha(int rgb, float a) {
        return (Math.round(Math.max(0f, Math.min(1f, a)) * 255) << 24) | (rgb & 0xFFFFFF);
    }

    // Relative luminance (sRGB, 0..1) of the RGB part.
    private static float luminance(int rgb) {
        return (0.2126f * lin((rgb >> 16) & 0xFF) + 0.7152f * lin((rgb >> 8) & 0xFF) + 0.0722f * lin(rgb & 0xFF));
    }

    private static float lin(int c) {
        float s = c / 255f;
        return s <= 0.04045f ? s / 12.92f : (float) Math.pow((s + 0.055f) / 1.055f, 2.4f);
    }

    public static int mix(int a, int b, float t) {
        t = Math.max(0f, Math.min(1f, t));
        int r = 0;
        for (int shift = 0; shift <= 24; shift += 8) {
            int ca = (a >>> shift) & 0xFF, cb = (b >>> shift) & 0xFF;
            r |= Math.round(ca + (cb - ca) * t) << shift;
        }
        return r;
    }
}
