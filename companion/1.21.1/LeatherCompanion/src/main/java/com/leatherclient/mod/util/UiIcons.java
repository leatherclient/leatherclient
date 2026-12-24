package com.leatherclient.mod.util;

// Menu icons drawn as NanoVG paths instead of unicode glyphs (which depended on the symbol fallback font,
// sat off-center and went blurry/boxy at some GUI scales). Every icon is centered on (cx, cy) and fits
// in a size x size box, in GUI units. Callers must be inside a NanoVgRenderer begin()/end().
public final class UiIcons {

    private UiIcons() {}

    private static float stroke(float size) {
        return Math.max(1.2f, size * 0.13f);
    }

    // Filled cog: 8 teeth around a ring with a hole in the middle.
    public static void gear(float cx, float cy, float size, int color) {
        if (!NanoVgRenderer.pathBegin()) return;
        int teeth = 8;
        float outer = size * 0.5f, inner = size * 0.36f, step = (float) (Math.PI * 2 / teeth);
        for (int i = 0; i < teeth; i++) {
            float a = i * step;
            float[][] pts = {
                    {inner, a - step * 0.34f}, {outer, a - step * 0.18f},
                    {outer, a + step * 0.18f}, {inner, a + step * 0.34f}};
            for (int p = 0; p < pts.length; p++) {
                float x = cx + (float) Math.cos(pts[p][1]) * pts[p][0], y = cy + (float) Math.sin(pts[p][1]) * pts[p][0];
                if (i == 0 && p == 0) NanoVgRenderer.moveTo(x, y); else NanoVgRenderer.lineTo(x, y);
            }
        }
        NanoVgRenderer.closePath();
        NanoVgRenderer.circle(cx, cy, size * 0.16f);
        NanoVgRenderer.hole();
        NanoVgRenderer.fillPath(color);
    }

    // Magnifying glass: lens up-left, handle down-right.
    public static void search(float cx, float cy, float size, int color) {
        if (!NanoVgRenderer.pathBegin()) return;
        float r = size * 0.3f, lx = cx - size * 0.08f, ly = cy - size * 0.08f, d = r * 0.7071f;
        NanoVgRenderer.circle(lx, ly, r);
        NanoVgRenderer.moveTo(lx + d, ly + d);
        NanoVgRenderer.lineTo(cx + size * 0.42f, cy + size * 0.42f);
        NanoVgRenderer.strokePath(color, stroke(size));
    }

    public static void close(float cx, float cy, float size, int color) {
        if (!NanoVgRenderer.pathBegin()) return;
        float h = size * 0.32f;
        NanoVgRenderer.moveTo(cx - h, cy - h);
        NanoVgRenderer.lineTo(cx + h, cy + h);
        NanoVgRenderer.moveTo(cx + h, cy - h);
        NanoVgRenderer.lineTo(cx - h, cy + h);
        NanoVgRenderer.strokePath(color, stroke(size));
    }

    public static void check(float cx, float cy, float size, int color) {
        if (!NanoVgRenderer.pathBegin()) return;
        NanoVgRenderer.moveTo(cx - size * 0.34f, cy + size * 0.02f);
        NanoVgRenderer.lineTo(cx - size * 0.1f, cy + size * 0.26f);
        NanoVgRenderer.lineTo(cx + size * 0.36f, cy - size * 0.26f);
        NanoVgRenderer.strokePath(color, stroke(size));
    }

    public static void plus(float cx, float cy, float size, int color) {
        if (!NanoVgRenderer.pathBegin()) return;
        float h = size * 0.36f;
        NanoVgRenderer.moveTo(cx - h, cy);
        NanoVgRenderer.lineTo(cx + h, cy);
        NanoVgRenderer.moveTo(cx, cy - h);
        NanoVgRenderer.lineTo(cx, cy + h);
        NanoVgRenderer.strokePath(color, stroke(size));
    }

    public static void minus(float cx, float cy, float size, int color) {
        if (!NanoVgRenderer.pathBegin()) return;
        float h = size * 0.36f;
        NanoVgRenderer.moveTo(cx - h, cy);
        NanoVgRenderer.lineTo(cx + h, cy);
        NanoVgRenderer.strokePath(color, stroke(size));
    }

