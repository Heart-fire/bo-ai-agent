package io.github.heartfire.policytong.policy.parsing;

import org.apache.poi.EncryptedDocumentException;
import org.apache.poi.hwpf.HWPFDocument;
import org.apache.poi.hwpf.usermodel.Paragraph;
import org.apache.poi.hwpf.usermodel.Range;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 旧版 Word (.doc) 基础文本解析；表格版式能力有限，解析配方单独记录。 */
public final class DocAttachmentParser implements AttachmentParser {
    public static final String RECIPE = "doc-hwpf-v1";
    private static final Set<String> MIME_TYPES = Set.of("application/msword", "application/vnd.ms-word");

    @Override
    public String recipe() {
        return RECIPE;
    }

    @Override
    public Set<String> mimeTypes() {
        return MIME_TYPES;
    }

    @Override
    public ParsedAttachment parse(byte[] content, String fileName) throws IOException, AttachmentParseException {
        if (content == null || content.length == 0) {
            throw new AttachmentParseException(AttachmentParseException.Kind.REJECTED, "Word 内容为空");
        }
        try (HWPFDocument document = new HWPFDocument(new ByteArrayInputStream(content))) {
            Range range = document.getRange();
            List<HtmlPolicyParser.Block> blocks = new ArrayList<>();
            int paragraphs = 0;
            int tableParagraphs = 0;
            for (int i = 0; i < range.numParagraphs(); i++) {
                Paragraph paragraph = range.getParagraph(i);
                paragraphs++;
                if (paragraph.isInTable()) {
                    tableParagraphs++;
                }
                String text = clean(paragraph.text());
                if (text.isEmpty()) {
                    continue;
                }
                String location = "p:" + (i + 1) + (paragraph.isInTable() ? "；table" : "");
                AttachmentBlockSupport.appendText(blocks, "PARAGRAPH", text, location,
                        AttachmentBlockSupport.MAX_BLOCK_CHARS);
            }
            if (blocks.isEmpty()) {
                throw new AttachmentParseException(AttachmentParseException.Kind.REJECTED, "Word 未提取到有效文本");
            }
            String title = titleOf(document, fileName);
            Map<String, Object> metadata = new LinkedHashMap<>();
            metadata.put("mimeType", "application/msword");
            metadata.put("paragraphCount", paragraphs);
            metadata.put("tableParagraphs", tableParagraphs);
            metadata.put("parseConfidence", "BASIC");
            return new ParsedAttachment(title, ParsedAttachment.hash(title, blocks), RECIPE, blocks, metadata);
        } catch (EncryptedDocumentException e) {
            throw new AttachmentParseException(AttachmentParseException.Kind.REJECTED, "Word 已加密，需人工核对后再处理");
        } catch (IOException | RuntimeException e) {
            throw new AttachmentParseException(AttachmentParseException.Kind.REJECTED, "旧版 Word 无法读取或已损坏");
        }
    }

    private static String clean(String raw) {
        if (raw == null) {
            return "";
        }
        String value = raw.replace('\u0007', ' ').replace('\u000b', '\n').replace('\r', '\n')
                .replace(' ', ' ');
        value = value.replaceAll("[\\p{Cntrl}&&[^\\n\\t]]", " ");
        StringBuilder out = new StringBuilder();
        boolean lastNewline = false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '\n') {
                if (!lastNewline && out.length() > 0) {
                    out.append('\n');
                }
                lastNewline = true;
            } else if (!Character.isWhitespace(c)) {
                out.append(c);
                lastNewline = false;
            } else if (!lastNewline && out.length() > 0 && out.charAt(out.length() - 1) != ' ') {
                out.append(' ');
            }
        }
        return out.toString().strip();
    }

    private static String titleOf(HWPFDocument document, String fileName) {
        try {
            var information = document.getSummaryInformation();
            if (information != null) {
                String title = information.getTitle();
                if (title != null && !title.isBlank()) {
                    return title.strip();
                }
            }
        } catch (RuntimeException ignored) {
            // 属性缺失回退文件名。
        }
        return ParsedAttachment.fileTitle(fileName);
    }
}
