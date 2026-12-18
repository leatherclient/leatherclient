package com.leatherclient.mod.browse;

import com.twelvemonkeys.imageio.plugins.webp.WebPImageReaderSpi;

import javax.imageio.ImageIO;
import javax.imageio.spi.IIORegistry;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;

// Fetches a Modrinth icon as bytes NanoVG's stb_image can read. PNG/JPEG pass straight through; WebP and GIF
// (most Modrinth icons) are decoded with ImageIO, downscaled and re-encoded as PNG. Runs on the image worker thread.
public final class BrowseIcons {
    private BrowseIcons() {}

    private static final int MAX_BYTES = 4 * 1024 * 1024;
    private static final int SIZE = 64; // drawn at 32, so 2x is crisp on high GUI scales

    static {
        // The jar-in-jar'd plugin isn't on ImageIO's service-loader path under Fabric, so register it directly.
        IIORegistry.getDefaultInstance().registerServiceProvider(new WebPImageReaderSpi());
    }

    public static byte[] load(String url) throws Exception {
        HttpURLConnection c = Modrinth.open(url);
        byte[] raw;
        try (InputStream in = c.getInputStream()) {
            raw = in.readNBytes(MAX_BYTES);
        } finally {
            c.disconnect();
        }
        if (isPng(raw) || isJpeg(raw)) return raw;
        BufferedImage img = ImageIO.read(new ByteArrayInputStream(raw)); // first frame for GIFs
        if (img == null) return null;
        BufferedImage out = new BufferedImage(SIZE, SIZE, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(img, 0, 0, SIZE, SIZE, null);
        g.dispose();
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        ImageIO.write(out, "png", png);
        return png.toByteArray();
    }

    private static boolean isPng(byte[] b) { return b.length > 4 && (b[0] & 0xFF) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G'; }
    private static boolean isJpeg(byte[] b) { return b.length > 2 && (b[0] & 0xFF) == 0xFF && (b[1] & 0xFF) == 0xD8; }
}
