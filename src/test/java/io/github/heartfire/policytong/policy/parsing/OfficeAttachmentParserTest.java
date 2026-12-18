package io.github.heartfire.policytong.policy.parsing;

import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class OfficeAttachmentParserTest {
    private final DocxAttachmentParser docxParser = new DocxAttachmentParser();
    private final ExcelAttachmentParser excelParser = new ExcelAttachmentParser();

    @Test
    void parsesDocxHeadingsParagraphsTablesAndLocations() throws Exception {
        byte[] docx;
        try (XWPFDocument document = new XWPFDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            XWPFParagraph heading = document.createParagraph();
            heading.setStyle("Heading1");
            heading.createRun().setText("北京市灵活就业补贴办法");
            XWPFParagraph body = document.createParagraph();
            body.createRun().setText("申请人需满足本市户籍并按规定缴纳社会保险。");
            XWPFTable table = document.createTable(2, 2);
            table.getRow(0).getCell(0).setText("项目");
            table.getRow(0).getCell(1).setText("标准");
            table.getRow(1).getCell(0).setText("补贴");
            table.getRow(1).getCell(1).setText("1000元/月");
            document.write(out);
            docx = out.toByteArray();
        }
        ParsedAttachment parsed = docxParser.parse(docx, "notice.docx");
        assertEquals(DocxAttachmentParser.RECIPE, parsed.recipe());
        assertTrue(parsed.blocks().stream().anyMatch(b -> b.kind().equals("HEADING")
                && b.text().startsWith("# 北京市灵活就业补贴办法") && b.location().equals("p:1")));
        assertTrue(parsed.blocks().stream().anyMatch(b -> b.kind().equals("PARAGRAPH")
                && b.location().equals("p:2")));
        var table = parsed.blocks().stream().filter(b -> b.kind().equals("TABLE")).findFirst().orElseThrow();
        assertEquals("table:1", table.location());
        assertTrue(table.text().contains("| 项目 | 标准 |"));
        assertTrue(table.text().contains("| 补贴 | 1000元/月 |"));
        assertEquals(1, parsed.metadata().get("tableCount"));
        assertEquals("北京市灵活就业补贴办法", parsed.title());
    }

    @Test
    void emptyOrCorruptedDocxIsRejected() throws Exception {
        byte[] empty;
        try (XWPFDocument document = new XWPFDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            document.write(out);
            empty = out.toByteArray();
        }
        assertEquals(AttachmentParseException.Kind.REJECTED,
                assertThrows(AttachmentParseException.class, () -> docxParser.parse(empty, "empty.docx")).kind());
        assertEquals(AttachmentParseException.Kind.REJECTED,
                assertThrows(AttachmentParseException.class, () -> docxParser.parse(new byte[]{1, 2, 3}, "bad.docx")).kind());
    }

    @Test
    void parsesExcelWithSheetNameHeaderAndRange() throws Exception {
        byte[] xlsx = workbook(sheet -> {}, false, 2);
        ParsedAttachment parsed = excelParser.parse(xlsx, "standards.xlsx");
        assertEquals(ExcelAttachmentParser.RECIPE, parsed.recipe());
        var table = parsed.blocks().stream().filter(b -> b.kind().equals("TABLE")).findFirst().orElseThrow();
        assertTrue(table.text().contains("工作表：补贴标准"));
        assertTrue(table.text().contains("| 项目 | 最高补贴(万元) |"));
        assertTrue(table.text().contains("| 房租 | 2.5 |"));
        assertEquals("sheet:补贴标准!A1:B3", table.location());
        assertEquals(List.of("补贴标准"), parsed.metadata().get("indexedSheets"));
    }

    @Test
    void hiddenSheetsAreSkipped() throws Exception {
        byte[] xlsx = workbook(sheet -> {}, true, 2);
        ParsedAttachment parsed = excelParser.parse(xlsx, "hidden.xlsx");
        assertTrue(parsed.blocks().stream().allMatch(b -> !b.text().contains("隐藏表")));
        assertEquals(List.of("隐藏表"), parsed.metadata().get("skippedHiddenSheets"));
    }

    @Test
    void largeSheetIsSplitWithHeaderRepeated() throws Exception {
        byte[] xlsx = workbook(sheet -> {
            for (int i = 0; i < 150; i++) {
                var row = sheet.createRow(i + 1);
                row.createCell(0).setCellValue("项目" + i);
                row.createCell(1).setCellValue(i);
            }
        }, false, 152);
        ParsedAttachment parsed = excelParser.parse(xlsx, "large.xlsx");
        List<HtmlPolicyParser.Block> tables = parsed.blocks().stream().filter(b -> b.kind().equals("TABLE")).toList();
        assertEquals(4, tables.size());
        assertTrue(tables.stream().allMatch(b -> b.text().contains("| 项目 | 最高补贴(万元) |")));
        assertTrue(tables.get(0).location().endsWith("B41"));
        assertTrue(tables.get(1).location().endsWith("B81"));
        assertTrue(tables.get(2).location().endsWith("B121"));
        assertTrue(tables.get(3).location().endsWith("B151"));
    }

    @Test
    void legacyDocRejectsCorruptedBytes() {
        var parser = new DocAttachmentParser();
        assertEquals(AttachmentParseException.Kind.REJECTED,
                assertThrows(AttachmentParseException.class, () -> parser.parse(new byte[]{9, 8, 7}, "old.doc")).kind());
    }

    @FunctionalInterface
    private interface SheetCustomizer {
        void customize(org.apache.poi.ss.usermodel.Sheet sheet);
    }

    private static byte[] workbook(SheetCustomizer customizer, boolean withHiddenSheet, int expectedRows) throws Exception {
        try (XSSFWorkbook workbook = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            var sheet = workbook.createSheet("补贴标准");
            var header = sheet.createRow(0);
            header.createCell(0).setCellValue("项目");
            header.createCell(1).setCellValue("最高补贴(万元)");
            var row1 = sheet.createRow(1);
            row1.createCell(0).setCellValue("房租");
            row1.createCell(1).setCellValue(2.5);
            var row2 = sheet.createRow(2);
            row2.createCell(0).setCellValue("社保");
            row2.createCell(1).setCellValue(1.0);
            customizer.customize(sheet);
            if (withHiddenSheet) {
                var hidden = workbook.createSheet("隐藏表");
                hidden.createRow(0).createCell(0).setCellValue("不应入索引");
                workbook.setSheetHidden(1, true);
            }
            workbook.write(out);
            return out.toByteArray();
        }
    }
}
