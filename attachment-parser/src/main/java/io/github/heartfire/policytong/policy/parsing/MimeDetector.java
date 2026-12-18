package io.github.heartfire.policytong.policy.parsing;

import org.apache.tika.Tika;

import java.util.Locale;

/** MIME 探测：字节与文件名优先，声明类型仅在无法判定时兜底。 */
public final class MimeDetector {
    private static final Tika TIKA = new Tika();

    private MimeDetector() { }

    public static String detect(byte[] bytes, String fileName) {
        if (bytes == null || bytes.length == 0) {
            return null;
        }
        String mime = fileName == null || fileName.isBlank()
                ? TIKA.detect(bytes) : TIKA.detect(bytes, fileName);
        return normalize(mime);
    }

    public static String detect(byte[] bytes) {
        return detect(bytes, null);
    }

    /** 探测结果为空或 octet-stream 时才参考来源声明；字节探测成功时不被声明覆盖。 */
    public static String detect(byte[] bytes, String fileName, String declaredContentType) {
        String detected = detect(bytes, fileName);
        if (detected != null && !"application/octet-stream".equals(detected)) {
            return detected;
        }
        String declared = normalize(declaredContentType);
        return declared == null || declared.isBlank() ? detected : declared;
    }

    public static String normalize(String mime) {
        if (mime == null) {
            return null;
        }
        int semicolon = mime.indexOf(';');
        String value = (semicolon >= 0 ? mime.substring(0, semicolon) : mime).trim().toLowerCase(Locale.ROOT);
        return value.isEmpty() ? null : value;
    }
}
