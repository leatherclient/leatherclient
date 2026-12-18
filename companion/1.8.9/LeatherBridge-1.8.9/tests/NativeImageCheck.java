import net.minecraft.client.texture.NativeImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import javax.imageio.ImageIO;

public class NativeImageCheck {
    public static void main(String[] args) throws Exception {
        try (NativeImage source = new NativeImage(2, 2, true);
             NativeImage resized = new NativeImage(4, 4, true)) {
            source.getBufferedImage().setRGB(1, 1, 0x804488cc);
            source.resizeSubRectTo(1, 1, 1, 1, resized);
            for (int y = 0; y < 4; y++) for (int x = 0; x < 4; x++) {
                if (resized.getBufferedImage().getRGB(x, y) != 0x804488cc)
                    throw new AssertionError("Crop/resize lost cape pixels or alpha");
            }
            ByteArrayOutputStream png = new ByteArrayOutputStream();
            ImageIO.write(resized.getBufferedImage(), "png", png);
            try (NativeImage decoded = NativeImage.read(new ByteArrayInputStream(png.toByteArray()))) {
                if (decoded.getWidth() != 4 || decoded.getHeight() != 4
                        || decoded.getBufferedImage().getRGB(0, 0) != 0x804488cc)
                    throw new AssertionError("PNG decoding lost pixels");
            }
        }
        try {
            NativeImage.read(new ByteArrayInputStream(new byte[0]));
            throw new AssertionError("Invalid image accepted");
        } catch (java.io.IOException expected) {}
        System.out.println("Legacy cape image checks passed");
    }
}
