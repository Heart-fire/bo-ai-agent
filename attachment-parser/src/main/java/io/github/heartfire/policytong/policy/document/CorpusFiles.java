package io.github.heartfire.policytong.policy.document;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.UUID;

/** 原件与清单共用的文件规则。 */
public final class CorpusFiles {
    public static final ObjectMapper JSON = new ObjectMapper(JsonFactory.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build())
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    private CorpusFiles() { }

    public static String hash(byte[] bytes) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
        catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    public static UUID id(String value) {
        return UUID.nameUUIDFromBytes(value.getBytes(StandardCharsets.UTF_8));
    }

    public static Path resolve(Path root, String relative) throws IOException {
        Path base = root.toRealPath();
        Path key = Path.of(relative);
        Path result = base.resolve(key).normalize();
        if (key.isAbsolute() || !result.startsWith(base) || !result.toRealPath().startsWith(base))
            throw new IOException("原件必须位于数据集目录内");
        return result;
    }

    public static String rawKey(byte[] bytes, boolean html) {
        return "raw/" + (html ? "html/" : "files/") + hash(bytes) + (html ? ".html" : ".bin");
    }

    public static String manifestKey(String batchId) {
        if (batchId == null || !batchId.matches("[a-zA-Z0-9_-]{1,100}"))
            throw new IllegalArgumentException("批次号不符合要求");
        return "batches/" + batchId + "/manifest.jsonl";
    }

    public static String normalizeKey(String key) {
        if (key == null || key.isBlank() || key.startsWith("/") || key.contains("\\") || key.contains("\0"))
            throw new IllegalArgumentException("对象键无效");
        for (String part : key.split("/"))
            if (part.isEmpty() || ".".equals(part) || "..".equals(part))
                throw new IllegalArgumentException("对象键无效");
        return key;
    }

    public static String saveRaw(Path root, byte[] bytes, boolean html) throws IOException {
        String key = rawKey(bytes, html);
        Path base = root.toRealPath();
        Path target = base.resolve(key);
        Files.createDirectories(target.getParent());
        if (!target.getParent().toRealPath().startsWith(base)) throw new IOException("原件目录越界");
        Path temporary = Files.createTempFile(target.getParent(), ".raw-", ".tmp");
        try {
            Files.write(temporary, bytes);
            if (!Files.exists(target)) {
                try { Files.move(temporary, target, java.nio.file.StandardCopyOption.ATOMIC_MOVE); }
                catch (java.nio.file.AtomicMoveNotSupportedException e) { throw new IOException("原件目录不支持原子发布", e); }
                catch (java.nio.file.FileAlreadyExistsException ignored) { }
            }
            if (!target.toRealPath().startsWith(base) || !hash(Files.readAllBytes(target)).equals(hash(bytes)))
                throw new IOException("已有原件位置或哈希不一致");
        } finally {
            Files.deleteIfExists(temporary);
        }
        return key;
    }
}
