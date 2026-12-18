package io.github.heartfire.policytong.policy.parsing;

import org.apache.poi.EncryptedDocumentException;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.FormulaEvaluator;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.apache.poi.ss.util.CellRangeAddress;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Excel (.xlsx/.xls) 本地解析：每个工作表转为 Markdown 表格片段，
 * 片段重复表头并记录工作表名与单元格范围。
 */
public final class ExcelAttachmentParser implements AttachmentParser {
    public static final String RECIPE = "excel-poi-v1";
    private static final Set<String> MIME_TYPES = Set.of(
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            "application/vnd.ms-excel");
    private static final int MAX_ROWS = 20_000;
    private static final int MAX_COLUMNS = 200;
    private static final int MAX_DATA_ROWS_PER_BLOCK = 40;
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
            throw new AttachmentParseException(AttachmentParseException.Kind.REJECTED, "Excel 内容为空");
        }
        try (Workbook workbook = WorkbookFactory.create(new ByteArrayInputStream(content))) {
            List<HtmlPolicyParser.Block> blocks = new ArrayList<>();
            DataFormatter formatter = new DataFormatter();
            FormulaEvaluator evaluator = workbook.getCreationHelper().createFormulaEvaluator();
            List<String> indexedSheets = new ArrayList<>();
            List<String> skippedSheets = new ArrayList<>();
            for (int index = 0; index < workbook.getNumberOfSheets(); index++) {
                String name = workbook.getSheetName(index);
                if (workbook.isSheetHidden(index) || workbook.isSheetVeryHidden(index)) {
                    skippedSheets.add(name);
                    continue;
                }
                int before = blocks.size();
                appendSheet(blocks, workbook.getSheetAt(index), formatter, evaluator);
                if (blocks.size() > before) {
                    indexedSheets.add(name);
                }
            }
            if (blocks.isEmpty()) {
                throw new AttachmentParseException(AttachmentParseException.Kind.REJECTED, "Excel 未提取到有效数据");
            }
            String title = ParsedAttachment.fileTitle(fileName);
            Map<String, Object> metadata = new LinkedHashMap<>();
            metadata.put("mimeType", MIME_TYPES.iterator().next());
            metadata.put("sheetCount", workbook.getNumberOfSheets());
            metadata.put("indexedSheets", List.copyOf(indexedSheets));
            metadata.put("skippedHiddenSheets", List.copyOf(skippedSheets));
            return new ParsedAttachment(title, ParsedAttachment.hash(title, blocks), RECIPE, blocks, metadata);
        } catch (EncryptedDocumentException e) {
            throw new AttachmentParseException(AttachmentParseException.Kind.REJECTED, "Excel 已加密，需人工核对后再处理");
        } catch (IOException | RuntimeException e) {
            throw new AttachmentParseException(AttachmentParseException.Kind.REJECTED, "Excel 文件格式损坏或不是有效的工作簿");
        }
    }

    private static void appendSheet(List<HtmlPolicyParser.Block> blocks, Sheet sheet,
                                    DataFormatter formatter, FormulaEvaluator evaluator) throws AttachmentParseException {
        int firstRow = sheet.getFirstRowNum();
        int lastRow = sheet.getLastRowNum();
        if (lastRow < firstRow) {
            return;
        }
        if (lastRow - firstRow + 1 > MAX_ROWS) {
            throw new AttachmentParseException(AttachmentParseException.Kind.REJECTED,
                    "工作表 " + sheet.getSheetName() + " 行数超过 " + MAX_ROWS + " 行限制");
        }
        Map<Long, String> mergedFill = mergedFill(sheet, formatter, evaluator);
        int maxColumns = 0;
        List<List<String>> grid = new ArrayList<>();
        for (int rowIndex = firstRow; rowIndex <= lastRow; rowIndex++) {
            Row row = sheet.getRow(rowIndex);
            int rawLastCell = row == null ? 0 : row.getLastCellNum();
            if (rawLastCell > MAX_COLUMNS) {
                throw new AttachmentParseException(AttachmentParseException.Kind.REJECTED,
                        "工作表 " + sheet.getSheetName() + " 列数超过 " + MAX_COLUMNS + " 列限制");
            }
            int lastCell = rawLastCell - 1;
            maxColumns = Math.max(maxColumns, lastCell + 1);
            List<String> values = new ArrayList<>(Math.max(0, lastCell + 1));
            for (int column = 0; column <= lastCell; column++) {
                Cell cell = row == null ? null : row.getCell(column);
                String value = mergedFill.get(key(rowIndex, column));
                if (value == null) {
                    value = cellText(cell, formatter, evaluator);
                }
                values.add(value);
            }
            grid.add(values);
        }
        if (maxColumns <= 0) {
            return;
        }
        // 去掉全空的尾部列。
        int columns = maxColumns;
        while (columns > 0) {
            int col = columns - 1;
            boolean any = false;
            for (List<String> row : grid) {
                if (col < row.size() && !row.get(col).isBlank()) {
                    any = true;
                    break;
                }
            }
            if (any) {
                break;
            }
            columns--;
        }
        if (columns <= 0) {
            return;
        }
        List<List<String>> nonEmpty = new ArrayList<>();
        List<Integer> sourceRowNumbers = new ArrayList<>();
        for (int i = 0; i < grid.size(); i++) {
            List<String> row = new ArrayList<>(columns);
            boolean any = false;
            for (int column = 0; column < columns; column++) {
                String value = column < grid.get(i).size() ? grid.get(i).get(column) : "";
                if (!value.isBlank()) {
                    any = true;
                }
                row.add(value);
            }
            if (any) {
                nonEmpty.add(row);
                sourceRowNumbers.add(firstRow + i);
            }
        }
        if (nonEmpty.isEmpty()) {
            return;
        }
        List<String> headers = nonEmpty.get(0);
        List<List<String>> dataRows = nonEmpty.size() > 1 ? nonEmpty.subList(1, nonEmpty.size()) : List.<List<String>>of();
        if (dataRows.isEmpty()) {
            String markdown = "工作表：" + sheet.getSheetName() + "\n\n"
                    + AttachmentBlockSupport.markdownTable(headers, List.of());
            String range = "sheet:" + sheet.getSheetName() + "!A" + (sourceRowNumbers.get(0) + 1)
                    + ":" + columnName(columns - 1) + (sourceRowNumbers.get(0) + 1);
            AttachmentBlockSupport.appendText(blocks, "TABLE", markdown, range, 8_000);
            return;
        }
        int headerRowNumber = sourceRowNumbers.get(0);
        int start = 0;
        while (start < dataRows.size()) {
            int end = start;
            int chars = 0;
            while (end < dataRows.size() && end - start < MAX_DATA_ROWS_PER_BLOCK) {
                List<String> row = dataRows.get(end);
                int rowChars = row.stream().mapToInt(String::length).sum()
                        + headers.stream().mapToInt(String::length).sum();
                if (end > start && chars + rowChars > MAX_TABLE_CHARS_PER_BLOCK) {
                    break;
                }
                chars += rowChars;
                end++;
            }
            if (end == start) {
                end = start + 1;
            }
            String markdown = "工作表：" + sheet.getSheetName() + "\n\n"
                    + AttachmentBlockSupport.markdownTable(headers, dataRows.subList(start, end));
            int firstDataRow = sourceRowNumbers.get(start + 1);
            int lastDataRow = sourceRowNumbers.get(end);
            String range = "sheet:" + sheet.getSheetName() + "!A" + (headerRowNumber + 1)
                    + ":" + columnName(columns - 1) + (lastDataRow + 1);
            AttachmentBlockSupport.appendText(blocks, "TABLE", markdown, range, 8_000);
            start = end;
        }
    }

    private static Map<Long, String> mergedFill(Sheet sheet, DataFormatter formatter, FormulaEvaluator evaluator) {
        Map<Long, String> fill = new HashMap<>();
        int regions = sheet.getNumMergedRegions();
        for (int i = 0; i < regions; i++) {
            CellRangeAddress region = sheet.getMergedRegion(i);
            long cells = (long) (region.getLastRow() - region.getFirstRow() + 1)
                    * (region.getLastColumn() - region.getFirstColumn() + 1);
            if (cells > 10_000) {
                continue;
            }
            Row topRow = sheet.getRow(region.getFirstRow());
            Cell topLeft = topRow == null ? null : topRow.getCell(region.getFirstColumn());
            String value = cellText(topLeft, formatter, evaluator);
            if (value.isBlank()) {
                continue;
            }
            for (int row = region.getFirstRow(); row <= region.getLastRow(); row++) {
                for (int column = region.getFirstColumn(); column <= region.getLastColumn(); column++) {
                    if (row == region.getFirstRow() && column == region.getFirstColumn()) {
                        continue;
                    }
                    fill.put(key(row, column), value);
                }
            }
        }
        return fill;
    }

    private static String cellText(Cell cell, DataFormatter formatter, FormulaEvaluator evaluator) {
        if (cell == null) {
            return "";
        }
        try {
            String value = formatter.formatCellValue(cell, evaluator);
            if (value != null && !value.isBlank()) {
                return value.strip();
            }
        } catch (RuntimeException ignored) {
            // 公式求值失败时回退缓存值或公式字符串。
        }
        try {
            String value = formatter.formatCellValue(cell);
            if (value != null && !value.isBlank()) {
                return value.strip();
            }
        } catch (RuntimeException ignored) {
            // 格式不可读时继续尝试公式文本。
        }
        if (cell.getCellType() == CellType.FORMULA) {
            try {
                return "=" + cell.getCellFormula();
            } catch (RuntimeException ignored) {
                // 无可用内容。
            }
        }
        return "";
    }

    private static long key(int row, int column) {
        return ((long) row << 20) | column;
    }

    static String columnName(int zeroBasedColumn) {
        StringBuilder out = new StringBuilder();
        int value = zeroBasedColumn + 1;
        while (value > 0) {
            int remainder = (value - 1) % 26;
            out.insert(0, (char) ('A' + remainder));
            value = (value - 1) / 26;
        }
        return out.toString();
    }
}
