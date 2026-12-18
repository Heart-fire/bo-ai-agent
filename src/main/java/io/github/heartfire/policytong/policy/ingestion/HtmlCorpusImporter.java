package io.github.heartfire.policytong.policy.ingestion;

import com.fasterxml.jackson.databind.JsonNode;
import io.github.heartfire.policytong.policy.document.CorpusFiles;
import io.github.heartfire.policytong.policy.document.ObjectStore;
import io.github.heartfire.policytong.policy.document.PolicyCorpusRepository;
import io.github.heartfire.policytong.policy.parsing.HtmlPolicyParser;
import io.github.heartfire.policytong.tools.GovernmentWebReaderTool;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** 先验收，再逐份解析和原子发布。 */
public final class HtmlCorpusImporter {
    @FunctionalInterface public interface Encoder { List<float[]> encode(List<String> text); }
    public record Outcome(int line, String state, String detail) { }
    private final PolicyCorpusRepository repository;

    public HtmlCorpusImporter(PolicyCorpusRepository repository) { this.repository = repository; }

    public List<Outcome> importManifest(Path root, Path manifest, PolicyCorpusRepository.Profile profile, Encoder encoder) throws Exception {
        var fixedInput = ManifestValidationInput.capture(root, manifest);
        var report = new CorpusManifestValidator().validate(root, manifest);
        if (!report.valid()) throw new IllegalArgumentException("采集清单未通过验收：" + report.issues());
        if (!fixedInput.matchesCurrentManifest()) throw new IllegalArgumentException("验收期间清单已变化，请重试");
        if ((profile == null) != (encoder == null)) throw new IllegalArgumentException("索引需要同时提供profile与模型");
        Path file = Path.of(fixedInput.manifestPath());
        List<Outcome> outcomes = new ArrayList<>();
        int lineNumber = 0;
        try (var reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            String line;
            while ((line = reader.readLine()) != null) {
                lineNumber++;
                if (lineNumber == 1 && line.startsWith("\uFEFF")) line = line.substring(1);
                JsonNode entry = CorpusFiles.JSON.readTree(line);
                GovernmentWebReaderTool.officialUri(entry.path("url").asText());
                if (entry.hasNonNull("final_url")) GovernmentWebReaderTool.officialUri(entry.path("final_url").asText());
                int status = entry.path("http_status").asInt(0);
                String state = "FETCH_FAILED";
                String detail = "抓取失败记录已保留";
                HtmlPolicyParser.Parsed parsed = null;
                if (status >= 200 && status < 300 || status == 304) {
                    if (entry.path("content_type").asText("").toLowerCase(java.util.Locale.ROOT).contains("html")) {
                        try {
                            Path raw = CorpusFiles.resolve(root, entry.path("raw_path").asText());
                            if (Files.size(raw) > 2_000_000) throw new IllegalArgumentException("HTML超过2MB，请单独处理");
                            byte[] bytes = Files.readAllBytes(raw);
                            if (!CorpusFiles.hash(bytes).equalsIgnoreCase(entry.path("raw_sha256").asText()))
                                throw new IllegalArgumentException("原件在验收后发生变化");
                            parsed = new HtmlPolicyParser().parse(bytes, entry.path("final_url").asText(entry.path("url").asText()),
                                    entry.path("content_selector").asText(""));
                            state = "PARSED"; detail = "正文已入库，尚未向量发布";
                        } catch (HtmlPolicyParser.NeedsOcr e) { state = "DEFERRED"; detail = e.getMessage(); }
                        catch (IllegalArgumentException e) { state = "REJECTED"; detail = e.getMessage(); }
                    } else { state = "DEFERRED"; detail = "非HTML原件已登记，等待PDF或其他解析器"; }
                }
                List<float[]> vectors = null;
                if (parsed != null && encoder != null) {
                    repository.save(root, entry, parsed, null, null, "PARSED", null);
                    var current = parsed;
                    // 正文版本与向量已齐备时只更新元数据快照，不重复调用模型。
                    if (!repository.hasCompleteEmbeddings(entry, parsed, profile)) {
                        vectors = encoder.encode(current.blocks().stream()
                                .map(b -> PolicyCorpusRepository.embeddingText(current.title(), b.text())).toList());
                    }
                    state = "INDEXED"; detail = "全部向量已校验，当前观察可参与检索发布";
                }
                repository.save(root, entry, parsed, parsed == null ? null : profile, vectors, state,
                        state.equals("REJECTED") || state.equals("DEFERRED") ? detail : null);
                if (parsed != null && !entry.path("links").isEmpty()) detail += "；附件／图片仅保留原件，尚未解析入索引";
                outcomes.add(new Outcome(lineNumber, state, detail));
            }
        }
        return List.copyOf(outcomes);
    }

