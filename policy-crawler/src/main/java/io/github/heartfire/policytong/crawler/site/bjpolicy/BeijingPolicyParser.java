package io.github.heartfire.policytong.crawler.site.bjpolicy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.heartfire.policytong.crawler.storage.CrawlKeys;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 北京政策列表/详情解析（参考 bjpolicy 的 IndexBuilder/PagePaser/AnnexUtil，修正硬编码与易错逻辑）。
 * 纯解析类，不访问网络、不写数据库，便于用真实样本做单元测试。
 */
public final class BeijingPolicyParser {
    private static final Pattern ID_IN_URL = Pattern.compile("_(\\d+)\\.html?$", Pattern.CASE_INSENSITIVE);
    private static final Pattern BRACKETS = Pattern.compile("[、,，;；]");
    private static final List<DateTimeFormatter> DATE_FORMATS = List.of(
            DateTimeFormatter.ofPattern("yyyy-MM-dd"),
            DateTimeFormatter.ofPattern("yyyy年MM月dd日"),
            DateTimeFormatter.ofPattern("yyyy/MM/dd"),
            DateTimeFormatter.ofPattern("yyyy.MM.dd"),
            DateTimeFormatter.ofPattern("yyyyMMdd"));
    private static final String SOURCE_PLACEHOLDER = "政府公报 年 第期(总第期)";
    private final ObjectMapper mapper;

    public BeijingPolicyParser() {
        this(new ObjectMapper());
    }

