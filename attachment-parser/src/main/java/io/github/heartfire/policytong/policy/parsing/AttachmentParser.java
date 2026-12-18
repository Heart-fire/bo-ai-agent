package io.github.heartfire.policytong.policy.parsing;

import java.io.IOException;
import java.util.Set;

/** 附件格式解析器统一抽象：输入原始字节，输出带位置的结构化 Block。 */
public interface AttachmentParser {
    /** 解析配方标识，写入版本唯一键与审计信息。 */
    String recipe();

    /** 认领的精确 MIME 类型（小写）。 */
    Set<String> mimeTypes();

    ParsedAttachment parse(byte[] content, String fileName) throws IOException, AttachmentParseException;
}
