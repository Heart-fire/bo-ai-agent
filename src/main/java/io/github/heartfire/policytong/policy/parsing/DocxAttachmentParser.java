package io.github.heartfire.policytong.policy.parsing;

import org.apache.poi.EncryptedDocumentException;
import org.apache.poi.xwpf.usermodel.IBodyElement;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Word (.docx) 本地解析：标题层级、段落、表格转 Markdown，位置记录段落/表格序号。 */
public final class DocxAttachmentParser implements AttachmentParser {
    public static final String RECIPE = "docx-poi-v1";
    private static final Set<String> MIME_TYPES = Set.of(
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
    private static final Pattern HEADING_STYLE = Pattern.compile("(?i)^(?:heading|标题)\\s*([1-6])?$");
    private static final int MAX_TABLE_ROWS_PER_BLOCK = 100;
    private static final int MAX_TABLE_CHARS_PER_BLOCK = 1_600;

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
        try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(content))) {
            List<HtmlPolicyParser.Block> blocks = new ArrayList<>();
            int paragraphNo = 0;
            int tableNo = 0;
            int headingCount = 0;
            String firstHeading = null;
            for (IBodyElement element : document.getBodyElements()) {
                if (element instanceof XWPFParagraph paragraph) {
                    paragraphNo++;
                    String text = clean(paragraph.getText());
                    if (text.isEmpty()) {
                        continue;
                    }
                    int level = headingLevel(paragraph);
                    if (level > 0) {
                        headingCount++;
                        if (firstHeading == null) {
                            firstHeading = text;
                        }
                        AttachmentBlockSupport.appendText(blocks, "HEADING",
                                "#".repeat(level) + " " + text, "p:" + paragraphNo, AttachmentBlockSupport.MAX_BLOCK_CHARS);
                    } else {
                        AttachmentBlockSupport.appendText(blocks, "PARAGRAPH", text,
                                "p:" + paragraphNo, AttachmentBlockSupport.MAX_BLOCK_CHARS);
                    }
                } else if (element instanceof XWPFTable table) {
                    tableNo++;
                    appendTable(blocks, table, "table:" + tableNo);
                }
            }
            if (blocks.isEmpty()) {
                throw new AttachmentParseException(AttachmentParseException.Kind.REJECTED, "Word 未提取到有效文本");
            }
            String title = titleOf(document, firstHeading, fileName);
            Map<String, Object> metadata = new LinkedHashMap<>();
            metadata.put("mimeType", MIME_TYPES.iterator().next());
            metadata.put("paragraphCount", paragraphNo);
            metadata.put("tableCount", tableNo);
            metadata.put("headingCount", headingCount);
            return new ParsedAttachment(title, ParsedAttachment.hash(title, blocks), RECIPE, blocks, metadata);
        } catch (EncryptedDocumentException e) {
            throw new AttachmentParseException(AttachmentParseException.Kind.REJECTED, "Word 已加密，需人工核对后再处理");
        } catch (IOException | RuntimeException e) {
            throw new AttachmentParseException(AttachmentParseException.Kind.REJECTED, "Word 文件格式损坏或不是有效的 docx");
        }
    }

    static String clean(String text) {
        if (text == null) {
            return "";
        }
        return text.replace(' ', ' ').replaceAll("[\\p{Cntrl}&&[^\\n\\t]]", " ").strip();
    }

    private static int headingLevel(XWPFParagraph paragraph) {
        String style = paragraph.getStyle();
        if (style == null) {
            style = paragraph.getStyleID();
        }
        if (style == null) {
            return 0;
        }
        String value = style.strip();
        Matcher matcher = HEADING_STYLE.matcher(value);
        if (matcher.matches()) {
            return matcher.group(1) == null ? 1 : Integer.parseInt(matcher.group(1));
        }
        if (value.matches("[1-6]")) {
            return Integer.parseInt(value);
        }
        return 0;
    }

    private static void appendTable(List<HtmlPolicyParser.Block> blocks, XWPFTable table, String baseLocation) {
        List<List<String>> grid = new ArrayList<>();
        int columns = 0;
        for (XWPFTableRow row : table.getRows()) {
            List<String> cells = new ArrayList<>();
            for (XWPFTableCell cell : row.getTableCells()) {
                cells.add(clean(cell.getText()).replace('\n', ' '));
            }
            columns = Math.max(columns, cells.size());
            grid.add(cells);
        }
        if (columns == 0 || grid.isEmpty()) {
            return;
        }
        for (List<String> row : grid) {
            while (row.size() < columns) {
                row.add("");
            }
        }
        grid.removeIf(row -> row.stream().allMatch(String::isBlank));
        if (grid.size() < 1) {
            return;
        }
        List<String> headers = grid.get(0);
        List<List<String>> rows = grid.size() > 1 ? grid.subList(1, grid.size()) : List.of();
        appendTableBlocks(blocks, baseLocation, headers, rows);
    }

    static void appendTableBlocks(List<HtmlPolicyParser.Block> blocks, String baseLocation,
                                  List<String> headers, List<List<String>> rows) {
        if (rows.isEmpty()) {
            String markdown = AttachmentBlockSupport.markdownTable(headers, List.of());
            AttachmentBlockSupport.appendText(blocks, "TABLE", markdown, baseLocation, 8_000);
            return;
        }
        int start = 0;
        while (start < rows.size()) {
            int end = start;
            int chars = 0;
            while (end < rows.size() && end - start < MAX_TABLE_ROWS_PER_BLOCK) {
                List<String> row = rows.get(end);
                int rowChars = row.stream().mapToInt(String::length).sum() + headers.stream().mapToInt(String::length).sum();
                if (end > start && chars + rowChars > MAX_TABLE_CHARS_PER_BLOCK) {
                    break;
                }
                chars += rowChars;
                end++;
            }
            if (end == start) {
                end = start + 1;
            }
            String markdown = AttachmentBlockSupport.markdownTable(headers, rows.subList(start, end));
            String location = rows.size() == 0 || (start == 0 && end == rows.size())
                    ? baseLocation : baseLocation + "!rows" + (start + 2) + "-" + (end + 1);
            AttachmentBlockSupport.appendText(blocks, "TABLE", markdown, location, 8_000);
            start = end;
        }
    }

    private static String titleOf(XWPFDocument document, String firstHeading, String fileName) {
        try {
            var properties = document.getProperties();
            if (properties != null && properties.getCoreProperties() != null) {
                String title = properties.getCoreProperties().getTitle();
                if (title != null && !title.isBlank()) {
                    return title.strip();
                }
            }
        } catch (RuntimeException ignored) {
            // 文档属性不可读不影响正文。
        }
        if (firstHeading != null && !firstHeading.isBlank()) {
            return firstHeading.strip();
        }
        return ParsedAttachment.fileTitle(fileName);
    }
}
