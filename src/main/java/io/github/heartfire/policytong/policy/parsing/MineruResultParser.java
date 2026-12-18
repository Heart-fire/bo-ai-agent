package io.github.heartfire.policytong.policy.parsing;

import com.fasterxml.jackson.databind.JsonNode;
import io.github.heartfire.policytong.policy.document.CorpusFiles;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * 标准化 MinerU 结果 ZIP：优先使用 content_list.json（保留 page_idx），
 * 缺失时回退 full.md；全程限制解压条目与体积，不落盘。
 */
public final class MineruResultParser {
    public static final String RECIPE = "pdf-mineru-vlm-v1";
    private static final long MAX_ZIP_BYTES = 50_000_000L;
    private static final long MAX_TEXT_ENTRY_BYTES = 20_000_000L;
    private static final long MAX_OTHER_ENTRY_BYTES = 50_000_000L;
    private static final long MAX_TOTAL_UNCOMPRESSED = 200_000_000L;
    private static final int MAX_ENTRIES = 2_000;
    private static final int MIN_TOTAL_CHARS = 20;
    private static final Pattern MARKDOWN_HEADING = Pattern.compile("^(#{1,6})\\s+(.+)$");
    private static final Set<String> SKIPPED_TYPES = Set.of(
            "header", "footer", "page_number", "page_footnote", "aside_text");

    private static final class ZipPayload {
        byte[] contentList;
        String markdown;
    }

    public ParsedAttachment parse(byte[] zipBytes, String fileName) throws AttachmentParseException {
        return parse(zipBytes, fileName, "application/pdf");
    }

    /** mimeType 决定解析配方：PDF 使用 pdf-mineru-vlm-v1，其他 Office 回落解析使用 mineru-vlm-v1。 */
    public ParsedAttachment parse(byte[] zipBytes, String fileName, String mimeType) throws AttachmentParseException {
        if (zipBytes == null || zipBytes.length == 0 || zipBytes.length > MAX_ZIP_BYTES) {
            throw rejected("MinerU 结果压缩包为空或超过大小限制");
        }
        String normalizedMime = mimeType == null || mimeType.isBlank() ? "application/pdf" : mimeType;
        String recipe = normalizedMime.contains("pdf") ? RECIPE : "mineru-vlm-v1";
        ZipPayload payload = readZip(zipBytes);
        List<HtmlPolicyParser.Block> blocks = new ArrayList<>();
        int maxPageIndex = -1;
        String sourceFormat;
        if (payload.contentList != null) {
            try {
                JsonNode root = CorpusFiles.JSON.readTree(payload.contentList);
                if (root == null || !root.isArray()) {
                    throw new IllegalArgumentException("content_list 非数组");
                }
                maxPageIndex = parseContentList(root, blocks);
                sourceFormat = "content_list.json";
            } catch (AttachmentParseException e) {
                throw e;
            } catch (IOException | RuntimeException e) {
                if (payload.markdown != null && !payload.markdown.isBlank()) {
                    blocks.clear();
                    parseMarkdown(payload.markdown, blocks);
                    sourceFormat = "full.md";
                } else {
                    throw rejected("MinerU content_list.json 无法解析");
                }
            }
        } else if (payload.markdown != null) {
            parseMarkdown(payload.markdown, blocks);
            sourceFormat = "full.md";
        } else {
            throw rejected("MinerU 结果中未找到 content_list.json 或 Markdown");
        }
        if (blocks.isEmpty() || nonWhitespaceCount(blocks) < MIN_TOTAL_CHARS) {
            throw rejected("MinerU 未返回有效文本");
        }
        String title = titleOf(blocks, fileName);
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("mimeType", normalizedMime);
        metadata.put("recipe", recipe);
        metadata.put("parser", "mineru-v4-vlm");
        metadata.put("sourceFormat", sourceFormat);
        metadata.put("locationBasis", sourceFormat.equals("content_list.json") ? "page_idx" : "document");
        if (maxPageIndex >= 0) {
            metadata.put("pageCount", maxPageIndex + 1);
        }
        metadata.put("blockCount", blocks.size());
        return new ParsedAttachment(title, ParsedAttachment.hash(title, blocks), recipe, blocks, metadata);
    }

