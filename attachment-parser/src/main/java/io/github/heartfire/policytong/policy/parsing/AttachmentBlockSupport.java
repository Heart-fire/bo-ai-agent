package io.github.heartfire.policytong.policy.parsing;

import java.util.ArrayList;
import java.util.List;

/** 附件 Block 构建工具：统一编号、长度切分与 Markdown 表格转义。 */
public final class AttachmentBlockSupport {
    public static final int MAX_BLOCK_CHARS = 1_200;

    private AttachmentBlockSupport() { }

    public static void appendText(List<HtmlPolicyParser.Block> blocks, String kind, String text,
                                  String location, int maxChars) {
        if (text == null) {
            return;
        }
        String value = text.strip();
        if (value.isEmpty()) {
            return;
        }
        int limit = Math.max(1, maxChars);
        boolean multi = value.length() > limit;
        for (int offset = 0; offset < value.length(); ) {
            int end = Math.min(offset + limit, value.length());
            if (end < value.length() && Character.isHighSurrogate(value.charAt(end - 1))) {
                end--;
            }
            String part = value.substring(offset, end).strip();
            if (!part.isEmpty()) {
                String where = multi ? location + "；字符" + offset + "-" + end : location;
                blocks.add(new HtmlPolicyParser.Block("b" + (blocks.size() + 1), kind, part, where));
            }
            offset = end;
        }
    }

    public static String escapeCell(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("\\", "\\\\").replace("|", "\\|").replace("\r\n", "<br>")
                .replace("\n", "<br>").replace("\r", "<br>").strip();
    }

    /** 生成 GFM 表格；空表返回空串。 */
    public static String markdownTable(List<String> headers, List<List<String>> rows) {
        if (headers == null || headers.isEmpty()) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        appendRow(out, headers);
        out.append('|');
        for (int i = 0; i < headers.size(); i++) {
            out.append(" --- |");
        }
        out.append('\n');
        for (List<String> row : rows) {
            List<String> padded = new ArrayList<>(headers.size());
            for (int i = 0; i < headers.size(); i++) {
                padded.add(i < row.size() ? row.get(i) : "");
            }
            appendRow(out, padded);
        }
        return out.toString().strip();
    }

    private static void appendRow(StringBuilder out, List<String> cells) {
        out.append('|');
        for (String cell : cells) {
            out.append(' ').append(escapeCell(cell)).append(" |");
        }
        out.append('\n');
    }
}
