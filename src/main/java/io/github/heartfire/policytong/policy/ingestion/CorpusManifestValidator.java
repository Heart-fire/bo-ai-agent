package io.github.heartfire.policytong.policy.ingestion;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.heartfire.policytong.policy.document.CorpusFiles;
import io.github.heartfire.policytong.policy.document.ObjectStore;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;

/** 校验采集清单与原件；不连接数据库或模型。支持本地目录与对象存储，兼容 1.0 与 2.0 版清单。 */
public final class CorpusManifestValidator {
    private final ObjectMapper mapper = new ObjectMapper(JsonFactory.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build())
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    public record Issue(long line, String field, String message) { }

    public record Report(boolean valid, long totalRecords, long validRecords, long invalidRecords,
                         long successfulFetchRecords, long unchangedRecords, long failedFetchRecords,
                         long verifiedFileReferences, int distinctVerifiedHashes, List<Issue> issues) { }

    private interface FileVerifier {
        long verify(JsonNode node, String prefix, long line, boolean requireBytes,
                    List<Issue> issues, Set<String> verifiedHashes) throws IOException;

        long verifyRef(JsonNode node, String prefix, String pathField, String shaField, boolean required,
                       long line, List<Issue> issues, Set<String> verifiedHashes) throws IOException;
    }

    public Report validate(Path datasetRoot, Path manifest) throws IOException {
        Path root = datasetRoot.toRealPath();
        if (!Files.isDirectory(root)) {
            throw new IOException("数据集路径必须是目录");
        }
        Path manifestPath = manifest.isAbsolute() ? manifest : root.resolve(manifest);
        try (var reader = Files.newBufferedReader(manifestPath, StandardCharsets.UTF_8)) {
            return validateLines(reader, new PathVerifier(root));
        }
    }

    /** 从对象存储（MinIO / LocalObjectStore）读取清单并校验原件。 */
    public Report validate(ObjectStore store, String manifestKey) throws IOException {
        byte[] content = store.get(manifestKey);
        try (var reader = new BufferedReader(new InputStreamReader(new ByteArrayInputStream(content), StandardCharsets.UTF_8))) {
            return validateLines(reader, new StoreVerifier(store));
        }
    }

    private Report validateLines(BufferedReader reader, FileVerifier verifier) throws IOException {
        List<Issue> issues = new ArrayList<>();
        Set<String> verifiedHashes = new HashSet<>();
        long records = 0, valid = 0, successful = 0, unchanged = 0, failed = 0, references = 0;
        String line;
        while ((line = reader.readLine()) != null) {
            records++;
            if (records == 1 && line.startsWith("\uFEFF")) {
                line = line.substring(1);
            }
            int before = issues.size();
            JsonNode entry;
            try {
                entry = mapper.readTree(line);
            } catch (IOException e) {
                issues.add(new Issue(records, "$", "内容不是有效 JSON，或存在重复字段"));
                continue;
            }
            if (entry == null || !entry.isObject()) {
                issues.add(new Issue(records, "$", "每行必须包含一个 JSON 对象"));
                continue;
            }
            String schema = requiredText(entry, "schema_version", records, issues);
            boolean schema2 = "2.0".equals(schema);
            if (schema != null && !"1.0".equals(schema) && !"2.0".equals(schema)) {
                issues.add(new Issue(records, "schema_version", "目前只支持 1.0 或 2.0 版清单"));
            }
            requiredText(entry, "batch_id", records, issues);
            requiredText(entry, "source_id", records, issues);
            validateUrl(entry, "url", records, issues);
            if (entry.hasNonNull("final_url")) {
                validateUrl(entry, "final_url", records, issues);
            }
            String fetchedAt = requiredText(entry, "fetched_at", records, issues);
            if (fetchedAt != null) {
                try {
                    OffsetDateTime.parse(fetchedAt);
                } catch (DateTimeParseException e) {
                    issues.add(new Issue(records, "fetched_at", "时间必须包含时区，例如 2026-11-29T10:00:00+08:00"));
                }
            }
            JsonNode status = entry.get("http_status");
            if (status == null) {
                issues.add(new Issue(records, "http_status", "必须提供状态；网络失败时填写 null"));
            } else if (status.isNull()) {
                failed++;
                requiredText(entry, "fetch_error", records, issues);
            } else if (!status.isIntegralNumber() || !status.canConvertToInt()
                    || status.intValue() < 100 || status.intValue() > 599) {
                issues.add(new Issue(records, "http_status", "状态必须是整数或 null"));
            } else if (status.intValue() == 304) {
                unchanged++;
                references += schema2
                        ? verifyV2Entry(entry, records, issues, verifier, verifiedHashes)
                        : verifier.verify(entry, "", records, true, issues, verifiedHashes);
            } else if (status.intValue() >= 200 && status.intValue() < 300) {
                successful++;
                requiredText(entry, "content_type", records, issues);
                references += schema2
                        ? verifyV2Entry(entry, records, issues, verifier, verifiedHashes)
                        : verifier.verify(entry, "", records, true, issues, verifiedHashes);
            } else {
                failed++;
                requiredText(entry, "fetch_error", records, issues);
            }
            JsonNode links = entry.get("links");
            if (links != null && !links.isNull()) {
                if (!links.isArray()) {
                    issues.add(new Issue(records, "links", "必须是数组"));
                } else {
                    for (int i = 0; i < links.size(); i++) {
                        JsonNode link = links.get(i);
                        String prefix = "links[" + i + "].";
                        if (!link.isObject()) {
                            issues.add(new Issue(records, prefix, "必须是对象"));
                            continue;
                        }
                        validateUrl(link, "url", prefix, records, issues);
                        String downloadStatus = requiredText(link, "download_status", prefix, records, issues);
                        if ("success".equals(downloadStatus)) {
                            references += verifier.verify(link, prefix, records, false, issues, verifiedHashes);
                        } else if (downloadStatus != null && !Set.of("failed", "pending").contains(downloadStatus)) {
                            issues.add(new Issue(records, prefix + "download_status", "下载状态仅允许 success、failed 或 pending"));
                        }
                    }
                }
            }
            if (issues.size() == before) {
                valid++;
            }
        }
        if (records == 0) {
            issues.add(new Issue(0, "$", "清单不能为空"));
        }
        return new Report(issues.isEmpty(), records, valid, records - valid, successful, unchanged,
                failed, references, verifiedHashes.size(), List.copyOf(issues));
    }