    private ZipPayload readZip(byte[] zipBytes) throws AttachmentParseException {
        byte[] exactContentList = null;
        byte[] suffixContentList = null;
        String exactMarkdown = null;
        String otherMarkdown = null;
        int entries = 0;
        long total = 0;
        try (ZipInputStream zin = new ZipInputStream(new ByteArrayInputStream(zipBytes))) {
            ZipEntry entry;
            while ((entry = zin.getNextEntry()) != null) {
                if (++entries > MAX_ENTRIES) {
                    throw rejected("MinerU 结果压缩包条目数超过限制");
                }
                if (entry.isDirectory()) {
                    continue;
                }
                String name = entry.getName();
                String base = baseName(name);
                String lower = base.toLowerCase(Locale.ROOT);
                boolean textCandidate = lower.equals("content_list.json") || lower.endsWith("_content_list.json")
                        || lower.endsWith(".md");
                if (!textCandidate) {
                    total += drainLimited(zin, MAX_OTHER_ENTRY_BYTES, MAX_TOTAL_UNCOMPRESSED - total);
                    continue;
                }
                byte[] data = readLimited(zin, MAX_TEXT_ENTRY_BYTES);
                total += data.length;
                if (total > MAX_TOTAL_UNCOMPRESSED) {
                    throw rejected("MinerU 结果解压体积超过限制");
                }
                if (lower.equals("content_list.json")) {
                    exactContentList = data;
                } else if (lower.endsWith("_content_list.json") && suffixContentList == null) {
                    suffixContentList = data;
                } else if (lower.endsWith(".md")) {
                    String markdown = new String(data, java.nio.charset.StandardCharsets.UTF_8);
                    if (lower.equals("full.md")) {
                        exactMarkdown = markdown;
                    } else if (otherMarkdown == null) {
                        otherMarkdown = markdown;
                    }
                }
            }
        } catch (IOException e) {
            throw rejected("MinerU 结果压缩包解压失败");
        }
        ZipPayload payload = new ZipPayload();
        payload.contentList = exactContentList != null ? exactContentList : suffixContentList;
        payload.markdown = exactMarkdown != null ? exactMarkdown : otherMarkdown;
        return payload;
    }

    private static byte[] readLimited(InputStream input, long limit) throws IOException, AttachmentParseException {
        byte[] bytes = input.readNBytes((int) Math.min(Integer.MAX_VALUE, limit + 1));
        if (bytes.length > limit) {
            throw rejected("MinerU 结果单个文本条目超过大小限制");
        }
        return bytes;
    }

    private static long drainLimited(InputStream input, long entryLimit, long remainingTotal) throws IOException, AttachmentParseException {
        long limit = Math.min(entryLimit, remainingTotal);
        if (limit < 0) {
            throw rejected("MinerU 结果解压体积超过限制");
        }
        long count = 0;
        byte[] buffer = new byte[8192];
        int read;
        while ((read = input.read(buffer)) != -1) {
            count += read;
            if (count > limit) {
                throw rejected("MinerU 结果解压体积超过限制");
            }
        }
        return count;
    }

