package net.minecraft.client.texture;

import java.io.InputStream;
import java.io.IOException;
import java.awt.image.BufferedImage;
import java.awt.Graphics2D;
import javax.imageio.ImageIO;

public class NativeImage implements AutoCloseable {
    private final BufferedImage image;
    public NativeImage() { this(1, 1, true); }
    public NativeImage(int width, int height, boolean useStencils) {
        image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
    }
    private NativeImage(BufferedImage image) { this.image = image; }
    public static NativeImage read(InputStream in) throws IOException {
        BufferedImage image = ImageIO.read(in);
        if (image == null) throw new IOException("Unsupported image format");
        return new NativeImage(image);
    }
    public BufferedImage getBufferedImage() { return image; }
    public int getWidth() { return image.getWidth(); }
    public int getHeight() { return image.getHeight(); }
    public void resizeSubRectTo(int x, int y, int w, int h, NativeImage dest) {
        Graphics2D graphics = dest.image.createGraphics();
        try {
            graphics.setComposite(java.awt.AlphaComposite.Src);
            graphics.drawImage(image, 0, 0, dest.getWidth(), dest.getHeight(), x, y, x + w, y + h, null);
        } finally { graphics.dispose(); }
    }
    @Override
    public void close() { image.flush(); }
}