    /** 2.0 清单：页面原件在 raw_page，规范化产物在 normalized_html / markdown。 */
    private long verifyV2Entry(JsonNode entry, long line, List<Issue> issues, FileVerifier verifier,
                               Set<String> verifiedHashes) throws IOException {
        long count = 0;
        JsonNode rawPage = entry.get("raw_page");
        if (rawPage == null || rawPage.isNull()) {
            issues.add(new Issue(line, "raw_page", "2.0 清单必须提供 raw_page 对象"));
        } else if (!rawPage.isObject()) {
            issues.add(new Issue(line, "raw_page", "必须是对象"));
        } else {
            count += verifier.verify(rawPage, "raw_page.", line, true, issues, verifiedHashes);
        }
        count += verifier.verifyRef(entry.get("normalized_html"), "normalized_html", "path", "sha256",
                true, line, issues, verifiedHashes);
        count += verifier.verifyRef(entry.get("markdown"), "markdown", "path", "sha256",
                false, line, issues, verifiedHashes);
        return count;
    }

    private final class PathVerifier implements FileVerifier {
        private final Path root;
        private PathVerifier(Path root) {
            this.root = root;
        }

        @Override
        public long verify(JsonNode node, String prefix, long line, boolean requireBytes,
                           List<Issue> issues, Set<String> verifiedHashes) {
            return verifyFile(root, node, prefix, line, requireBytes, issues, verifiedHashes);
        }

        @Override
        public long verifyRef(JsonNode node, String prefix, String pathField, String shaField, boolean required,
                              long line, List<Issue> issues, Set<String> verifiedHashes) {
            int before = issues.size();
            if (node == null || node.isNull()) {
                if (required) issues.add(new Issue(line, prefix, "必须提供对象"));
                return 0;
            }
            if (!node.isObject()) {
                issues.add(new Issue(line, prefix, "必须是对象"));
                return 0;
            }
            String value = requiredText(node, pathField, prefix + ".", line, issues);
            String expectedHash = requiredText(node, shaField, prefix + ".", line, issues);
            if (expectedHash != null && !expectedHash.matches("[0-9a-fA-F]{64}")) {
                issues.add(new Issue(line, prefix + "." + shaField, "哈希必须是 64 位十六进制字符"));
            }
            if (value == null || issues.size() != before) {
                return 0;
            }
            try {
                Path relative = Path.of(value);
                Path candidate = root.resolve(relative).normalize();
                if (relative.isAbsolute() || !candidate.startsWith(root)) {
                    issues.add(new Issue(line, prefix + "." + pathField, "必须使用数据集内的相对路径"));
                    return 0;
                }
                Path file = candidate.toRealPath();
                if (!file.startsWith(root) || !Files.isRegularFile(file)) {
                    issues.add(new Issue(line, prefix + "." + pathField, "文件不存在、不可读或路径无效"));
                    return 0;
                }
                MessageDigest digest = sha256();
                long actualBytes;
                try (var input = new DigestInputStream(Files.newInputStream(file), digest)) {
                    actualBytes = input.transferTo(java.io.OutputStream.nullOutputStream());
                }
                return finishRef(line, prefix, shaField, issues, verifiedHashes, before, expectedHash,
                        actualBytes, HexFormat.of().formatHex(digest.digest()));
            } catch (IOException | InvalidPathException e) {
                issues.add(new Issue(line, prefix + "." + pathField, "文件不存在、不可读或路径无效"));
            }
            return 0;
        }
    }