    private static int parseContentList(JsonNode root, List<HtmlPolicyParser.Block> blocks) throws AttachmentParseException {
        int maxPage = -1;
        for (JsonNode item : root) {
            if (!item.isObject()) {
                continue;
            }
            int pageIndex = pageIndex(item);
            if (pageIndex >= 0) {
                maxPage = Math.max(maxPage, pageIndex);
            }
            String location = pageIndex >= 0 ? "mineru:p" + (pageIndex + 1) : "mineru:doc";
            String type = item.path("type").asText("").toLowerCase(Locale.ROOT);
            switch (type) {
                case "title" -> {
                    String text = item.path("text").asText("").strip();
                    if (!text.isEmpty()) {
                        int level = Math.max(1, Math.min(6, item.path("text_level").asInt(item.path("level").asInt(1))));
                        AttachmentBlockSupport.appendText(blocks, "HEADING",
                                "#".repeat(level) + " " + text, location, AttachmentBlockSupport.MAX_BLOCK_CHARS);
                    }
                }
                case "text", "list", "code", "equation" -> {
                    String text = item.path("text").asText("");
                    if (text.isBlank() && item.path("list_items").isArray()) {
                        text = joinArray(item.path("list_items"));
                    }
                    appendParagraphs(blocks, text, location);
                }
                case "table" -> appendTable(blocks, item, location);
                case "image" -> {
                    String caption = firstText(item, "img_caption", "image_caption");
                    if (!caption.isBlank()) {
                        appendParagraphs(blocks, caption, location + "；image_caption");
                    }
                }
                default -> {
                    if (!SKIPPED_TYPES.contains(type)) {
                        String text = item.path("text").asText("");
                        if (!text.isBlank()) {
                            appendParagraphs(blocks, text, location);
                        }
                    }
                }
            }
        }
        return maxPage;
    }

    private static void appendTable(List<HtmlPolicyParser.Block> blocks, JsonNode item, String location)
            throws AttachmentParseException {
        String caption = firstText(item, "table_caption", "caption");
        if (!caption.isBlank()) {
            appendParagraphs(blocks, caption, location + "；table_caption");
        }
        String body = item.path("table_body").asText("");
        if (body.isBlank()) {
            body = item.path("html").asText(item.path("text").asText(""));
        }
        String markdown = tableMarkdown(body);
        if (!markdown.isBlank()) {
            AttachmentBlockSupport.appendText(blocks, "TABLE", markdown, location + "；table", 100_000);
        }
        String footnote = firstText(item, "table_footnote", "footnote");
        if (!footnote.isBlank()) {
            appendParagraphs(blocks, footnote, location + "；table_footnote");
        }
    }

    static String tableMarkdown(String body) throws AttachmentParseException {
        if (body == null || body.isBlank()) {
            return "";
        }
        String trimmed = body.strip();
        if (trimmed.startsWith("<") && (trimmed.toLowerCase(Locale.ROOT).contains("<table")
                || trimmed.toLowerCase(Locale.ROOT).contains("<tr"))) {
            var document = Jsoup.parseBodyFragment(trimmed);
            List<List<String>> grid = new ArrayList<>();
            int columns = 0;
            for (Element row : document.select("tr")) {
                List<String> cells = new ArrayList<>();
                for (Element cell : row.select("th,td")) {
                    cells.add(cell.text().strip());
                }
                columns = Math.max(columns, cells.size());
                grid.add(cells);
            }
            if (columns == 0) {
                String text = document.text().strip();
                return text.isEmpty() ? "" : text;
            }
            for (List<String> row : grid) {
                while (row.size() < columns) {
                    row.add("");
                }
            }
            grid.removeIf(row -> row.stream().allMatch(String::isBlank));
            if (grid.isEmpty()) {
                return "";
            }
            List<String> headers = grid.get(0);
            List<List<String>> rows = grid.size() > 1 ? grid.subList(1, grid.size()) : List.<List<String>>of();
            return AttachmentBlockSupport.markdownTable(headers, rows);
        }
        return trimmed;
    }

    private static void parseMarkdown(String markdown, List<HtmlPolicyParser.Block> blocks) throws AttachmentParseException {
        String[] lines = markdown.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        StringBuilder paragraph = new StringBuilder();
        List<String> table = new ArrayList<>();
        for (String raw : lines) {
            String line = raw.strip();
            if (line.startsWith("|")) {
                flushParagraph(blocks, paragraph);
                table.add(line);
                continue;
            }
            flushTable(blocks, table);
            Matcher heading = MARKDOWN_HEADING.matcher(line);
            if (heading.matches()) {
                flushParagraph(blocks, paragraph);
                AttachmentBlockSupport.appendText(blocks, "HEADING", line, "mineru:doc",
                        AttachmentBlockSupport.MAX_BLOCK_CHARS);
            } else if (line.isEmpty()) {
                flushParagraph(blocks, paragraph);
            } else {
                paragraph.append(line).append('\n');
            }
        }
        flushTable(blocks, table);
        flushParagraph(blocks, paragraph);
    }

