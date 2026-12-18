package io.github.heartfire.policytong.policy.parsing;

import io.github.heartfire.policytong.policy.document.CorpusFiles;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** 保留正文位置；不推断政策效力。 */
public final class HtmlPolicyParser {
    public static final String RECIPE = "html-blocks-v1";
    private static final Set<String> BLOCK_TAGS = Set.of("h1", "h2", "h3", "h4", "h5", "h6", "p", "li");

    public record Block(String id, String kind, String text, String location, String context) {
        /** 兼容旧调用：默认无面包屑上下文。 */
        public Block(String id, String kind, String text, String location) {
            this(id, kind, text, location, "");
        }
    }
    public record Parsed(String title, String contentHash, String recipe, List<Block> blocks) { }
    public static final class NeedsOcr extends IllegalArgumentException {
        public NeedsOcr() { super("正文仅含图片，原图已保留，等待OCR后再发布"); }
    }

    public Parsed parse(byte[] bytes, String url, String selector) throws java.io.IOException {
        return parse(bytes, url, selector, null);
    }

    /** titleHint 仅在页面缺少 ArticleTitle meta 与 <title> 时兜底（例如抓取侧已清洗的正文片段）。 */
    public Parsed parse(byte[] bytes, String url, String selector, String titleHint) throws java.io.IOException {
        if (bytes.length > 2_000_000) throw new IllegalArgumentException("HTML超过2MB，请单独处理");
        var document = Jsoup.parse(new ByteArrayInputStream(bytes), null, url);
        document.select("script,style,nav,header,footer,noscript,form").remove();
        String query = selector == null || selector.isBlank()
                ? "article,main,#mainText,.TRS_Editor,.article-content" : selector;
        var candidates = document.select(query);
        if (candidates.size() != 1) throw new IllegalArgumentException("正文区域必须唯一，请调整content_selector");
        List<Block> blocks = new ArrayList<>();
        collect(candidates.first(), blocks);
        if (blocks.isEmpty() && !candidates.first().select("img[src],img[data-src]").isEmpty()) throw new NeedsOcr();
        if (blocks.isEmpty() || blocks.stream().mapToInt(b -> b.text().length()).sum() < 20)
            throw new IllegalArgumentException("正文过短或无法提取，需核对选择器");
        Element articleTitle = document.selectFirst("meta[name=ArticleTitle]");
        String title = articleTitle == null ? "" : articleTitle.attr("content").strip();
        if (title.isEmpty()) title = document.title().strip();
        if (title.isEmpty() && titleHint != null) title = titleHint.strip();
        if (title.isEmpty()) title = "未命名资料";
        String canonical = title + "\n" + blocks.stream().map(b -> b.kind() + ":" + b.text())
                .collect(java.util.stream.Collectors.joining("\n"));
        return new Parsed(title, CorpusFiles.hash(canonical.getBytes(StandardCharsets.UTF_8)), RECIPE, List.copyOf(blocks));
    }

    private void collect(Element element, List<Block> blocks) {
        if (element.tagName().equals("table")) {
            if (!element.select("[rowspan]:not([rowspan=1]),[colspan]:not([colspan=1]),table table").isEmpty())
                throw new IllegalArgumentException("合并单元格或嵌套表格需单独核对，暂不发布");
            List<String> rows = new ArrayList<>();
            for (Element row : element.select("tr")) {
                rows.add("| " + row.children().stream().filter(c -> Set.of("td", "th").contains(c.tagName()))
                        .map(c -> c.text().replace("|", "\\|")).collect(java.util.stream.Collectors.joining(" | ")) + " |");
            }
            append(element, "TABLE", String.join("\n", rows), blocks);
            return;
        }
        if (BLOCK_TAGS.contains(element.tagName()) && element.select("p,li,table").stream().noneMatch(e -> e != element)) {
            append(element, element.tagName().startsWith("h") ? "HEADING" : "PARAGRAPH", element.text(), blocks);
            return;
        }
        for (var node : element.childNodes()) {
            if (node instanceof Element child) collect(child, blocks);
            else if (node instanceof org.jsoup.nodes.TextNode text && !text.isBlank())
                append(element, "PARAGRAPH", text.text(), blocks);
        }
    }

    private void append(Element element, String kind, String text, List<Block> blocks) {
        text = text.strip();
        if (text.isEmpty()) return;
        if (kind.equals("TABLE") && text.length() > 6_000)
            throw new IllegalArgumentException("表格过大，需保留表头后专门切分");
        for (int offset = 0; offset < text.length();) {
            int end = kind.equals("TABLE") ? text.length() : Math.min(offset + 1_200, text.length());
            if (end < text.length() && Character.isHighSurrogate(text.charAt(end - 1))) end--;
            blocks.add(new Block("b" + (blocks.size() + 1), kind, text.substring(offset, end),
                    element.cssSelector() + "；字符" + offset + "-" + end));
            offset = end;
        }
    }
}
