package com.leatherclient.mod.util;

// Thin wrapper over NanoVgRenderer. The menu renders at the framebuffer hook (after MC's blit), so
// there's no DrawContext here - everything (shapes AND text) goes through NanoVG. Coordinates are
// GUI units (NanoVG is scaled by the GUI scale in begin()). Callers must be inside a begin()/end().
public class UiRender {

    public static final float TEXT = NanoVgRenderer.DEFAULT_TEXT_SIZE;

    // Theme scope: while the menu draws (and handles input), its text sizes and corner radii are scaled by the
    // launcher theme (MenuTheme). Set by beginTheme()/endTheme() so HUD/popup drawing outside the menu is untouched.
    private static float textScale = 1f, radiusScale = 1f;

    public static void beginTheme(float text, float radius) { textScale = text; radiusScale = radius; }

    public static void endTheme() { textScale = 1f; radiusScale = 1f; }

    // Text
    public static void text(String s, int x, int y, int color) {
        NanoVgRenderer.text(x, y, TEXT * textScale, color, s);
    }

    public static void text(String s, int x, int y, int color, float size) {
        NanoVgRenderer.text(x, y, size * textScale, color, s);
    }

    public static int width(String s) {
        return Math.round(NanoVgRenderer.textWidth(s, TEXT * textScale));
    }

    public static int width(String s, float size) {
        return Math.round(NanoVgRenderer.textWidth(s, size * textScale));
    }

    // Results of fit()/fitTail() for text that didn't fit (the binary search below measures many substrings).
    // Keyed by text, width, effective size and direction; only the render thread uses it.
    private static final class FitKey {
        String s; int w, size; boolean tail; int hash;
        FitKey set(String s, int w, int size, boolean tail) {
            this.s = s; this.w = w; this.size = size; this.tail = tail;
            hash = ((s.hashCode() * 31 + w) * 31 + size) * 2 + (tail ? 1 : 0);
            return this;
        }
        @Override public int hashCode() { return hash; }
        @Override public boolean equals(Object o) {
            if (!(o instanceof FitKey)) return false;
            FitKey k = (FitKey) o;
            return k.w == w && k.size == size && k.tail == tail && k.s.equals(s);
        }
    }
    private static final FitKey PROBE = new FitKey();
    private static final java.util.HashMap<FitKey, String> FITS = new java.util.HashMap<>();

    private static String cachedFit(String s, int maxW, float size, boolean tail) {
        PROBE.set(s, maxW, Float.floatToIntBits(size * textScale), tail);
        String r = FITS.get(PROBE);
        if (r != null) return r;
        r = tail ? fitTailRaw(s, maxW, size) : fitRaw(s, maxW, size);
        if (FITS.size() > 2048) FITS.clear();
        FITS.put(new FitKey().set(s, maxW, PROBE.size, tail), r);
        return r;
    }

    // Cuts s down to fit maxW at the given size, ending it with "…", so labels never run past their box.
    public static String fit(String s, int maxW, float size) {
        if (s == null || s.isEmpty() || maxW <= 0) return "";
        if (width(s, size) <= maxW) return s;
        return cachedFit(s, maxW, size, false);
    }

    private static String fitRaw(String s, int maxW, float size) {
        int avail = maxW - width("…", size);
        int lo = 0, hi = s.length();
        while (lo < hi) { // longest prefix that fits
            int mid = (lo + hi + 1) / 2;
            if (width(s.substring(0, mid), size) <= avail) lo = mid; else hi = mid - 1;
        }
        if (lo > 0 && Character.isHighSurrogate(s.charAt(lo - 1))) lo--;
        return lo == 0 ? "" : s.substring(0, lo).trim() + "…";
    }

    public static String fit(String s, int maxW) { return fit(s, maxW, TEXT); }

    // Like fit(), but keeps the END visible - for text being typed, so the caret side never scrolls out.
    public static String fitTail(String s, int maxW, float size) {
        if (s == null || s.isEmpty() || maxW <= 0) return "";
        if (width(s, size) <= maxW) return s;
        return cachedFit(s, maxW, size, true);
    }

    private static String fitTailRaw(String s, int maxW, float size) {
        int avail = maxW - width("…", size);
        int lo = 0, hi = s.length();
        while (lo < hi) { // shortest start index whose tail fits
            int mid = (lo + hi) / 2;
            if (width(s.substring(mid), size) <= avail) hi = mid; else lo = mid + 1;
        }
        if (lo < s.length() && Character.isLowSurrogate(s.charAt(lo))) lo++;
        return "…" + s.substring(lo);
    }

    // Shapes
    public static void roundedRect(int x, int y, int w, int h, float radius, int color) {
        // Fully rounded shapes (pills, dots, avatars) stay round; only "cornered" boxes follow the theme radius.
        if (radiusScale != 1f && radius < Math.min(w, h) / 2f) radius = Math.min(radius * radiusScale, Math.min(w, h) / 2f);
        NanoVgRenderer.roundedRect(x, y, w, h, radius, color);
    }

    public static void fill(int x, int y, int w, int h, int color) {
        NanoVgRenderer.fill(x, y, w, h, color);
    }

    public static void roundedOutline(int x, int y, int w, int h, float radius, int thickness, int border, int fill) {
        roundedRect(x, y, w, h, radius, border);
        int t = Math.max(1, thickness);
        roundedRect(x + t, y + t, w - 2 * t, h - 2 * t, Math.max(0, radius - t), fill);
    }

    public static void saveScaled(float scale) { NanoVgRenderer.save(scale); }

    // Sub-unit vertical shift for smooth scrolling; pair with restoreScale(). Set the scissor BEFORE this.
    public static void pushOffset(float dy) { NanoVgRenderer.saveTranslate(0f, dy); }

    public static void restoreScale() { NanoVgRenderer.restore(); }

    // Scissor (nvg's own)
    public static void scissor(int x, int y, int w, int h) {
        NanoVgRenderer.scissor(x, y, w, h);
    }

    public static void clearScissor() {
        NanoVgRenderer.clearScissor();
    }

    // Images
    public static int skin(String name) {
        return NanoVgRenderer.skin(name);
    }

    public static void image(int id, int x, int y, int w, int h, float radius, float alpha) {
        NanoVgRenderer.image(id, x, y, w, h, radius, alpha);
    }

    public static int asyncImage(String key, java.util.concurrent.Callable<byte[]> loader) {
        return NanoVgRenderer.asyncImage(key, loader);
    }

    public static boolean imageFailed(String key) {
        return NanoVgRenderer.imageFailed(key);
    }

    public static int[] imageSize(int id) {
        return NanoVgRenderer.imageSize(id);
    }

    public static int remoteImage(String key, String url) {
        return NanoVgRenderer.remoteImage(key, url);
    }

    public static void image(int id, int x, int y, int w, int h, float radius) {
        NanoVgRenderer.image(id, x, y, w, h, radius);
    }

    public static void textCentered(String s, float cx, float cy, int color, float size) {
        NanoVgRenderer.textCentered(cx, cy, size * textScale, color, s);
    }
}