    private static void flushParagraph(List<HtmlPolicyParser.Block> blocks, StringBuilder paragraph)
            throws AttachmentParseException {
        String text = paragraph.toString().strip();
        paragraph.setLength(0);
        if (text.isEmpty()) {
            return;
        }
        appendParagraphs(blocks, text, "mineru:doc");
    }

    private static void flushTable(List<HtmlPolicyParser.Block> blocks, List<String> table) {
        if (table.isEmpty()) {
            return;
        }
        String markdown = String.join("\n", table).strip();
        table.clear();
        if (!markdown.isEmpty()) {
            AttachmentBlockSupport.appendText(blocks, "TABLE", markdown, "mineru:doc", 100_000);
        }
    }

    private static void appendParagraphs(List<HtmlPolicyParser.Block> blocks, String text, String location)
            throws AttachmentParseException {
        if (text == null || text.isBlank()) {
            return;
        }
        String normalized = text.replace("\r\n", "\n").replace('\r', '\n').strip();
        if (normalized.length() > 2_000_000) {
            throw rejected("MinerU 单个文本块过大");
        }
        String[] parts = normalized.split("\\n\\s*\\n+");
        for (String part : parts) {
            String value = part.strip();
            if (!value.isEmpty()) {
                AttachmentBlockSupport.appendText(blocks, "PARAGRAPH", value, location,
                        AttachmentBlockSupport.MAX_BLOCK_CHARS);
            }
        }
    }

    private static int pageIndex(JsonNode item) {
        for (String field : List.of("page_idx", "page_index")) {
            JsonNode node = item.get(field);
            if (node != null && node.isIntegralNumber() && node.asInt() >= 0) {
                return node.asInt();
            }
        }
        return -1;
    }

    private static String firstText(JsonNode item, String... fields) {
        for (String field : fields) {
            JsonNode node = item.get(field);
            if (node == null || node.isNull()) {
                continue;
            }
            if (node.isTextual()) {
                String text = node.asText().strip();
                if (!text.isEmpty()) {
                    return text;
                }
            } else if (node.isArray()) {
                String text = joinArray(node);
                if (!text.isBlank()) {
                    return text;
                }
            }
        }
        return "";
    }

    private static String joinArray(JsonNode array) {
        List<String> values = new ArrayList<>();
        for (JsonNode node : array) {
            String text = node.asText("").strip();
            if (!text.isEmpty()) {
                values.add(text);
            }
        }
        return String.join("\n", values);
    }

    private static int nonWhitespaceCount(List<HtmlPolicyParser.Block> blocks) {
        int count = 0;
        for (HtmlPolicyParser.Block block : blocks) {
            count += PdfAttachmentParser.nonWhitespaceCount(block.text());
        }
        return count;
    }

    private static String titleOf(List<HtmlPolicyParser.Block> blocks, String fileName) {
        for (HtmlPolicyParser.Block block : blocks) {
            if ("HEADING".equals(block.kind())) {
                String text = block.text().replaceFirst("^#{1,6}\\s+", "").strip();
                if (!text.isEmpty()) {
                    return text.length() > 200 ? text.substring(0, 200) : text;
                }
            }
        }
        // VLM 有时把标题识别为普通 text：首块较短时作为文档标题，否则回退文件名。
        for (HtmlPolicyParser.Block block : blocks) {
            String text = block.text().strip();
            if (text.isEmpty()) {
                continue;
            }
            int newline = text.indexOf('\n');
            String firstLine = (newline >= 0 ? text.substring(0, newline) : text).strip();
            if (!firstLine.isEmpty() && firstLine.length() <= 120) {
                return firstLine;
            }
            break;
        }
        return ParsedAttachment.fileTitle(fileName);
    }

    private static String baseName(String name) {
        String value = name.replace('\\', '/');
        int slash = value.lastIndexOf('/');
        return slash >= 0 ? value.substring(slash + 1) : value;
    }

    private static AttachmentParseException rejected(String message) {
        return new AttachmentParseException(AttachmentParseException.Kind.REJECTED, message);
    }
}
