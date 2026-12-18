package io.github.heartfire.policytong.policy.parsing;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** MIME → 解析器注册表；未认领类型显式拒绝，不静默兜底。 */
public final class AttachmentParserRegistry {
    private final Map<String, AttachmentParser> parsers = new LinkedHashMap<>();

    public AttachmentParserRegistry(List<AttachmentParser> parsers) {
        if (parsers == null || parsers.isEmpty()) {
            throw new IllegalArgumentException("至少需要一个附件解析器");
        }
        for (AttachmentParser parser : parsers) {
            Set<String> mimes = parser.mimeTypes();
            if (mimes == null || mimes.isEmpty()) {
                throw new IllegalArgumentException("解析器未声明 MIME 类型：" + parser.recipe());
            }
            for (String raw : mimes) {
                String mime = MimeDetector.normalize(raw);
                if (mime == null) {
                    throw new IllegalArgumentException("解析器声明了空 MIME：" + parser.recipe());
                }
                AttachmentParser previous = parsersMap().putIfAbsent(mime, parser);
                if (previous != null && previous != parser) {
                    throw new IllegalStateException("MIME 路由冲突：" + mime + " 同时被 " + previous.recipe() + " 与 " + parser.recipe() + " 认领");
                }
            }
        }
    }

    private Map<String, AttachmentParser> parsersMap() {
        return parsers;
    }

    public String detectMime(byte[] content, String fileName, String declaredContentType) {
        return MimeDetector.detect(content, fileName, declaredContentType);
    }

    public AttachmentParser parserFor(String mime) throws AttachmentParseException {
        String key = MimeDetector.normalize(mime);
        AttachmentParser parser = key == null ? null : parsers.get(key.toLowerCase(Locale.ROOT));
        if (parser == null) {
            throw new AttachmentParseException(AttachmentParseException.Kind.UNSUPPORTED,
                    "暂不支持的附件类型：" + (key == null ? "未知" : key), Map.of("mimeType", key == null ? "" : key));
        }
        return parser;
    }

    public Set<String> supportedMimeTypes() {
        return Set.copyOf(parsers.keySet());
    }
}