    public BeijingPolicyParser(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    public BeijingPolicyModels.ListPage parseListPage(String json) throws Exception {
        JsonNode root = mapper.readTree(json);
        if (root == null || !root.isObject()) throw new IllegalArgumentException("列表响应不是 JSON 对象");
        int currentPage = root.path("cpage").asInt(0);
        // 北京列表接口字段名为 totlePage（原文拼写），兼容 totalPage
        int totalPage = root.has("totlePage") ? root.path("totlePage").asInt(0) : root.path("totalPage").asInt(0);
        List<BeijingPolicyModels.ListItem> items = new ArrayList<>();
        JsonNode docs = root.path("docList");
        if (docs.isArray()) {
            for (JsonNode doc : docs) {
                if (!doc.isObject()) continue;
                String title = doc.path("title").asText("").strip();
                String url = doc.path("url").asText("").strip();
                if (url.isBlank()) continue;
                String externalId = extractExternalId(url);
                String itemId = title + "_" + (externalId.isBlank() ? url : externalId);
                String itemMd5 = CrawlKeys.sha256(itemId.getBytes(StandardCharsets.UTF_8));
                List<BeijingPolicyModels.RelatedLink> related = new ArrayList<>();
                JsonNode xgjd = doc.path("xgjd");
                if (xgjd.isArray()) {
                    for (JsonNode rel : xgjd) {
                        if (!rel.isObject()) continue;
                        String relUrl = rel.path("url").asText("").strip();
                        if (!relUrl.isBlank()) {
                            related.add(new BeijingPolicyModels.RelatedLink(rel.path("id").asText(""),
                                    rel.path("title").asText(""), relUrl));
                        }
                    }
                }
                items.add(new BeijingPolicyModels.ListItem(title, url, externalId, itemId, itemMd5, List.copyOf(related)));
            }
        }
        return new BeijingPolicyModels.ListPage(currentPage, totalPage, List.copyOf(items));
    }

    /** 解析详情页；title 由列表标题优先，缺失时回退详情 meta/title。 */
    public BeijingPolicyModels.ParsedDetail parseDetail(String html, String pageUrl, String listTitle) {
        if (html == null || html.isBlank()) throw new IllegalArgumentException("详情 HTML 为空");
        Document doc = Jsoup.parse(html, pageUrl);
        String title = listTitle == null || listTitle.isBlank() ? extractTitle(doc) : listTitle.strip();
        Element info = doc.selectFirst(".doc-info.clearfix");
        if (info == null) info = doc.selectFirst(".doc-info");
        List<String> organs = new ArrayList<>();
        String subject = null, writtenText = null, writtenTimeRaw = null, publishTimeRaw = null;
        String implementationDateRaw = null, abolitionDateRaw = null, validityRaw = "";
        String source = null;
        if (info != null) {
            for (Element li : info.select("li")) {
                String text = li.text().strip();
                if (text.startsWith("[主题分类]")) {
                    subject = valueOf(li, ".fwfl, span");
                } else if (text.startsWith("[发文机构]") || text.startsWith("[联合发文单位]")) {
                    addOrgans(organs, valueOf(li, "span"));
                } else if (text.startsWith("[成文日期]")) {
                    writtenTimeRaw = valueOf(li, "span");
                } else if (text.startsWith("[发文字号]")) {
                    writtenText = parseDocumentNo(li);
                } else if (text.startsWith("[发布日期]")) {
                    publishTimeRaw = valueOf(li, "span");
                } else if (text.startsWith("[实施日期]")) {
                    implementationDateRaw = valueOf(li, "span");
                } else if (text.startsWith("[废止日期]")) {
                    abolitionDateRaw = valueOf(li, "span");
                } else if (text.startsWith("[有效性]")) {
                    validityRaw = valueOf(li, "span");
                } else if (text.startsWith("[文件来源]")) {
                    String raw = replaceBlank(valueOf(li, "span"));
                    if (!raw.isBlank() && !replaceBlank(SOURCE_PLACEHOLDER).equals(raw)) source = raw;
                }
            }
        }
        validityRaw = validityRaw == null ? "" : validityRaw.strip();
        String validityStatus = validityStatus(validityRaw);

        Element main = doc.selectFirst(".mainTextBox");
        String bodyHtml = "";
        String bodyText = "";
        List<BeijingPolicyModels.AttachmentCandidate> attachments = new ArrayList<>();
        if (main != null) {
            Element divDiv = main.getElementById("div_div");
            if (divDiv != null) divDiv.remove();
            removeNoise(main);
            bodyHtml = main.html().strip();
            bodyText = normalizeText(main.text());
            attachments.addAll(extractAttachments(main, pageUrl));
        }
        String contentHash = CrawlKeys.sha256((title + "\n" + bodyText).getBytes(StandardCharsets.UTF_8));
        LocalDate writtenTime = parseDate(writtenTimeRaw);
        LocalDate publishTime = parseDate(publishTimeRaw);
        LocalDate implementationDate = parseDate(implementationDateRaw);
        if (implementationDate == null) implementationDate = inferredImplementationDate(bodyText, writtenTime, publishTime);
        return new BeijingPolicyModels.ParsedDetail(title, blankToNull(writtenText), List.copyOf(organs),
                blankToNull(subject), writtenTime, publishTime,
                implementationDate, parseDate(abolitionDateRaw), blankToNull(validityRaw),
                validityStatus, source, extractRegion(title, organs), null, bodyHtml, bodyText, contentHash,
                List.copyOf(attachments));
    }

    private List<BeijingPolicyModels.AttachmentCandidate> extractAttachments(Element main, String pageUrl) {
        List<BeijingPolicyModels.AttachmentCandidate> result = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (Element img : main.select("img")) {
            String raw = !img.attr("src").isBlank() ? img.attr("src") : img.attr("data-src");
            String resolved = resolveUrl(pageUrl, raw);
            if (resolved == null || !seen.add(resolved)) continue;
            String anchor = img.attr("title").isBlank() ? "附件" : img.attr("title").strip();
            result.add(new BeijingPolicyModels.AttachmentCandidate("att-" + (result.size() + 1), anchor,
                    resolved, resolved, "content_image"));
        }
        URI base;
        try {
            base = URI.create(pageUrl);
        } catch (Exception e) {
            base = null;
        }
        for (Element a : main.select("a[href]")) {
            String raw = a.attr("href").strip();
            if (raw.isEmpty() || raw.startsWith("#") || raw.toLowerCase(Locale.ROOT).startsWith("javascript:")
                    || raw.toLowerCase(Locale.ROOT).startsWith("mailto:")) continue;
            String resolved = resolveUrl(pageUrl, raw);
            if (resolved == null || resolved.equals(pageUrl) || isWebPage(resolved) || !seen.add(resolved)) continue;
            String anchorText = a.text().strip();
            if (anchorText.isEmpty()) anchorText = fileName(resolved);
            result.add(new BeijingPolicyModels.AttachmentCandidate("att-" + (result.size() + 1), anchorText,
                    resolved, resolved, "annex"));
        }
        return result;
    }

    private static String parseDocumentNo(Element li) {
        Elements spans = li.select("span");
        if (spans.isEmpty()) return li.text().replace("[发文字号]", "").strip();
        String dz = textOrEmpty(spans, ".fwzhdz");
        String nf = textOrEmpty(spans, ".fwzhnf");
        String xh = textOrEmpty(spans, ".fwzhxh");
        if (dz.isEmpty() && nf.isEmpty() && xh.isEmpty()) {
            for (Element span : spans) {
                String text = span.text().strip();
                if (!text.isEmpty() && !text.startsWith("[")) return text.replace("[发文字号]", "").strip();
            }
            return "";
        }
        StringBuilder out = new StringBuilder(dz).append(nf).append(xh);
        String combined = out.toString().strip();
        int blanks = (dz.isEmpty() ? 1 : 0) + ("〔〕".equals(nf) ? 1 : 0) + ("号".equals(xh) ? 1 : 0);
        return blanks <= 1 ? blankToNull(combined) : null;
    }

    private static String textOrEmpty(Elements spans, String css) {
        Element e = spans.selectFirst(css);
        return e == null ? "" : e.text().strip();
    }

    private static String valueOf(Element li, String css) {
        for (Element e : li.select(css)) {
            String text = e.text().strip();
            if (!text.isEmpty() && !text.startsWith("[")) return text;
        }
        return "";
    }

    private static void addOrgans(List<String> organs, String raw) {
        if (raw == null || raw.isBlank()) return;
        for (String part : BRACKETS.split(raw.strip())) {
            String name = part.strip();
            if (!name.isEmpty() && !organs.contains(name)) organs.add(name);
        }
    }

    private static void removeNoise(Element element) {
        element.select("script,style,noscript").remove();
        element.getAllElements().forEach(e -> {
            if (e != element && e.hasAttr("style")) { /* keep layout attrs; no script cleanup needed */ }
        });
        // 注释节点清理
        for (var node : new ArrayList<>(element.childNodes())) {
            if (node instanceof org.jsoup.nodes.Comment) node.remove();
        }
        element.select("*").forEach(child -> {
            for (var node : new ArrayList<>(child.childNodes())) {
                if (node instanceof org.jsoup.nodes.Comment) node.remove();
            }
        });
    }

    private static String extractTitle(Document doc) {
        Element meta = doc.selectFirst("meta[name=ArticleTitle]");
        if (meta != null && !meta.attr("content").isBlank()) return meta.attr("content").strip();
        return doc.title().strip();
    }

    private static String extractExternalId(String url) {
        Matcher m = ID_IN_URL.matcher(url.replaceAll("[?#].*$", ""));
        if (m.find()) return m.group(1);
        return "";
    }

    private static final List<String> DISTRICTS = List.of(
            "东城区", "西城区", "朝阳区", "丰台区", "石景山区", "海淀区", "门头沟区", "房山区",
            "通州区", "顺义区", "昌平区", "大兴区", "怀柔区", "平谷区", "密云区", "延庆区");
    private static final Pattern DISTRICT_AT_START = Pattern.compile(
            "^(?:中共)?(?:北京市)?(" + String.join("|", DISTRICTS) + ").*");
    private static final Pattern EFFECTIVE_FROM_ISSUE = Pattern.compile(
            "自(?:本通知|本办法|本规定|本细则|本意见)?印发之日起(?:施行|实施|执行|生效)");
    private static final Pattern EFFECTIVE_FROM_PUBLISH = Pattern.compile(
            "自(?:本通知|本办法|本规定|本细则|本意见)?发布之日起(?:施行|实施|执行|生效)");

    /** 发文机关或标题以某区开头时归到区级，否则保留北京市；避免把区级文件统一标成全市适用。 */
    static String extractRegion(String title, List<String> organs) {
        if (title != null) {
            Matcher matcher = DISTRICT_AT_START.matcher(title.strip());
            if (matcher.matches()) return matcher.group(1);
        }
        if (organs != null) {
            for (String organ : organs) {
                if (organ == null) continue;
                Matcher matcher = DISTRICT_AT_START.matcher(organ.strip());
                if (matcher.matches()) return matcher.group(1);
            }
        }
        return "北京市";
    }

    /** 页面未标注实施日期时，从正文“自印发/发布之日起施行”条款结合成文/发布日期推定；不改变其他缺日期场景。 */
    static LocalDate inferredImplementationDate(String bodyText, LocalDate writtenTime, LocalDate publishTime) {
        if (bodyText == null || bodyText.isBlank()) return null;
        if (EFFECTIVE_FROM_ISSUE.matcher(bodyText).find() && writtenTime != null) return writtenTime;
        if (EFFECTIVE_FROM_PUBLISH.matcher(bodyText).find()) {
            return publishTime != null ? publishTime : writtenTime;
        }
        return null;
    }

    private static String validityStatus(String raw) {
        if (raw == null || raw.isBlank()) return "UNKNOWN";
        String value = raw.strip();
        if (value.equals("是") || value.contains("现行有效") || value.contains("有效")) return "VALID";
        if (value.equals("否") || value.contains("失效") || value.contains("废止")) return "INVALID";
        return "UNKNOWN";
    }

    private static LocalDate parseDate(String raw) {
        if (raw == null) return null;
        String value = raw.strip().replace(" ", " ");
        if (value.isEmpty()) return null;
        for (DateTimeFormatter formatter : DATE_FORMATS) {
            try {
                return LocalDate.parse(value, formatter);
            } catch (DateTimeParseException ignored) {
                // 尝试下一个格式
            }
        }
        return null;
    }

    private static String resolveUrl(String baseUrl, String href) {
        if (href == null || href.isBlank()) return null;
        try {
            String value = href.strip().replace("&amp;", "&");
            URI resolved = URI.create(baseUrl).resolve(value);
            String scheme = resolved.getScheme();
            if (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme)) return null;
            return resolved.toString();
        } catch (Exception e) {
            return null;
        }
    }

    private static boolean isWebPage(String url) {
        try {
            String path = URI.create(url).getPath();
            if (path == null || path.isBlank() || path.endsWith("/")) return true;
            String lower = path.toLowerCase(Locale.ROOT);
            if (lower.endsWith(".html") || lower.endsWith(".htm") || lower.endsWith(".shtml")) return true;
            String last = lower.substring(lower.lastIndexOf('/') + 1);
            return !last.contains(".");
        } catch (Exception e) {
            return true;
        }
    }

    private static String fileName(String url) {
        try {
            String path = URI.create(url).getPath();
            if (path == null || path.isBlank()) return "附件";
            return path.substring(path.lastIndexOf('/') + 1);
        } catch (Exception e) {
            return "附件";
        }
    }

    private static String replaceBlank(String value) {
        return value == null ? "" : value.replaceAll("[\\u0020\\u3000\\u200B\\t]", "");
    }

    private static String normalizeText(String text) {
        return text == null ? "" : text.replace(' ', ' ').replaceAll("[ \\t]+", " ").strip();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
