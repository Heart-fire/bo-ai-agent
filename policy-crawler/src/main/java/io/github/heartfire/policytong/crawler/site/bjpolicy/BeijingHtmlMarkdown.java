package io.github.heartfire.policytong.crawler.site.bjpolicy;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;

import java.util.List;
import java.util.Map;

/** 北京正文 HTML → Markdown：标题、段落、列表、表格、链接；成功上传的附件替换为占位符。 */
public final class BeijingHtmlMarkdown {
    private BeijingHtmlMarkdown() { }

    public static String render(String bodyHtml, String baseUrl, Map<String, String> placeholderByUrl) {
        if (bodyHtml == null || bodyHtml.isBlank()) return "";
        Element root = Jsoup.parseBodyFragment(bodyHtml, baseUrl == null ? "" : baseUrl).body();
        StringBuilder out = new StringBuilder();
        renderChildren(root, out, placeholderByUrl);
        return normalizeMarkdown(out.toString());
    }

    private static void renderChildren(Element parent, StringBuilder out, Map<String, String> placeholders) {
        for (Node node : parent.childNodes()) {
            if (node instanceof TextNode text) {
                out.append(text.text());
            } else if (node instanceof Element element) {
                renderElement(element, out, placeholders);
            }
        }
    }

    private static void renderElement(Element e, StringBuilder out, Map<String, String> placeholders) {
        String tag = e.tagName().toLowerCase(java.util.Locale.ROOT);
        switch (tag) {
            case "h1", "h2", "h3", "h4", "h5", "h6" -> {
                int level = tag.charAt(1) - '0';
                out.append("\n\n").append("#".repeat(level)).append(' ')
                        .append(e.text().strip()).append("\n\n");
            }
            case "p", "div", "section", "article", "blockquote" -> {
                out.append("\n\n");
                renderChildren(e, out, placeholders);
                out.append("\n\n");
            }
            case "br" -> out.append('\n');
            case "ul", "ol" -> {
                out.append("\n\n");
                int index = 1;
                for (Element li : e.children()) {
                    if (!"li".equalsIgnoreCase(li.tagName())) continue;
                    StringBuilder item = new StringBuilder();
                    renderChildren(li, item, placeholders);
                    out.append("ol".equals(tag) ? (index++ + ". ") : "- ");
                    out.append(item.toString().replaceAll("\\s+", " ").strip()).append('\n');
                }
                out.append('\n');
            }
            case "table" -> {
                out.append("\n\n").append(renderTable(e)).append("\n\n");
            }
            case "a" -> {
                String href = e.attr("href").strip();
                String resolved = resolve(e.baseUri(), href);
                String placeholder = placeholders.get(resolved);
                if (placeholder == null) placeholder = placeholders.get(href);
                if (placeholder != null) {
                    out.append(placeholder);
                } else {
                    String text = e.text().strip();
                    String target = resolved.isEmpty() ? href : resolved;
                    String display = text.isEmpty() ? target : text;
                    out.append(target.isEmpty() ? display : "[" + display + "](" + target + ")");
                }
            }
            case "img" -> {
                String src = !e.attr("src").isBlank() ? e.attr("src").strip() : e.attr("data-src").strip();
                String resolved = resolve(e.baseUri(), src);
                String placeholder = placeholders.get(resolved);
                if (placeholder == null) placeholder = placeholders.get(src);
                if (placeholder != null) {
                    out.append(placeholder);
                } else if (!src.isBlank()) {
                    String target = resolved.isEmpty() ? src : resolved;
                    out.append("![").append(e.attr("alt").strip()).append("](").append(target).append(')');
                }
            }
            case "code", "pre" -> out.append(e.wholeText());
            default -> renderChildren(e, out, placeholders);
        }
    }

    private static String renderTable(Element table) {
        List<Element> rows = table.select("tr");
        if (rows.isEmpty()) return table.text().strip();
        java.util.List<java.util.List<String>> grid = new java.util.ArrayList<>();
        int cols = 0;
        for (Element row : rows) {
            List<String> cells = new java.util.ArrayList<>();
            for (Element cell : row.select("th,td")) {
                cells.add(cell.text().replace("|", "\\|").strip());
            }
            cols = Math.max(cols, cells.size());
            grid.add(cells);
        }
        if (cols == 0) return table.text().strip();
        for (List<String> row : grid) while (row.size() < cols) row.add("");
        StringBuilder md = new StringBuilder();
        appendRow(md, grid.get(0));
        md.append("|");
        for (int i = 0; i < cols; i++) md.append(" --- |");
        md.append('\n');
        for (int i = 1; i < grid.size(); i++) appendRow(md, grid.get(i));
        return md.toString().strip();
    }

    private static void appendRow(StringBuilder md, List<String> row) {
        md.append('|');
        for (String cell : row) md.append(' ').append(cell).append(" |");
        md.append('\n');
    }

    private static String resolve(String baseUri, String href) {
        if (href == null || href.isBlank()) return "";
        try {
            if (baseUri == null || baseUri.isBlank()) return href;
            return java.net.URI.create(baseUri).resolve(href).toString();
        } catch (Exception e) {
            return href;
        }
    }

    private static String normalizeMarkdown(String value) {
        String text = value.replace(' ', ' ');
        text = text.replaceAll("[ \\t]+\\n", "\n").replaceAll("\\n{3,}", "\n\n");
        return text.strip() + "\n";
    }
}
