package io.github.heartfire.policytong.policy.parsing;

import java.util.Map;

/** 附件解析的业务结果分类；基础设施异常仍走 IOException。 */
public final class AttachmentParseException extends Exception {
    public enum Kind {
        NEEDS_EXTERNAL_PARSE,
        REJECTED,
        UNSUPPORTED
    }

    private final Kind kind;
    private final Map<String, Object> metadata;

    public AttachmentParseException(Kind kind, String message) {
        this(kind, message, Map.of());
    }

    public AttachmentParseException(Kind kind, String message, Map<String, Object> metadata) {
        super(message);
        this.kind = kind;
        this.metadata = metadata == null ? Map.of() : Map.copyOf(metadata);
    }

    public Kind kind() {
        return kind;
    }

    public Map<String, Object> metadata() {
        return metadata;
    }
}
