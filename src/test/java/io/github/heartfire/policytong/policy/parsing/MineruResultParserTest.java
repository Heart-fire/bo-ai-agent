package io.github.heartfire.policytong.policy.parsing;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.jupiter.api.Assertions.*;

class MineruResultParserTest {
    private final MineruResultParser parser = new MineruResultParser();

    @Test
    void parsesContentListWithPageLocationsTablesAndCaptions() throws Exception {
        String json = """
                [
                  {"type":"title","text":"海淀区灵活就业补贴办法","text_level":1,"page_idx":0},
                  {"type":"text","text":"第一条 补贴标准为每月 1000 元。","page_idx":0},
                  {"type":"table","table_caption":["补贴标准表"],
                   "table_body":"<table><tr><th>项目</th><th>标准</th></tr><tr><td>养老</td><td>三分之二</td></tr></table>",
                   "table_footnote":["单位：元"],"page_idx":1},
                  {"type":"image","img_caption":["办理流程图"],"page_idx":1},
                  {"type":"header","text":"页眉不应入索引","page_idx":0}
                ]
                """;
        byte[] zip = zip(Map.of(
                "result/content_list.json", json.getBytes(StandardCharsets.UTF_8),
                "result/full.md", "# 不应优先使用".getBytes(StandardCharsets.UTF_8)));
        ParsedAttachment parsed = parser.parse(zip, "scan.pdf");
        assertEquals(MineruResultParser.RECIPE, parsed.recipe());
        assertEquals("海淀区灵活就业补贴办法", parsed.title());
        assertTrue(parsed.blocks().stream().anyMatch(b -> b.kind().equals("HEADING")
                && b.text().equals("# 海淀区灵活就业补贴办法") && b.location().equals("mineru:p1")));
        assertTrue(parsed.blocks().stream().anyMatch(b -> b.kind().equals("PARAGRAPH")
                && b.text().contains("1000 元") && b.location().equals("mineru:p1")));
        var table = parsed.blocks().stream().filter(b -> b.kind().equals("TABLE")).findFirst().orElseThrow();
        assertEquals("mineru:p2；table", table.location());
        assertTrue(table.text().contains("| 项目 | 标准 |"));
        assertTrue(table.text().contains("| 养老 | 三分之二 |"));
        assertTrue(parsed.blocks().stream().anyMatch(b -> b.location().equals("mineru:p2；table_caption")));
        assertTrue(parsed.blocks().stream().anyMatch(b -> b.location().equals("mineru:p2；table_footnote")));
        assertTrue(parsed.blocks().stream().anyMatch(b -> b.location().equals("mineru:p2；image_caption")));
        assertTrue(parsed.blocks().stream().noneMatch(b -> b.text().contains("页眉不应入索引")));
        assertEquals(2, parsed.metadata().get("pageCount"));
        assertEquals("content_list.json", parsed.metadata().get("sourceFormat"));
    }

    @Test
    void fallsBackToFullMarkdownWhenContentListMissing() throws Exception {
        String markdown = """
                # 扫描件标题

                这是从 Markdown 回退解析得到的正文段落，内容足够长用于入库。

                | 项目 | 金额 |
                | --- | --- |
                | 补贴 | 500 元 |
                """;
        byte[] zip = zip(Map.of("full.md", markdown.getBytes(StandardCharsets.UTF_8)));
        ParsedAttachment parsed = parser.parse(zip, "scan.pdf");
        assertEquals("full.md", parsed.metadata().get("sourceFormat"));
        assertTrue(parsed.blocks().stream().anyMatch(b -> b.kind().equals("HEADING")
                && b.text().equals("# 扫描件标题") && b.location().equals("mineru:doc")));
        assertTrue(parsed.blocks().stream().anyMatch(b -> b.kind().equals("TABLE")
                && b.text().contains("| 补贴 | 500 元 |") && b.location().equals("mineru:doc")));
        assertTrue(parsed.blocks().stream().anyMatch(b -> b.kind().equals("PARAGRAPH")
                && b.text().contains("回退解析")));
        assertFalse(parsed.metadata().containsKey("pageCount"));
    }

    @Test
    void usesFirstShortTextBlockAsTitleWhenNoTitleTypeReturned() throws Exception {
        String json = """
                [
                  {"type":"text","text":"北京市海淀区灵活就业社会保险补贴办法","page_idx":0},
                  {"type":"text","text":"第一条 补贴对象为本区户籍登记失业人员，需满足条件。","page_idx":0}
                ]
                """;
        byte[] zip = zip(Map.of("content_list.json", json.getBytes(StandardCharsets.UTF_8)));
        ParsedAttachment parsed = parser.parse(zip, "P020250325619175786119.pdf");
        assertEquals("北京市海淀区灵活就业社会保险补贴办法", parsed.title());
        assertTrue(parsed.blocks().stream().allMatch(b -> b.kind().equals("PARAGRAPH")));
    }

    @Test
    void corruptContentListFallsBackToMarkdownWhenAvailable() throws Exception {
        byte[] zip = zip(Map.of(
                "content_list.json", "{not valid json".getBytes(StandardCharsets.UTF_8),
                "full.md", "完整的 Markdown 正文内容，用于确认解析结果不会因 JSON 损坏而直接失败。".getBytes(StandardCharsets.UTF_8)));
        ParsedAttachment parsed = parser.parse(zip, "scan.pdf");
        assertEquals("full.md", parsed.metadata().get("sourceFormat"));
        assertFalse(parsed.blocks().isEmpty());
    }

    @Test
    void rejectsEmptyMissingAndInvalidArchives() throws Exception {
        assertEquals(AttachmentParseException.Kind.REJECTED,
                assertThrows(AttachmentParseException.class, () -> parser.parse(new byte[0], "a.pdf")).kind());
        assertEquals(AttachmentParseException.Kind.REJECTED,
                assertThrows(AttachmentParseException.class, () -> parser.parse(new byte[]{1, 2, 3}, "a.pdf")).kind());
        byte[] noText = zip(Map.of("images/a.png", new byte[]{1, 2, 3}));
        assertEquals(AttachmentParseException.Kind.REJECTED,
                assertThrows(AttachmentParseException.class, () -> parser.parse(noText, "a.pdf")).kind());
        byte[] tooShort = zip(Map.of("full.md", "短".getBytes(StandardCharsets.UTF_8)));
        assertEquals(AttachmentParseException.Kind.REJECTED,
                assertThrows(AttachmentParseException.class, () -> parser.parse(tooShort, "a.pdf")).kind());
    }

    private static byte[] zip(Map<String, byte[]> entries) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(out)) {
            for (var entry : new LinkedHashMap<>(entries).entrySet()) {
                zos.putNextEntry(new ZipEntry(entry.getKey()));
                zos.write(entry.getValue());
                zos.closeEntry();
            }
        }
        return out.toByteArray();
    }
}
