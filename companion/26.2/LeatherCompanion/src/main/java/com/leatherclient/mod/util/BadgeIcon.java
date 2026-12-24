package com.leatherclient.mod.util;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

// Builds the real badge icon PNG in memory: the server's fill + outline masks composited the same way
// the website and admin panel do (fill tinted with the badge colour, outline laid over it). The menu
// feeds this to UiRender.asyncImage, so badge tiles show the actual icon art instead of a stand-in.
public final class BadgeIcon {

    private BadgeIcon() {}

    public static byte[] compose(String fillUrl, String outlineUrl, String colorHex) {
        try {
            BufferedImage fill = ImageIO.read(new ByteArrayInputStream(download(fillUrl)));
            BufferedImage outline = ImageIO.read(new ByteArrayInputStream(download(outlineUrl)));
            if (fill == null || outline == null) return null;

            int w = fill.getWidth(), h = fill.getHeight();
            int rgb = parseRgb(colorHex);
            int tintR = (rgb >> 16) & 0xFF, tintG = (rgb >> 8) & 0xFF, tintB = rgb & 0xFF;

            BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    int f = fill.getRGB(x, y);
                    int o = x < outline.getWidth() && y < outline.getHeight() ? outline.getRGB(x, y) : 0;
                    float fa = ((f >>> 24) & 0xFF) / 255f;
                    float oa = ((o >>> 24) & 0xFF) / 255f;
                    float a = oa + fa * (1f - oa);
                    if (a <= 0f) continue;
                    int r = channel(fa, oa, a, tintR, (o >> 16) & 0xFF);
                    int g = channel(fa, oa, a, tintG, (o >> 8) & 0xFF);
                    int b = channel(fa, oa, a, tintB, o & 0xFF);
                    out.setRGB(x, y, (Math.round(a * 255f) << 24) | (r << 16) | (g << 8) | b);
                }
            }
            ByteArrayOutputStream png = new ByteArrayOutputStream();
            ImageIO.write(out, "png", png);
            return png.toByteArray();
        } catch (Throwable t) {
            return null;
        }
    }

    private static int channel(float fa, float oa, float a, int tint, int outline) {
        return Math.max(0, Math.min(255, Math.round((outline * oa + tint * fa * (1f - oa)) / a)));
    }

    private static byte[] download(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestProperty("User-Agent", "LeatherCompanion");
        c.setConnectTimeout(5000);
        c.setReadTimeout(8000);
        if (c.getResponseCode() / 100 != 2) throw new java.io.IOException("HTTP " + c.getResponseCode());
        try (InputStream is = c.getInputStream()) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
            return bos.toByteArray();
        } finally {
            c.disconnect();
        }
    }

    // "#RRGGBB" (or bare RRGGBB) to 0xRRGGBB; anything unreadable falls back to white like the server.
    public static int parseRgb(String hex) {
        if (hex == null) return 0xFFFFFF;
        String h = hex.startsWith("#") ? hex.substring(1) : hex;
        try {
            return h.length() == 6 ? Integer.parseInt(h, 16) : 0xFFFFFF;
        } catch (NumberFormatException e) {
            return 0xFFFFFF;
        }
    }

    // 0xAARRGGBB tint for placeholder shapes.
    public static int tint(String hex, float alpha) {
        return (Math.round(Math.max(0f, Math.min(1f, alpha)) * 255f) << 24) | parseRgb(hex);
    }
}