    // Left-pointing arrow (shaft + chevron), for Back buttons.
    public static void arrowLeft(float cx, float cy, float size, int color) {
        if (!NanoVgRenderer.pathBegin()) return;
        float h = size * 0.36f;
        NanoVgRenderer.moveTo(cx + h, cy);
        NanoVgRenderer.lineTo(cx - h, cy);
        NanoVgRenderer.moveTo(cx - h + size * 0.3f, cy - size * 0.3f);
        NanoVgRenderer.lineTo(cx - h, cy);
        NanoVgRenderer.lineTo(cx - h + size * 0.3f, cy + size * 0.3f);
        NanoVgRenderer.strokePath(color, stroke(size));
    }

    // Four-way arrows (Position changer).
    public static void move(float cx, float cy, float size, int color) {
        if (!NanoVgRenderer.pathBegin()) return;
        float h = size * 0.44f, c = size * 0.16f;
        NanoVgRenderer.moveTo(cx - h, cy); NanoVgRenderer.lineTo(cx + h, cy);
        NanoVgRenderer.moveTo(cx, cy - h); NanoVgRenderer.lineTo(cx, cy + h);
        NanoVgRenderer.moveTo(cx - h + c, cy - c); NanoVgRenderer.lineTo(cx - h, cy); NanoVgRenderer.lineTo(cx - h + c, cy + c);
        NanoVgRenderer.moveTo(cx + h - c, cy - c); NanoVgRenderer.lineTo(cx + h, cy); NanoVgRenderer.lineTo(cx + h - c, cy + c);
        NanoVgRenderer.moveTo(cx - c, cy - h + c); NanoVgRenderer.lineTo(cx, cy - h); NanoVgRenderer.lineTo(cx + c, cy - h + c);
        NanoVgRenderer.moveTo(cx - c, cy + h - c); NanoVgRenderer.lineTo(cx, cy + h); NanoVgRenderer.lineTo(cx + c, cy + h - c);
        NanoVgRenderer.strokePath(color, stroke(size) * 0.85f);
    }

    // 2x2 tiles (Modules).
    public static void grid(float cx, float cy, float size, int color) {
        if (!NanoVgRenderer.pathBegin()) return;
        float t = size * 0.38f, g = size * 0.1f, r = size * 0.08f;
        for (int i = 0; i < 4; i++) {
            float x = cx + (i % 2 == 0 ? -g / 2 - t : g / 2), y = cy + (i < 2 ? -g / 2 - t : g / 2);
            NanoVgRenderer.rectPath(x, y, t, t, r);
        }
        NanoVgRenderer.fillPath(color);
    }

    // Picture frame with a mountain (Screenshots).
    public static void image(float cx, float cy, float size, int color) {
        if (!NanoVgRenderer.pathBegin()) return;
        float w = size * 0.84f, h = size * 0.68f, x = cx - w / 2, y = cy - h / 2;
        NanoVgRenderer.rectPath(x, y, w, h, size * 0.1f);
        NanoVgRenderer.moveTo(x + w * 0.12f, y + h * 0.82f);
        NanoVgRenderer.lineTo(x + w * 0.4f, y + h * 0.45f);
        NanoVgRenderer.lineTo(x + w * 0.6f, y + h * 0.66f);
        NanoVgRenderer.lineTo(x + w * 0.72f, y + h * 0.54f);
        NanoVgRenderer.lineTo(x + w * 0.88f, y + h * 0.82f);
        NanoVgRenderer.strokePath(color, stroke(size) * 0.8f);
    }

    // Head and shoulders (Profile).
    public static void user(float cx, float cy, float size, int color) {
        if (!NanoVgRenderer.pathBegin()) return;
        NanoVgRenderer.circle(cx, cy - size * 0.16f, size * 0.19f);
        NanoVgRenderer.moveTo(cx - size * 0.36f, cy + size * 0.42f);
        NanoVgRenderer.arc(cx, cy + size * 0.42f, size * 0.36f, (float) Math.PI, (float) (Math.PI * 2));
        NanoVgRenderer.strokePath(color, stroke(size) * 0.85f);
    }