    private final class StoreVerifier implements FileVerifier {
        private final ObjectStore store;
        private StoreVerifier(ObjectStore store) {
            this.store = store;
        }

        @Override
        public long verify(JsonNode node, String prefix, long line, boolean requireBytes,
                           List<Issue> issues, Set<String> verifiedHashes) {
            return verifyStoreFile(store, node, prefix, line, requireBytes, issues, verifiedHashes);
        }

        @Override
        public long verifyRef(JsonNode node, String prefix, String pathField, String shaField, boolean required,
                              long line, List<Issue> issues, Set<String> verifiedHashes) {
            int before = issues.size();
            if (node == null || node.isNull()) {
                if (required) issues.add(new Issue(line, prefix, "必须提供对象"));
                return 0;
            }
            if (!node.isObject()) {
                issues.add(new Issue(line, prefix, "必须是对象"));
                return 0;
            }
            String value = requiredText(node, pathField, prefix + ".", line, issues);
            String expectedHash = requiredText(node, shaField, prefix + ".", line, issues);
            if (expectedHash != null && !expectedHash.matches("[0-9a-fA-F]{64}")) {
                issues.add(new Issue(line, prefix + "." + shaField, "哈希必须是 64 位十六进制字符"));
            }
            if (value == null || issues.size() != before) {
                return 0;
            }
            try {
                String safeKey = CorpusFiles.normalizeKey(value);
                if (!store.exists(safeKey)) {
                    issues.add(new Issue(line, prefix + "." + pathField, "文件不存在、不可读或路径无效"));
                    return 0;
                }
                byte[] content = store.get(safeKey);
                return finishRef(line, prefix, shaField, issues, verifiedHashes, before, expectedHash,
                        content.length, CorpusFiles.hash(content));
            } catch (IOException | IllegalArgumentException e) {
                issues.add(new Issue(line, prefix + "." + pathField, "文件不存在、不可读或路径无效"));
            }
            return 0;
        }
    }

    private long finishRef(long line, String prefix, String shaField, List<Issue> issues,
                           Set<String> verifiedHashes, int before, String expectedHash,
                           long actualBytes, String actualHash) {
        if (actualBytes == 0) {
            issues.add(new Issue(line, prefix + "." + shaField, "空文件不能作为有效产物"));
        }
        if (expectedHash != null && !actualHash.equalsIgnoreCase(expectedHash)) {
            issues.add(new Issue(line, prefix + "." + shaField, "文件哈希与清单不一致"));
        }
        if (issues.size() == before) {
            verifiedHashes.add(actualHash);
            return 1;
        }
        return 0;
    }

    private long verifyFile(Path root, JsonNode node, String prefix, long line, boolean requireBytes,
                            List<Issue> issues, Set<String> verifiedHashes) {
        int before = issues.size();
        String rawPath = requiredText(node, "raw_path", prefix, line, issues);
        String expectedHash = requiredText(node, "raw_sha256", prefix, line, issues);
        if (expectedHash != null && !expectedHash.matches("[0-9a-fA-F]{64}")) {
            issues.add(new Issue(line, prefix + "raw_sha256", "哈希必须是 64 位十六进制字符"));
        }
        JsonNode bytes = node.get("raw_bytes");
        boolean hasBytes = bytes != null && !bytes.isNull();
        if ((requireBytes || hasBytes) && (!hasBytes || !bytes.isIntegralNumber()
                || !bytes.canConvertToLong() || bytes.longValue() <= 0)) {
            issues.add(new Issue(line, prefix + "raw_bytes", "文件大小必须是正整数字节数"));
        }
        if (rawPath == null || issues.size() != before) {
            return 0;
        }
        try {
            Path relative = Path.of(rawPath);
            Path candidate = root.resolve(relative).normalize();
            if (relative.isAbsolute() || !candidate.startsWith(root)) {
                issues.add(new Issue(line, prefix + "raw_path", "必须使用数据集内的相对路径"));
                return 0;
            }
            Path file = candidate.toRealPath();
            if (!file.startsWith(root) || !Files.isRegularFile(file)) {
                issues.add(new Issue(line, prefix + "raw_path", "文件实际位置必须在数据集内"));
                return 0;
            }
            MessageDigest digest = sha256();
            long actualBytes;
            try (var input = new DigestInputStream(Files.newInputStream(file), digest)) {
                actualBytes = input.transferTo(java.io.OutputStream.nullOutputStream());
            }
            return checkVerified(line, prefix, issues, verifiedHashes, before, expectedHash, bytes, hasBytes,
                    actualBytes, HexFormat.of().formatHex(digest.digest()));
        } catch (IOException | InvalidPathException e) {
            issues.add(new Issue(line, prefix + "raw_path", "文件不存在、不可读或路径无效"));
        }
        return 0;
    }