    /** 从对象存储（MinIO / LocalObjectStore）读取清单和原件并入库。 */
    public List<Outcome> importManifest(ObjectStore store, String manifestKey,
                                        PolicyCorpusRepository.Profile profile, Encoder encoder) throws Exception {
        byte[] manifestBytes = store.get(manifestKey);
        String manifestHash = CorpusFiles.hash(manifestBytes);
        var report = new CorpusManifestValidator().validate(store, manifestKey);
        if (!report.valid()) throw new IllegalArgumentException("采集清单未通过验收：" + report.issues());
        if (!manifestHash.equals(CorpusFiles.hash(store.get(manifestKey))))
            throw new IllegalArgumentException("验收期间清单已变化，请重试");
        if ((profile == null) != (encoder == null)) throw new IllegalArgumentException("索引需要同时提供profile与模型");
        List<Outcome> outcomes = new ArrayList<>();
        int lineNumber = 0;
        try (var reader = new java.io.BufferedReader(new java.io.InputStreamReader(
                new java.io.ByteArrayInputStream(manifestBytes), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                lineNumber++;
                if (lineNumber == 1 && line.startsWith("\uFEFF")) line = line.substring(1);
                JsonNode entry = CorpusFiles.JSON.readTree(line);
                GovernmentWebReaderTool.officialUri(entry.path("url").asText());
                if (entry.hasNonNull("final_url")) GovernmentWebReaderTool.officialUri(entry.path("final_url").asText());
                int status = entry.path("http_status").asInt(0);
                String state = "FETCH_FAILED";
                String detail = "抓取失败记录已保留";
                HtmlPolicyParser.Parsed parsed = null;
                if (status >= 200 && status < 300 || status == 304) {
                    if (entry.path("content_type").asText("").toLowerCase(java.util.Locale.ROOT).contains("html")) {
                        try {
                            byte[] bytes = store.get(entry.path("raw_path").asText());
                            if (bytes.length > 2_000_000) throw new IllegalArgumentException("HTML超过2MB，请单独处理");
                            if (!CorpusFiles.hash(bytes).equalsIgnoreCase(entry.path("raw_sha256").asText()))
                                throw new IllegalArgumentException("原件在验收后发生变化");
                            parsed = new HtmlPolicyParser().parse(bytes, entry.path("final_url").asText(entry.path("url").asText()),
                                    entry.path("content_selector").asText(""));
                            state = "PARSED"; detail = "正文已入库，尚未向量发布";
                        } catch (HtmlPolicyParser.NeedsOcr e) { state = "DEFERRED"; detail = e.getMessage(); }
                        catch (IllegalArgumentException e) { state = "REJECTED"; detail = e.getMessage(); }
                    } else { state = "DEFERRED"; detail = "非HTML原件已登记，等待PDF或其他解析器"; }
                }
                List<float[]> vectors = null;
                if (parsed != null && encoder != null) {
                    repository.save(store.location(), entry, parsed, null, null, "PARSED", null);
                    var current = parsed;
                    // 正文版本与向量已齐备时只更新元数据快照，不重复调用模型。
                    if (!repository.hasCompleteEmbeddings(entry, parsed, profile)) {
                        vectors = encoder.encode(current.blocks().stream()
                                .map(b -> PolicyCorpusRepository.embeddingText(current.title(), b.text())).toList());
                    }
                    state = "INDEXED"; detail = "全部向量已校验，当前观察可参与检索发布";
                }
                repository.save(store.location(), entry, parsed, parsed == null ? null : profile, vectors, state,
                        state.equals("REJECTED") || state.equals("DEFERRED") ? detail : null);
                if (parsed != null && !entry.path("links").isEmpty()) detail += "；附件／图片仅保留原件，尚未解析入索引";
                outcomes.add(new Outcome(lineNumber, state, detail));
            }
        }
        return List.copyOf(outcomes);
    }
}
