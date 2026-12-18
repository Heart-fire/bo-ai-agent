package io.github.heartfire.policytong.policy.parsing;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

/**
 * 图片送 MinerU 前的格式预处理：WebP 转为白底 JPEG（MinerU 上传文件名仅接受 jpg/png/pdf 等），
 * png/jpeg 原样透传；限制像素数防止超大图占用内存。
 */
public final class ImagePreprocessor {
    private static final long MAX_PIXELS = 40_000_000L; // 约 8000×5000
    private static final long MAX_OUTPUT_BYTES = 20_000_000L;

    public record Prepared(byte[] bytes, String mimeType, String extension) { }

    private ImagePreprocessor() { }

    public static Prepared prepareForMineru(byte[] bytes, String mimeType) throws AttachmentParseException {
        if (bytes == null || bytes.length == 0) {
            throw new AttachmentParseException(AttachmentParseException.Kind.REJECTED, "图片内容为空");
        }
        String mime = mimeType == null ? "" : mimeType.toLowerCase(java.util.Locale.ROOT);
        if ("image/png".equals(mime)) {
            return new Prepared(bytes, "image/png", "png");
        }
        if ("image/jpeg".equals(mime) || "image/jpg".equals(mime)) {
            return new Prepared(bytes, "image/jpeg", "jpg");
        }
        if (!"image/webp".equals(mime)) {
            throw new AttachmentParseException(AttachmentParseException.Kind.REJECTED, "不支持的图片类型：" + mimeType);
        }
        try {
            BufferedImage source = ImageIO.read(new ByteArrayInputStream(bytes));
            if (source == null) {
                throw new IOException("无法解码 WebP 图片");
            }
            long pixels = (long) source.getWidth() * source.getHeight();
            if (pixels <= 0 || pixels > MAX_PIXELS) {
                throw new AttachmentParseException(AttachmentParseException.Kind.REJECTED,
                        "图片尺寸过大，无法转换", java.util.Map.of("width", source.getWidth(), "height", source.getHeight()));
            }
            BufferedImage rgb = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_RGB);
            Graphics2D graphics = rgb.createGraphics();
            try {
                graphics.setColor(Color.WHITE);
                graphics.fillRect(0, 0, rgb.getWidth(), rgb.getHeight());
                graphics.drawImage(source, 0, 0, null);
            } finally {
                graphics.dispose();
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            if (!ImageIO.write(rgb, "jpg", out)) {
                throw new IOException("缺少 JPEG 编码器");
            }
            byte[] jpeg = out.toByteArray();
            if (jpeg.length == 0 || jpeg.length > MAX_OUTPUT_BYTES) {
                throw new AttachmentParseException(AttachmentParseException.Kind.REJECTED, "WebP 转换后图片超过大小限制");
            }
            return new Prepared(jpeg, "image/jpeg", "jpg");
        } catch (AttachmentParseException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new AttachmentParseException(AttachmentParseException.Kind.REJECTED, "WebP 图片无法转换");
        }
    }
}