    // Two people (Parties).
    public static void users(float cx, float cy, float size, int color) {
        if (!NanoVgRenderer.pathBegin()) return;
        float s = size * 0.8f, lx = cx - size * 0.12f, rx = cx + size * 0.2f;
        NanoVgRenderer.circle(lx, cy - s * 0.16f, s * 0.19f);
        NanoVgRenderer.moveTo(lx - s * 0.36f, cy + s * 0.46f);
        NanoVgRenderer.arc(lx, cy + s * 0.46f, s * 0.36f, (float) Math.PI, (float) (Math.PI * 2));
        NanoVgRenderer.moveTo(rx + s * 0.06f, cy - s * 0.48f);
        NanoVgRenderer.arc(rx, cy - s * 0.3f, s * 0.17f, (float) (-Math.PI * 0.4), (float) (Math.PI * 0.5));
        NanoVgRenderer.moveTo(rx + s * 0.1f, cy + s * 0.08f);
        NanoVgRenderer.lineTo(rx + s * 0.4f, cy + s * 0.46f);
        NanoVgRenderer.strokePath(color, stroke(size) * 0.8f);
    }

    // Speech bubble (Social, DCP).
    public static void chat(float cx, float cy, float size, int color) {
        if (!NanoVgRenderer.pathBegin()) return;
        float w = size * 0.86f, h = size * 0.6f, x = cx - w / 2, y = cy - size * 0.38f;
        NanoVgRenderer.rectPath(x, y, w, h, size * 0.16f);
        NanoVgRenderer.moveTo(x + w * 0.24f, y + h);
        NanoVgRenderer.lineTo(x + w * 0.18f, cy + size * 0.42f);
        NanoVgRenderer.lineTo(x + w * 0.48f, y + h);
        NanoVgRenderer.strokePath(color, stroke(size) * 0.8f);
    }

    // Shield (Privacy).
    public static void shield(float cx, float cy, float size, int color) {
        if (!NanoVgRenderer.pathBegin()) return;
        float w = size * 0.36f, top = cy - size * 0.44f;
        NanoVgRenderer.moveTo(cx, top);
        NanoVgRenderer.lineTo(cx + w, top + size * 0.14f);
        NanoVgRenderer.lineTo(cx + w * 0.9f, cy + size * 0.12f);
        NanoVgRenderer.lineTo(cx, cy + size * 0.46f);
        NanoVgRenderer.lineTo(cx - w * 0.9f, cy + size * 0.12f);
        NanoVgRenderer.lineTo(cx - w, top + size * 0.14f);
        NanoVgRenderer.closePath();
        NanoVgRenderer.strokePath(color, stroke(size) * 0.85f);
    }

    // Tray with a down arrow (Browse / download).
    public static void download(float cx, float cy, float size, int color) {
        if (!NanoVgRenderer.pathBegin()) return;
        float h = size * 0.4f;
        NanoVgRenderer.moveTo(cx, cy - h);
        NanoVgRenderer.lineTo(cx, cy + size * 0.12f);
        NanoVgRenderer.moveTo(cx - size * 0.22f, cy - size * 0.1f);
        NanoVgRenderer.lineTo(cx, cy + size * 0.12f);
        NanoVgRenderer.lineTo(cx + size * 0.22f, cy - size * 0.1f);
        NanoVgRenderer.moveTo(cx - h, cy + size * 0.18f);
        NanoVgRenderer.lineTo(cx - h, cy + h);
        NanoVgRenderer.lineTo(cx + h, cy + h);
        NanoVgRenderer.lineTo(cx + h, cy + size * 0.18f);
        NanoVgRenderer.strokePath(color, stroke(size) * 0.85f);
    }

    public static void arrowDown(float cx, float cy, float size, int color) {
        if (!NanoVgRenderer.pathBegin()) return;
        float h = size * 0.36f;
        NanoVgRenderer.moveTo(cx, cy - h);
        NanoVgRenderer.lineTo(cx, cy + h);
        NanoVgRenderer.moveTo(cx - size * 0.3f, cy + h - size * 0.3f);
        NanoVgRenderer.lineTo(cx, cy + h);
        NanoVgRenderer.lineTo(cx + size * 0.3f, cy + h - size * 0.3f);
        NanoVgRenderer.strokePath(color, stroke(size));
    }

