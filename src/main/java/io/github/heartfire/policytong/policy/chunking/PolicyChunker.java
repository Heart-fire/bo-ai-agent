package io.github.heartfire.policytong.policy.chunking;

import io.github.heartfire.policytong.policy.parsing.HtmlPolicyParser;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * WeKnora 风格的自适应分块器（用于主应用解析任务，输出 html 版本配方 html-chunks-v2）：
 * 1) 先做文档画像，按 auto 策略选择 heading（标题感知）→ heuristic（编号/章节启发式）→ recursive（分隔符递归）回退链；
 * 2) token_limit 换算字符预算（中文 1.7 字符/token、英文 4.0，×0.9 安全系数），并与 chunk_size 取更小值；
 * 3) 标题感知分块维护标题栈，生成面包屑 ContextHeader（只写入 embedding 文本，不占原文 Content）；
 * 4) 超长段落按分隔符递归切分并带 overlap，表格按行切分并保留表头；
 * 5) Validator 拒绝「超大块 / 大文档只有一块 / 过多碎片块」，失败则回退下一策略，recursive 永不返回空。
 */
public final class PolicyChunker {
    public record Config(int chunkSize, int chunkOverlap, int tokenLimit, String strategy, List<String> separators) {
        public static Config defaults() {
            return new Config(800, 100, 1500, "auto", List.of("\n\n", "\n", "。"));
        }
    }

    public record Result(List<HtmlPolicyParser.Block> blocks, String strategy, boolean validated) { }

    private static final Pattern H_CHAPTER = Pattern.compile("^第[一二三四五六七八九十百零〇0-9]+[编章]");
    private static final Pattern H_SECTION = Pattern.compile("^第[一二三四五六七八九十百零〇0-9]+节");
    private static final Pattern H_ARTICLE = Pattern.compile("^第[一二三四五六七八九十百零〇0-9]+条");
    private static final Pattern H_CN_NUM = Pattern.compile("^[一二三四五六七八九十]+、");
    private static final Pattern H_CN_PAREN = Pattern.compile("^[（(][一二三四五六七八九十]+[）)]");
    private static final Pattern H_ARABIC = Pattern.compile("^\\d+(?:\\.\\d+)*[、.)）]\\s*\\S");
    private static final Pattern H_MARKDOWN = Pattern.compile("^(#{1,6})\\s+\\S");
    private static final Pattern TABLE_SEPARATOR = Pattern.compile("^\\|[\\s:|-]+\\|\\s*$");
    private static final int MIN_CHUNK_CHARS = 50;

    private PolicyChunker() { }

    /** 对 HtmlPolicyParser 的解析结果应用新分块，返回带面包屑上下文的 chunks（新配方 html-chunks-v2）。 */
    public static HtmlPolicyParser.Parsed apply(HtmlPolicyParser.Parsed parsed, Config config) {
        Result result = chunk(parsed.blocks(), config);
        return new HtmlPolicyParser.Parsed(parsed.title(), parsed.contentHash(), "html-chunks-v2", result.blocks());
    }

    public static Result chunk(List<HtmlPolicyParser.Block> rawInput, Config config) {
        Config cfg = normalize(config);
        List<HtmlPolicyParser.Block> raw = rawInput == null ? List.of()
                : rawInput.stream().filter(b -> b != null && b.text() != null && !b.text().isBlank()).toList();
        if (raw.isEmpty()) return new Result(List.of(), "recursive", true);
        String allText = joinText(raw);
        int budget = tokenBudgetChars(cfg, allText);
        int size = Math.max(120, Math.min(cfg.chunkSize(), budget));
        int overlap = Math.max(0, Math.min(cfg.chunkOverlap(), size / 2));
        int docChars = allText.length();

        List<String> chain = strategyChain(cfg.strategy(), raw, cfg);
        Result last = null;
        for (String strategy : chain) {
            List<HtmlPolicyParser.Block> chunks = switch (strategy) {
                case "heading" -> structuralChunks(raw, size, overlap, true);
                case "heuristic" -> structuralChunks(raw, size, overlap, false);
                default -> recursiveChunks(raw, size, overlap);
            };
            boolean ok = validate(chunks, docChars, size);
            Result result = new Result(finalizeIds(chunks), strategy, ok);
            if (ok) return result;
            last = result;
        }
        return last != null ? last : new Result(finalizeIds(recursiveChunks(raw, size, overlap)), "recursive", true);
    }

