package io.github.heartfire.policytong.policy.parsing;

import io.github.heartfire.policytong.policy.document.CorpusFiles;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/** 附件解析统一结果：结构化 Block、解析配方及可审计元数据。 */
public record ParsedAttachment(String title, String contentHash, String recipe,
                               List<HtmlPolicyParser.Block> blocks, Map<String, Object> metadata) {
    public ParsedAttachment {
        if (title == null || title.isBlank()) {
            title = "未命名附件";
        }
        if (contentHash == null || !contentHash.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("附件内容哈希无效");
        }
        if (recipe == null || recipe.isBlank()) {
            throw new IllegalArgumentException("解析配方不能为空");
        }
        blocks = List.copyOf(blocks);
        metadata = metadata == null ? Map.of() : Map.copyOf(metadata);
    }

    public static String hash(String title, List<HtmlPolicyParser.Block> blocks) {
        String canonical = (title == null ? "" : title) + "\n" + blocks.stream()
                .map(block -> block.kind() + ":" + block.location() + ":" + block.text())
                .collect(java.util.stream.Collectors.joining("\n"));
        return CorpusFiles.hash(canonical.getBytes(StandardCharsets.UTF_8));
    }

    public static String fileTitle(String fileName) {
        if (fileName == null) {
            return "未命名附件";
        }
        String name = fileName.replace('\\', '/');
        int slash = name.lastIndexOf('/');
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            name = name.substring(0, dot);
        }
        name = name.strip();
        return name.isEmpty() ? "未命名附件" : name;
    }
}