    // Diagonal marker / pen icon (Screenshots markup tool).
    public static void marker(float cx, float cy, float size, int color) {
        if (!NanoVgRenderer.pathBegin()) return;
        float r = size * 0.42f;
        float t = size * 0.16f;
        // Body: diagonal barrel from top-right to bottom-left tip
        NanoVgRenderer.moveTo(cx - r, cy + r);
        NanoVgRenderer.lineTo(cx - r + t * 1.4f, cy + r - t * 0.35f);
        NanoVgRenderer.lineTo(cx + r, cy - r + t);
        NanoVgRenderer.lineTo(cx + r - t, cy - r);
        NanoVgRenderer.lineTo(cx - r + t * 0.35f, cy + r - t * 1.4f);
        NanoVgRenderer.lineTo(cx - r, cy + r);
        NanoVgRenderer.strokePath(color, stroke(size) * 0.85f);
    }

    // Filled play triangle (Singleplayer).
    public static void play(float cx, float cy, float size, int color) {
        if (!NanoVgRenderer.pathBegin()) return;
        float w = size * 0.38f, h = size * 0.44f;
        NanoVgRenderer.moveTo(cx - w * 0.7f, cy - h);
        NanoVgRenderer.lineTo(cx + w, cy);
        NanoVgRenderer.lineTo(cx - w * 0.7f, cy + h);
        NanoVgRenderer.closePath();
        NanoVgRenderer.fillPath(color);
    }

    // Compass: ring with a small diamond needle (Discover).
    public static void compass(float cx, float cy, float size, int color) {
        if (!NanoVgRenderer.pathBegin()) return;
        NanoVgRenderer.circle(cx, cy, size * 0.4f);
        NanoVgRenderer.strokePath(color, stroke(size) * 0.85f);
        if (!NanoVgRenderer.pathBegin()) return;
        float d = size * 0.26f, t = size * 0.12f;
        NanoVgRenderer.moveTo(cx + d * 0.55f, cy - d);
        NanoVgRenderer.lineTo(cx + d * 0.25f, cy + d * 0.25f);
        NanoVgRenderer.lineTo(cx - d * 0.55f, cy + d);
        NanoVgRenderer.lineTo(cx - d * 0.25f, cy - d * 0.25f);
        NanoVgRenderer.closePath();
        NanoVgRenderer.fillPath(color);
    }

    // Shopping cart (Store).
    public static void cart(float cx, float cy, float size, int color) {
        if (!NanoVgRenderer.pathBegin()) return;
        float s = size * 0.42f;
        NanoVgRenderer.moveTo(cx - s, cy - s * 0.85f);
        NanoVgRenderer.lineTo(cx - s * 0.55f, cy - s * 0.85f);
        NanoVgRenderer.lineTo(cx - s * 0.15f, cy + s * 0.35f);
        NanoVgRenderer.lineTo(cx + s * 0.72f, cy + s * 0.35f);
        NanoVgRenderer.lineTo(cx + s, cy - s * 0.42f);
        NanoVgRenderer.lineTo(cx - s * 0.45f, cy - s * 0.42f);
        NanoVgRenderer.strokePath(color, stroke(size) * 0.85f);
        if (!NanoVgRenderer.pathBegin()) return;
        NanoVgRenderer.circle(cx - s * 0.05f, cy + s * 0.72f, size * 0.09f);
        NanoVgRenderer.circle(cx + s * 0.6f, cy + s * 0.72f, size * 0.09f);
        NanoVgRenderer.fillPath(color);
    }

    // Three ascending bars (Stats / client hub).
    public static void barChart(float cx, float cy, float size, int color) {
        if (!NanoVgRenderer.pathBegin()) return;
        float bw = size * 0.16f, gap = size * 0.1f, base = cy + size * 0.42f;
        float[] heights = {size * 0.42f, size * 0.68f, size * 0.92f};
        for (int i = 0; i < 3; i++) {
            float bx = cx - (bw * 1.5f + gap) + i * (bw + gap);
            NanoVgRenderer.rectPath(bx, base - heights[i], bw, heights[i], bw * 0.35f);
        }
        NanoVgRenderer.fillPath(color);
    }

