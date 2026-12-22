package com.grupix.media;

import static org.assertj.core.api.Assertions.assertThat;

import com.grupix.media.ImageProcessor.ProcessedImage;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

class ImageProcessorTest {

    private final ImageProcessor processor = new ImageProcessor();

    @Test
    void fitsTallImageInWhiteSquareWithoutCropping() throws Exception {
        BufferedImage out = format(red(300, 500), ImageFormat.SQUARE_FIT, 500);
        assertWhite(out, 20, 250);
        assertWhite(out, 480, 250);
        assertRed(out, 250, 5);
        assertRed(out, 250, 495);
    }

    @Test
    void cropsToTheCenterAndLimitsTheSize() throws Exception {
        assertRed(format(red(300, 500), ImageFormat.SQUARE_CROP, 300), 5, 5);
        format(red(2000, 1000), ImageFormat.SQUARE_FIT, ImageProcessor.SQUARE_MAX_SIDE);
    }

    @Test
    void keepsOriginalAndAlreadySquareImages() throws Exception {
        byte[] tall = red(30, 50);
        assertThat(processor.format(tall, "image/png", ImageFormat.ORIGINAL).bytes()).isSameAs(tall);
        byte[] square = red(50, 50);
        assertThat(processor.format(square, "image/png", ImageFormat.SQUARE_FIT).bytes()).isSameAs(square);
    }

    private BufferedImage format(byte[] input, ImageFormat format, int side) throws Exception {
        ProcessedImage out = processor.format(input, "image/png", format);
        assertThat(out.contentType()).isEqualTo("image/jpeg");
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(out.bytes()));
        assertThat(image.getWidth()).isEqualTo(side);
        assertThat(image.getHeight()).isEqualTo(side);
        return image;
    }

    private static void assertWhite(BufferedImage image, int x, int y) {
        Color c = new Color(image.getRGB(x, y));
        assertThat(Math.min(c.getGreen(), c.getBlue())).isGreaterThan(245);
    }

    private static void assertRed(BufferedImage image, int x, int y) {
        Color c = new Color(image.getRGB(x, y));
        assertThat(c.getRed()).isGreaterThan(200);
        assertThat(c.getGreen()).isLessThan(60);
    }

    private static byte[] red(int w, int h) throws Exception {
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        var g = image.createGraphics();
        g.setColor(Color.RED);
        g.fillRect(0, 0, w, h);
        g.dispose();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }
}
