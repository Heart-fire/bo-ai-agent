package io.github.heartfire.policytong.policy.parsing;

import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class ImagePreprocessorTest {
    @Test
    void convertsWebpToJpegKeepingDimensions() throws Exception {
        byte[] webp = sampleWebp();
        assertEquals("image/webp", MimeDetector.detect(webp, "chart.webp"));
        var prepared = ImagePreprocessor.prepareForMineru(webp, "image/webp");
        assertEquals("image/jpeg", prepared.mimeType());
        assertEquals("jpg", prepared.extension());
        assertTrue(prepared.bytes().length > 2);
        assertEquals((byte) 0xFF, prepared.bytes()[0]);
        assertEquals((byte) 0xD8, prepared.bytes()[1]);
        BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(prepared.bytes()));
        assertNotNull(decoded);
        assertEquals(80, decoded.getWidth());
        assertEquals(60, decoded.getHeight());
    }

    @Test
    void passesPngAndJpegThroughAndRejectsOtherTypesOrCorruptBytes() throws Exception {
        byte[] png;
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            ImageIO.write(new BufferedImage(10, 10, BufferedImage.TYPE_INT_RGB), "png", out);
            png = out.toByteArray();
        }
        assertSame(png, ImagePreprocessor.prepareForMineru(png, "image/png").bytes());
        assertEquals("image/jpeg", ImagePreprocessor.prepareForMineru(png, "image/jpeg").mimeType());
        assertEquals(AttachmentParseException.Kind.REJECTED,
                assertThrows(AttachmentParseException.class, () -> ImagePreprocessor.prepareForMineru(png, "image/gif")).kind());
        assertEquals(AttachmentParseException.Kind.REJECTED,
                assertThrows(AttachmentParseException.class, () -> ImagePreprocessor.prepareForMineru(new byte[]{1, 2, 3}, "image/webp")).kind());
    }

    private static byte[] sampleWebp() throws Exception {
        BufferedImage image = new BufferedImage(80, 60, BufferedImage.TYPE_INT_RGB);
        Random random = new Random(7);
        for (int y = 0; y < 60; y++) {
            for (int x = 0; x < 80; x++) {
                image.setRGB(x, y, random.nextInt(0xFFFFFF));
            }
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertTrue(ImageIO.write(image, "webp", out), "需要 webp-imageio 写入器");
        return out.toByteArray();
    }
}