    public static void chevronDown(float cx, float cy, float size, int color) {
        if (!NanoVgRenderer.pathBegin()) return;
        float h = size * 0.34f;
        NanoVgRenderer.moveTo(cx - h, cy - h * 0.45f);
        NanoVgRenderer.lineTo(cx, cy + h * 0.55f);
        NanoVgRenderer.lineTo(cx + h, cy - h * 0.45f);
        NanoVgRenderer.strokePath(color, stroke(size));
    }

    public static void chevronUp(float cx, float cy, float size, int color) {
        if (!NanoVgRenderer.pathBegin()) return;
        float h = size * 0.34f;
        NanoVgRenderer.moveTo(cx - h, cy + h * 0.45f);
        NanoVgRenderer.lineTo(cx, cy - h * 0.55f);
        NanoVgRenderer.lineTo(cx + h, cy + h * 0.45f);
        NanoVgRenderer.strokePath(color, stroke(size));
    }

    // Three slider lines with knobs (Options).
    public static void sliders(float cx, float cy, float size, int color) {
        if (!NanoVgRenderer.pathBegin()) return;
        float half = size * 0.38f, gap = size * 0.22f;
        for (int i = -1; i <= 1; i++) {
            float y = cy + i * gap;
            NanoVgRenderer.moveTo(cx - half, y);
            NanoVgRenderer.lineTo(cx + half, y);
        }
        NanoVgRenderer.strokePath(color, stroke(size) * 0.8f);
        if (!NanoVgRenderer.pathBegin()) return;
        float r = size * 0.085f;
        NanoVgRenderer.circle(cx - half * 0.35f, cy - gap, r);
        NanoVgRenderer.circle(cx + half * 0.35f, cy, r);
        NanoVgRenderer.circle(cx - half * 0.1f, cy + gap, r);
        NanoVgRenderer.fillPath(color);
    }

    // Power symbol (Quit Game).
    public static void power(float cx, float cy, float size, int color) {
        if (!NanoVgRenderer.pathBegin()) return;
        float r = size * 0.36f;
        NanoVgRenderer.arc(cx, cy + size * 0.04f, r, (float) (-Math.PI / 2 + 0.65), (float) (-Math.PI / 2 + Math.PI * 2 - 0.65));
        NanoVgRenderer.strokePath(color, stroke(size) * 0.85f);
        if (!NanoVgRenderer.pathBegin()) return;
        NanoVgRenderer.moveTo(cx, cy - r * 1.25f);
        NanoVgRenderer.lineTo(cx, cy - r * 0.08f);
        NanoVgRenderer.strokePath(color, stroke(size) * 0.85f);
    }

    // T-shirt outline (Leather Cosmetics button).
    public static void shirt(float cx, float cy, float size, int color) {
        if (!NanoVgRenderer.pathBegin()) return;
        float s = size;
        NanoVgRenderer.moveTo(cx - s * 0.15f, cy - s * 0.34f);
        NanoVgRenderer.lineTo(cx - s * 0.44f, cy - s * 0.16f);
        NanoVgRenderer.lineTo(cx - s * 0.30f, cy + s * 0.04f);
        NanoVgRenderer.lineTo(cx - s * 0.20f, cy - s * 0.05f);
        NanoVgRenderer.lineTo(cx - s * 0.20f, cy + s * 0.36f);
        NanoVgRenderer.lineTo(cx + s * 0.20f, cy + s * 0.36f);
        NanoVgRenderer.lineTo(cx + s * 0.20f, cy - s * 0.05f);
        NanoVgRenderer.lineTo(cx + s * 0.30f, cy + s * 0.04f);
        NanoVgRenderer.lineTo(cx + s * 0.44f, cy - s * 0.16f);
        NanoVgRenderer.lineTo(cx + s * 0.15f, cy - s * 0.34f);
        NanoVgRenderer.lineTo(cx + s * 0.06f, cy - s * 0.34f);
        NanoVgRenderer.lineTo(cx + s * 0.06f, cy - s * 0.24f);
        NanoVgRenderer.lineTo(cx - s * 0.06f, cy - s * 0.24f);
        NanoVgRenderer.lineTo(cx - s * 0.06f, cy - s * 0.34f);
        NanoVgRenderer.closePath();
        NanoVgRenderer.strokePath(color, stroke(size) * 0.8f);
    }
}