    private static Config normalize(Config config) {
        Config c = config == null ? Config.defaults() : config;
        int size = c.chunkSize() >= 120 ? c.chunkSize() : 800;
        int overlap = Math.max(0, Math.min(c.chunkOverlap(), size / 2));
        int tokenLimit = Math.max(0, c.tokenLimit());
        String strategy = c.strategy() == null || c.strategy().isBlank() ? "auto" : c.strategy().toLowerCase();
        List<String> separators = c.separators() == null || c.separators().isEmpty()
                ? List.of("\n\n", "\n", "。") : c.separators();
        return new Config(size, overlap, tokenLimit, strategy, separators);
    }

    /** token_limit 换算字符预算：中文 1.7 字符/token、英文 4.0，×0.9 安全系数（与 WeKnora 默认一致）。 */
    static int tokenBudgetChars(Config cfg, String text) {
        if (cfg.tokenLimit() <= 0) return Integer.MAX_VALUE;
        double ratio = isChineseDominant(text) ? 1.7 : 4.0;
        return (int) Math.floor(cfg.tokenLimit() * ratio * 0.9);
    }

    private static boolean isChineseDominant(String text) {
        int sample = Math.min(text.length(), 4096);
        int cjk = 0, latin = 0;
        for (int i = 0; i < sample; i++) {
            char ch = text.charAt(i);
            if (ch >= 0x4E00 && ch <= 0x9FFF) cjk++;
            else if ((ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z')) latin++;
        }
        return cjk >= latin && cjk > 0;
    }

    private static List<String> strategyChain(String strategy, List<HtmlPolicyParser.Block> raw, Config cfg) {
        List<String> chain = new ArrayList<>();
        if ("heading".equals(strategy)) {
            chain.add("heading"); chain.add("recursive");
        } else if ("heuristic".equals(strategy)) {
            chain.add("heuristic"); chain.add("recursive");
        } else if ("recursive".equals(strategy) || "legacy".equals(strategy)) {
            chain.add("recursive");
        } else {
            // auto：文档画像
            int headings = 0, markers = 0;
            int totalChars = 0;
            for (HtmlPolicyParser.Block b : raw) {
                totalChars += b.text().length();
                if (headingLevel(b) > 0) headings++;
                else if (looksLikeHeading(b.text())) markers++;
            }
            double density = totalChars > 0 ? headings / (double) totalChars : 0;
            if (headings >= 2 && (density > 0.005 || headings >= 3)) chain.add("heading");
            if (markers >= 3 || containsChapterMarker(raw)) chain.add("heuristic");
            chain.add("recursive");
        }
        return chain;
    }

    private static boolean containsChapterMarker(List<HtmlPolicyParser.Block> raw) {
        return raw.stream().anyMatch(b -> H_CHAPTER.matcher(b.text().trim()).find() || H_SECTION.matcher(b.text().trim()).find());
    }

    private static boolean looksLikeHeading(String text) {
        String t = text == null ? "" : text.trim();
        if (t.isEmpty() || t.length() > 60) return false;
        // 以句末/句中逗号结尾的是正文条款，不是标题（例如「第一条 为促进就业，制定本办法。」）
        char last = t.charAt(t.length() - 1);
        if (last == '。' || last == '；' || last == ';' || last == '，' || last == ',') return false;
        return simpleHeadingLevel(t) > 0;
    }

    /** 标题层级：编/章=1，节=2，一、=2，条=3，1.1=4 等；Markdown # 按井号数量。 */
    static int headingLevel(HtmlPolicyParser.Block block) {
        if (block == null) return 0;
        String text = block.text() == null ? "" : block.text().trim();
        if (text.isEmpty()) return 0;
        Matcher md = H_MARKDOWN.matcher(text);
        if (md.find()) return md.group(1).length();
        int level = simpleHeadingLevel(text);
        if ("HEADING".equalsIgnoreCase(block.kind())) return level > 0 ? level : 1;
        return looksLikeHeading(text) ? level : 0;
    }

    private static int simpleHeadingLevel(String text) {
        if (H_CHAPTER.matcher(text).find()) return 1;
        if (H_CN_NUM.matcher(text).find()) return 2;
        if (H_SECTION.matcher(text).find()) return 2;
        if (H_CN_PAREN.matcher(text).find()) return 3;
        if (H_ARTICLE.matcher(text).find()) return 3;
        if (text.length() <= 80 && H_ARABIC.matcher(text).find()) return 4;
        return 0;
    }

    // ── 标题感知 / 启发式结构分块 ──────────────────────────────────────────

    private record Heading(int level, String text) { }

    private static List<HtmlPolicyParser.Block> structuralChunks(List<HtmlPolicyParser.Block> raw,
                                                                 int size, int overlap, boolean headingBlocksOnly) {
        List<HtmlPolicyParser.Block> out = new ArrayList<>();
        Deque<Heading> stack = new ArrayDeque<>();
        List<HtmlPolicyParser.Block> buffer = new ArrayList<>();
        for (HtmlPolicyParser.Block block : raw) {
            int level = headingBlocksOnly ? headingLevel(block) : (looksLikeHeading(block.text()) ? simpleHeadingLevel(block.text().trim()) : 0);
            if (level > 0) {
                flushBuffer(buffer, stackContext(stack), size, out);
                while (!stack.isEmpty() && stack.peekLast().level() >= level) stack.removeLast();
                stack.addLast(new Heading(level, cleanHeading(block.text())));
                continue;
            }
            if ("TABLE".equalsIgnoreCase(block.kind())) {
                flushBuffer(buffer, stackContext(stack), size, out);
                out.addAll(splitTable(block, stackContext(stack), size));
                continue;
            }
            if (!buffer.isEmpty() && bufferChars(buffer) + block.text().length() + buffer.size() > size) {
                flushBuffer(buffer, stackContext(stack), size, out);
            }
            if (block.text().length() > size) {
                flushBuffer(buffer, stackContext(stack), size, out);
                for (String part : splitLongText(block.text(), size, overlap)) {
                    out.add(new HtmlPolicyParser.Block("", "PARAGRAPH", part, block.location(), stackContext(stack)));
                }
            } else {
                buffer.add(block);
            }
        }
        flushBuffer(buffer, stackContext(stack), size, out);
        return coalesceTiny(out, size);
    }

    private static String cleanHeading(String text) {
        String t = text == null ? "" : text.trim();
        t = t.replaceFirst("^#{1,6}\\s*", "");
        return t.length() > 60 ? t.substring(0, 60) : t;
    }

    private static String stackContext(Deque<Heading> stack) {
        if (stack.isEmpty()) return "";
        StringBuilder out = new StringBuilder();
        for (Heading h : stack) {
            if (out.length() > 0) out.append(" / ");
            out.append(h.text());
        }
        return out.toString();
    }

    private static int bufferChars(List<HtmlPolicyParser.Block> buffer) {
        int total = 0;
        for (HtmlPolicyParser.Block b : buffer) total += b.text().length();
        return total;
    }

    private static void flushBuffer(List<HtmlPolicyParser.Block> buffer, String context, int size,
                                    List<HtmlPolicyParser.Block> out) {
        if (buffer.isEmpty()) return;
        StringBuilder text = new StringBuilder();
        for (HtmlPolicyParser.Block b : buffer) {
            if (text.length() > 0) text.append('\n');
            text.append(b.text().strip());
        }
        HtmlPolicyParser.Block first = buffer.get(0);
        out.add(new HtmlPolicyParser.Block("", "PARAGRAPH", text.toString(), first.location(), context));
        buffer.clear();
    }

    private static List<HtmlPolicyParser.Block> coalesceTiny(List<HtmlPolicyParser.Block> chunks, int size) {
        if (chunks.size() <= 1) return chunks;
        List<HtmlPolicyParser.Block> out = new ArrayList<>();
        int minTiny = Math.min(MIN_CHUNK_CHARS, size / 4);
        for (HtmlPolicyParser.Block current : chunks) {
            if (!out.isEmpty()) {
                HtmlPolicyParser.Block prev = out.get(out.size() - 1);
                boolean sameContext = String.valueOf(prev.context()).equals(String.valueOf(current.context()));
                boolean sameKind = "TABLE".equals(prev.kind()) == "TABLE".equals(current.kind());
                if (sameContext && sameKind && !"TABLE".equals(prev.kind())
                        && (prev.text().length() < minTiny || current.text().length() < minTiny)
                        && prev.text().length() + current.text().length() + 1 <= size) {
                    out.set(out.size() - 1, new HtmlPolicyParser.Block(prev.id(), prev.kind(),
                            prev.text() + "\n" + current.text(), prev.location(), prev.context()));
                    continue;
                }
            }
            out.add(current);
        }
        return out;
    }

    // ── 递归分块（legacy / 兜底） ───────────────────────────────────────────

    private static List<HtmlPolicyParser.Block> recursiveChunks(List<HtmlPolicyParser.Block> raw, int size, int overlap) {
        List<HtmlPolicyParser.Block> out = new ArrayList<>();
        List<HtmlPolicyParser.Block> buffer = new ArrayList<>();
        for (HtmlPolicyParser.Block block : raw) {
            if ("TABLE".equalsIgnoreCase(block.kind())) {
                flushRecursiveBuffer(buffer, size, out);
                out.addAll(splitTable(block, "", size));
                continue;
            }
            if (!buffer.isEmpty() && bufferChars(buffer) + block.text().length() + buffer.size() > size) {
                flushRecursiveBuffer(buffer, size, out);
            }
            if (block.text().length() > size) {
                flushRecursiveBuffer(buffer, size, out);
                for (String part : splitLongText(block.text(), size, overlap)) {
                    out.add(new HtmlPolicyParser.Block("", "PARAGRAPH", part, block.location(), ""));
                }
            } else {
                buffer.add(block);
            }
        }
        flushRecursiveBuffer(buffer, size, out);
        return coalesceTiny(out, size);
    }

    private static void flushRecursiveBuffer(List<HtmlPolicyParser.Block> buffer, int size, List<HtmlPolicyParser.Block> out) {
        flushBuffer(buffer, "", size, out);
    }

    /** 超长文本按分隔符优先级递归切分；带 overlap（前后块共享尾部字符）。 */
    static List<String> splitLongText(String text, int size, int overlap) {
        return splitLongText(text, List.of("\n\n", "\n", "。"), size, overlap);
    }

    private static List<String> splitLongText(String text, List<String> separators, int size, int overlap) {
        String value = text == null ? "" : text.strip();
        if (value.isEmpty()) return List.of();
        if (value.length() <= size) return List.of(value);
        String sep = null;
        for (String candidate : separators) {
            if (candidate != null && !candidate.isEmpty() && value.contains(candidate)) { sep = candidate; break; }
        }
        if (sep == null) {
            // 无可用分隔符：按窗口硬切，保留 overlap，避免切坏代理对
            List<String> hard = new ArrayList<>();
            int step = Math.max(1, size - Math.max(0, overlap));
            for (int start = 0; start < value.length(); start += step) {
                int end = Math.min(start + size, value.length());
                if (end < value.length() && Character.isHighSurrogate(value.charAt(end - 1))) end--;
                hard.add(value.substring(start, end).strip());
                if (end >= value.length()) break;
            }
            return hard.stream().filter(s -> !s.isEmpty()).toList();
        }
        List<String> segments = new ArrayList<>();
        int from = 0;
        while (from < value.length()) {
            int idx = value.indexOf(sep, from);
            if (idx < 0) { segments.add(value.substring(from)); break; }
            segments.add(value.substring(from, idx + sep.length()));
            from = idx + sep.length();
        }
        List<String> out = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String seg : segments) {
            if (seg.length() > size) {
                if (current.length() > 0) { out.add(current.toString().strip()); current.setLength(0); }
                List<String> sub = splitLongText(seg, separators.subList(Math.min(1, separators.size() - 1), separators.size()), size, overlap);
                out.addAll(sub);
                continue;
            }
            if (current.length() + seg.length() > size && current.length() > 0) {
                String finished = current.toString().strip();
                out.add(finished);
                current.setLength(0);
                if (overlap > 0 && finished.length() > overlap) {
                    String tail = finished.substring(finished.length() - overlap);
                    if (!seg.startsWith(tail)) current.append(tail);
                }
            }
            current.append(seg);
        }
        if (current.length() > 0) out.add(current.toString().strip());
        return out.stream().filter(s -> !s.isEmpty()).toList();
    }

    /** 表格按行切分：保留表头（前两行），每块尽量不超过 size；超长单行再递归切分。 */
    static List<HtmlPolicyParser.Block> splitTable(HtmlPolicyParser.Block table, String context, int size) {
        String text = table.text() == null ? "" : table.text().strip();
        if (text.isEmpty()) return List.of();
        if (text.length() <= size) {
            return List.of(new HtmlPolicyParser.Block("", "TABLE", text, table.location(), context));
        }
        String[] lines = text.split("\n");
        int dataStart = 0;
        String header = null;
        if (lines.length >= 2 && TABLE_SEPARATOR.matcher(lines[1].trim()).matches()) {
            header = lines[0] + "\n" + lines[1];
            dataStart = 2;
        } else if (lines.length >= 1 && lines[0].trim().startsWith("|")) {
            header = lines[0];
            dataStart = 1;
        }
        int headerChars = header == null ? 0 : header.length() + 1;
        List<HtmlPolicyParser.Block> out = new ArrayList<>();
        StringBuilder rows = new StringBuilder();
        int piece = 0;
        for (int i = dataStart; i < lines.length; i++) {
            String line = lines[i];
            if (line.isBlank()) continue;
            if (line.length() + headerChars > size) {
                // 超长单行：先落已积累行，再单独切分该行
                if (rows.length() > 0) { out.add(tablePiece(header, rows.toString(), table.location(), context, ++piece)); rows.setLength(0); }
                for (String part : splitLongText(line, size, 0)) {
                    out.add(tablePiece(header, part, table.location(), context, ++piece));
                }
                continue;
            }
            if (rows.length() > 0 && rows.length() + line.length() + 2 + headerChars > size) {
                out.add(tablePiece(header, rows.toString(), table.location(), context, ++piece));
                rows.setLength(0);
            }
            if (rows.length() > 0) rows.append('\n');
            rows.append(line);
        }
        if (rows.length() > 0) out.add(tablePiece(header, rows.toString(), table.location(), context, ++piece));
        return out;
    }

    private static HtmlPolicyParser.Block tablePiece(String header, String rows, String location, String context, int piece) {
        String text = header == null || header.isBlank() ? rows : header + "\n" + rows;
        String loc = piece > 1 ? location + "；分段" + piece : location;
        return new HtmlPolicyParser.Block("", "TABLE", text, loc, context);
    }

    // ── 校验与收尾 ─────────────────────────────────────────────────────────

    private static boolean validate(List<HtmlPolicyParser.Block> chunks, int docChars, int size) {
        if (chunks == null || chunks.isEmpty()) return false;
        if (docChars > 2 * size && chunks.size() == 1) return false;
        int max = chunks.stream().mapToInt(b -> b.text().length()).max().orElse(0);
        if (max > 2 * size) return false;
        long tiny = chunks.stream().filter(b -> !"TABLE".equalsIgnoreCase(b.kind()) && b.text().length() < MIN_CHUNK_CHARS).count();
        long nonTable = chunks.stream().filter(b -> !"TABLE".equalsIgnoreCase(b.kind())).count();
        if (tiny > 2 && tiny > Math.max(1, nonTable / 4)) return false;
        return true;
    }

    private static List<HtmlPolicyParser.Block> finalizeIds(List<HtmlPolicyParser.Block> chunks) {
        List<HtmlPolicyParser.Block> out = new ArrayList<>(chunks.size());
        for (int i = 0; i < chunks.size(); i++) {
            HtmlPolicyParser.Block b = chunks.get(i);
            out.add(new HtmlPolicyParser.Block("b" + (i + 1), b.kind(), b.text(), b.location(),
                    b.context() == null ? "" : b.context()));
        }
        return out;
    }

    private static String joinText(List<HtmlPolicyParser.Block> raw) {
        StringBuilder out = new StringBuilder();
        for (HtmlPolicyParser.Block b : raw) out.append(b.text()).append('\n');
        return out.toString();
    }
}
