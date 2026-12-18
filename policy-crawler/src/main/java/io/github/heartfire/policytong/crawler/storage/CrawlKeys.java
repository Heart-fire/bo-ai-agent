package io.github.heartfire.policytong.crawler.storage;

/** 对象键与内容哈希规则。 */
public final class CrawlKeys {
    private CrawlKeys() { }

    public static String normalizeKey(String key) {
        if (key == null || key.isBlank() || key.startsWith("/") || key.contains("\\") || key.contains("\0")) {
            throw new IllegalArgumentException("对象键无效");
        }
        for (String part : key.split("/")) {
            if (part.isEmpty() || ".".equals(part) || "..".equals(part)) {
                throw new IllegalArgumentException("对象键无效");
            }
        }
        return key;
    }

    public static String sha256(byte[] bytes) {
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
