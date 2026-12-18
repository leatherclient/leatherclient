package com.leatherclient.mod.hud;

import com.leatherclient.mod.config.LeatherConfig;
import com.leatherclient.mod.util.GuiScale;
import com.leatherclient.mod.util.NanoVgRenderer;
import com.leatherclient.mod.util.RoundedUtil;
import com.leatherclient.mod.util.TextUtil;
import com.leatherclient.mod.util.UiRender;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.DrawContext;

import java.util.concurrent.CopyOnWriteArrayList;

// Top-right message popups: a dark translucent card per message - the sender's picture (or an initial tile),
// a coloured source tag (DCP / Leather) + their name, and the message below. Newest on top, up to MAX stacked;
// each slides in, stays a few seconds, then fades. Drawn smoothly through NanoVG (renderNvg, called from the
// framebuffer hook); render(DrawContext) is only a fallback if NanoVG isn't running. push() is thread-safe.
public final class Toasts {
    private Toasts() {}

    private static final class Toast {
        final String source, name, text, imageKey, imageUrl, skin;
        final int tagColor;
        final boolean offline; // cracked/offline sender: show an [O] marker before the name
        final long at = System.currentTimeMillis();
        Toast(String source, int tagColor, String name, boolean offline, String text, String imageKey, String imageUrl, String skin) {
            this.offline = offline;
            this.source = source; this.tagColor = tagColor; this.name = name; this.text = text;
            this.imageKey = imageKey; this.imageUrl = imageUrl; this.skin = skin;
        }
    }

    private static final int MAX = 4;
    private static final long SLIDE_IN = 220, LIFE = 5500, FADE = 450;
    private static final CopyOnWriteArrayList<Toast> toasts = new CopyOnWriteArrayList<>();

    // imageKey/imageUrl: a public avatar or icon (cached under imageKey); skin: a Minecraft username for a skin head. All optional.
    public static void push(String source, int tagColor, String name, String text, String imageKey, String imageUrl, String skin) {
        push(source, tagColor, name, false, text, imageKey, imageUrl, skin);
    }

    public static void push(String source, int tagColor, String name, boolean offline, String text, String imageKey, String imageUrl, String skin) {
        toasts.add(0, new Toast(source, tagColor, clean(name), offline, clean(text), imageKey, imageUrl, skin));
        while (toasts.size() > MAX) toasts.remove(toasts.size() - 1);
    }

    private static String clean(String s) {
        return NanoVgRenderer.forGameFont(s == null ? "" : s.replace('\n', ' ').trim());
    }

    private static int alpha(int argb, float a) {
        int base = argb >>> 24;
        return (Math.max(0, Math.min(255, Math.round(base * a))) << 24) | (argb & 0xFFFFFF);
    }

    public static boolean active() {
        long now = System.currentTimeMillis();
        for (Toast t : toasts) if (now - t.at > LIFE) toasts.remove(t);
        return !toasts.isEmpty();
    }

    // Same margin as the right edge, unless vanilla's potion-effect icons occupy the top-right corner.
    private static int topOffset(MinecraftClient mc) {
        try {
            if (mc.player != null && !com.leatherclient.bridge.EntityCompat.getActivePotionEffects(mc.player).isEmpty()) return 34;
        } catch (Throwable ignored) {}
        return 8;
    }

    private static float fadeOf(long age) { return age > LIFE - FADE ? (LIFE - age) / (float) FADE : 1f; }

    private static float slideOf(long age) {
        return age < SLIDE_IN ? 1f - (float) Math.pow(1f - age / (float) SLIDE_IN, 3) : 1f; // ease-out
    }

    private static int tileColor(String name) {
        int[] palette = {0xFF3B82F6, 0xFF8B5CF6, 0xFF10B981, 0xFFF59E0B, 0xFFEF4444, 0xFFEC4899, 0xFF06B6D4};
        return palette[Math.floorMod(name == null ? 0 : name.hashCode(), palette.length)];
    }

    // NanoVG (smooth)

    // Inside an open NanoVG frame; coordinates are GUI units.
    public static void renderNvg() {
        if (toasts.isEmpty()) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        int screenW = com.leatherclient.bridge.RenderCompat.getScaledWidth(mc);
        if (screenW <= 0) return;
        int w = Math.max(170, Math.min(230, (int) (screenW * 0.45)));
        int h = 36, gap = 5, margin = 8, top = topOffset(mc);
        long now = System.currentTimeMillis();
        int row = 0;
        for (Toast t : toasts) {
            long age = now - t.at;
            if (age > LIFE) { toasts.remove(t); continue; }
            float fade = fadeOf(age);
            int x = screenW - margin - w + Math.round((1f - slideOf(age)) * (w + margin)) + Math.round((1f - fade) * 14);
            int y = top + row * (h + gap);
            row++;

            UiRender.roundedRect(x, y, w, h, 8, alpha(0xD0101014, fade));

            // picture: Minecraft skin or public image, else a coloured initial tile
            int img = -1;
            if (t.skin != null && !t.skin.isEmpty()) img = UiRender.skin(t.skin);
            else if (t.imageUrl != null) img = UiRender.remoteImage(t.imageKey != null ? t.imageKey : t.imageUrl, t.imageUrl);
            if (img >= 0) UiRender.image(img, x + 8, y + 6, 24, 24, 12f, fade);
            else {
                UiRender.roundedRect(x + 8, y + 6, 24, 24, 12, alpha(tileColor(t.name), fade));
                String initial = t.name.isEmpty() ? "?" : new String(Character.toChars(t.name.codePointAt(0))).toUpperCase();
                UiRender.textCentered(initial, x + 20, y + 18, alpha(0xFFFFFFFF, fade), 9.5f);
            }

            int tx = x + 40, max = w - 40 - 10;
            int tagW = UiRender.width(t.source, 7.5f);
            UiRender.text(t.source, tx, y + 9, alpha(t.tagColor, fade), 7.5f);
            UiRender.text(fitNvg((t.offline ? "[O] " : "") + t.name, 7.5f, max - tagW - 6), tx + tagW + 6, y + 9, alpha(0xFFB4B4BC, fade), 7.5f);
            UiRender.text(fitNvg(t.text, 8.5f, max), tx, y + 21, alpha(0xFFFFFFFF, fade), 8.5f);
        }
    }