    private long verifyStoreFile(ObjectStore store, JsonNode node, String prefix, long line, boolean requireBytes,
                                 List<Issue> issues, Set<String> verifiedHashes) {
        int before = issues.size();
        String rawPath = requiredText(node, "raw_path", prefix, line, issues);
        String expectedHash = requiredText(node, "raw_sha256", prefix, line, issues);
        if (expectedHash != null && !expectedHash.matches("[0-9a-fA-F]{64}")) {
            issues.add(new Issue(line, prefix + "raw_sha256", "哈希必须是 64 位十六进制字符"));
        }
        JsonNode bytes = node.get("raw_bytes");
        boolean hasBytes = bytes != null && !bytes.isNull();
        if ((requireBytes || hasBytes) && (!hasBytes || !bytes.isIntegralNumber()
                || !bytes.canConvertToLong() || bytes.longValue() <= 0)) {
            issues.add(new Issue(line, prefix + "raw_bytes", "文件大小必须是正整数字节数"));
        }
        if (rawPath == null || issues.size() != before) {
            return 0;
        }
        try {
            String safeKey = CorpusFiles.normalizeKey(rawPath);
            if (!store.exists(safeKey)) {
                issues.add(new Issue(line, prefix + "raw_path", "文件不存在、不可读或路径无效"));
                return 0;
            }
            byte[] content = store.get(safeKey);
            return checkVerified(line, prefix, issues, verifiedHashes, before, expectedHash, bytes, hasBytes,
                    content.length, CorpusFiles.hash(content));
        } catch (IOException | IllegalArgumentException e) {
            issues.add(new Issue(line, prefix + "raw_path", "文件不存在、不可读或路径无效"));
        }
        return 0;
    }

    private long checkVerified(long line, String prefix, List<Issue> issues, Set<String> verifiedHashes, int before,
                               String expectedHash, JsonNode bytes, boolean hasBytes, long actualBytes, String actualHash) {
        if (actualBytes == 0) {
            issues.add(new Issue(line, prefix + "raw_path", "空文件不能作为成功原件"));
        }
        if (hasBytes && bytes.longValue() != actualBytes) {
            issues.add(new Issue(line, prefix + "raw_bytes", "文件大小与清单不一致"));
        }
        if (!actualHash.equalsIgnoreCase(expectedHash)) {
            issues.add(new Issue(line, prefix + "raw_sha256", "文件哈希与清单不一致"));
        }
        if (issues.size() == before) {
            verifiedHashes.add(actualHash);
            return 1;
        }
        return 0;
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("当前运行环境不支持 SHA-256", e);
        }
    }

    private static String requiredText(JsonNode node, String field, long line, List<Issue> issues) {
        return requiredText(node, field, "", line, issues);
    }

    private static String requiredText(JsonNode node, String field, String prefix, long line, List<Issue> issues) {
        JsonNode value = node.get(field);
        if (value == null || !value.isTextual() || value.textValue().isBlank()) {
            issues.add(new Issue(line, prefix + field, "必须填写非空文本"));
            return null;
        }
        return value.textValue();
    }

    private static void validateUrl(JsonNode node, String field, long line, List<Issue> issues) {
        validateUrl(node, field, "", line, issues);
    }

    private static void validateUrl(JsonNode node, String field, String prefix, long line, List<Issue> issues) {
        String value = requiredText(node, field, prefix, line, issues);
        if (value == null) {
            return;
        }
        try {
            URI uri = URI.create(value);
            String scheme = uri.getScheme();
            if (!("https".equalsIgnoreCase(scheme) || "http".equalsIgnoreCase(scheme))
                    || uri.getHost() == null || uri.getUserInfo() != null) {
                throw new IllegalArgumentException();
            }
        } catch (IllegalArgumentException e) {
            issues.add(new Issue(line, prefix + field, "必须是有效网页地址，且不能包含账号密码"));
        }
    }

    public static void main(String[] args) throws IOException {
        if (args.length != 2) {
            System.err.println("用法：CorpusManifestValidator <数据集目录> <清单路径>");
            System.exit(2);
            return;
        }
        CorpusManifestValidator validator = new CorpusManifestValidator();
        Report report = validator.validate(Path.of(args[0]), Path.of(args[1]));
        System.out.println(validator.mapper.writerWithDefaultPrettyPrinter().writeValueAsString(report));
        if (!report.valid()) {
            System.exit(1);
        }
    }
}