    private static String fitNvg(String s, float size, int maxWidth) {
        if (UiRender.width(s, size) <= maxWidth) return s;
        String cut = s;
        while (cut.length() > 1 && UiRender.width(cut + "…", size) > maxWidth) {
            int n = cut.length();
            cut = cut.substring(0, n >= 2 && Character.isLowSurrogate(cut.charAt(n - 1)) ? n - 2 : n - 1);
        }
        return cut + "…";
    }

    // game drawing (used everywhere except while the Leather menu is open)

    // Real pixels per toast unit. Shapes are drawn 1:1 with the framebuffer (so corners and the tile are smooth at
    // any GUI scale) and text at this fixed size, so popups look the same whatever GUI scale is set.
    private static final float T = 2f;

    public static void render(DrawContext ctx) {
        if (toasts.isEmpty()) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        int guiW = com.leatherclient.bridge.RenderCompat.getScaledWidth(mc);
        if (guiW <= 0) return;
        // If the matrix stack can't be driven on this version, lay out in plain GUI units like before.
        boolean hiRes = GuiScale.push(ctx, 1f);
        if (hiRes) GuiScale.pop(ctx);
        float gs = hiRes ? GuiScale.guiScale() : T;
        // Toast units: the screen width measured in T-pixel steps, so layout is independent of the GUI scale.
        int screenW = Math.round(guiW * gs / T);
        int w = Math.max(150, Math.min(210, (int) (screenW * 0.45)));
        int h = 30, gap = 4, margin = 8, top = Math.round(topOffset(mc) * gs / T);
        long now = System.currentTimeMillis();
        int row = 0;
        for (Toast t : toasts) {
            long age = now - t.at;
            if (age > LIFE) { toasts.remove(t); continue; }
            float fade = fadeOf(age);
            if (fade < 0.04f) continue; // vanilla text treats near-zero alpha as opaque
            int x = screenW - margin - w + Math.round((1f - slideOf(age)) * (w + margin)) + Math.round((1f - fade) * 14);
            int y = top + row * (h + gap);
            row++;
            int tx = x + 30, max = w - 30 - 8;

            // shapes, in real pixels
            boolean hi = hiRes && GuiScale.push(ctx, 1f);
            float k = hi ? T : 1f; // real pixels per toast unit while drawing shapes
            int rad = Math.round((LeatherConfig.getCornerRadius() + 1) * k);
            RoundedUtil.drawRoundedRect(ctx, Math.round(x * k), Math.round(y * k), Math.round(w * k), Math.round(h * k), rad, alpha(0xCC101014, fade));
            RoundedUtil.drawRoundedRect(ctx, Math.round((x + 6) * k), Math.round((y + 6) * k), Math.round(18 * k), Math.round(18 * k), Math.round(9 * k), alpha(tileColor(t.name), fade));
            if (hi) GuiScale.pop(ctx);

            // text, at the fixed toast size
            boolean scaled = hiRes && GuiScale.push(ctx, T);
            String initial = t.name.isEmpty() ? "?" : new String(Character.toChars(t.name.codePointAt(0))).toUpperCase();
            int iw = com.leatherclient.bridge.RenderCompat.getStringWidth(mc.textRenderer, initial);
            TextUtil.drawTextWithShadow(ctx, mc.textRenderer, initial, x + 6 + (18 - iw) / 2, y + 11, alpha(0xFFFFFFFF, fade));
            TextUtil.drawTextWithShadow(ctx, mc.textRenderer, t.source, tx, y + 5, alpha(t.tagColor, fade));
            int sw = com.leatherclient.bridge.RenderCompat.getStringWidth(mc.textRenderer, t.source) + 4;
            TextUtil.drawTextWithShadow(ctx, mc.textRenderer, fit(mc, (t.offline ? "[O] " : "") + t.name, max - sw), tx + sw, y + 5, alpha(0xFFB4B4BC, fade));
            TextUtil.drawTextWithShadow(ctx, mc.textRenderer, fit(mc, t.text, max), tx, y + 16, alpha(0xFFFFFFFF, fade));
            if (scaled) GuiScale.pop(ctx);
        }
    }

    private static String fit(MinecraftClient mc, String s, int maxWidth) {
        if (com.leatherclient.bridge.RenderCompat.getStringWidth(mc.textRenderer, s) <= maxWidth) return s;
        String cut = s;
        while (cut.length() > 1 && com.leatherclient.bridge.RenderCompat.getStringWidth(mc.textRenderer, cut + "…") > maxWidth) {
            int n = cut.length();
            cut = cut.substring(0, n >= 2 && Character.isLowSurrogate(cut.charAt(n - 1)) ? n - 2 : n - 1);
        }
        return cut + "…";
    }
}
