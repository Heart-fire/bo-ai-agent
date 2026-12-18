package io.github.heartfire.policytong.policy.ingestion;

import com.fasterxml.jackson.databind.JsonNode;
import io.github.heartfire.policytong.policy.document.CorpusFiles;
import io.github.heartfire.policytong.policy.document.ObjectStore;
import io.github.heartfire.policytong.policy.document.PolicyCorpusRepository;
import io.github.heartfire.policytong.policy.parsing.HtmlPolicyParser;
import io.github.heartfire.policytong.tools.GovernmentWebReaderTool;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * 消费 policy-crawler 产出的 Capture Manifest v2（schema_version=2.0）：
 * 先验收清单与原件，再逐份读取抓取侧清洗后的 normalized_html 解析入库；
 * 正文大文本不在 policy-tong 重复清洗，manifest 原始条目与附件关联按既有短事务发布。
 */
public final class CaptureManifestV2Importer {
    public static final String SCHEMA_VERSION = "2.0";
    public static final String PARSER_SELECTOR = "article";
    private static final int MAX_NORMALIZED_HTML_BYTES = 2_000_000;

    @FunctionalInterface
    private interface HtmlLoader {
        byte[] load(JsonNode entry) throws IOException;
    }

    private final PolicyCorpusRepository repository;

    public CaptureManifestV2Importer(PolicyCorpusRepository repository) {
        this.repository = repository;
    }

    public List<HtmlCorpusImporter.Outcome> importManifest(Path root, Path manifest,
                                                           PolicyCorpusRepository.Profile profile,
                                                           HtmlCorpusImporter.Encoder encoder) throws Exception {
        return importManifest(root, manifest, profile, encoder, null);
    }

    /** externalIds 为 null 时导入全部条目；否则只导入指定 external_id 的 NEW/CHANGED 条目，跳过的条目保留原有行号。 */
    public List<HtmlCorpusImporter.Outcome> importManifest(Path root, Path manifest,
                                                           PolicyCorpusRepository.Profile profile,
                                                           HtmlCorpusImporter.Encoder encoder,
                                                           java.util.Set<String> externalIds) throws Exception {
        var report = new CorpusManifestValidator().validate(root, manifest);
        if (!report.valid()) throw new IllegalArgumentException("采集清单未通过验收：" + report.issues());
        if ((profile == null) != (encoder == null)) throw new IllegalArgumentException("索引需要同时提供profile与模型");
        Path realRoot = root.toRealPath();
        Path manifestPath = manifest.isAbsolute() ? manifest : realRoot.resolve(manifest);
        byte[] manifestBytes = Files.readAllBytes(manifestPath);
        requireSchemaV2(manifestBytes);
        String datasetRoot = realRoot.toString();
        return importBytes(datasetRoot, manifestBytes, entry -> {
            JsonNode normalized = entry.get("normalized_html");
            String path = normalized.path("path").asText("");
            byte[] bytes = Files.readAllBytes(CorpusFiles.resolve(realRoot, path));
            verifyNormalizedHash(bytes, normalized.path("sha256").asText(""));
            return bytes;
        }, profile, encoder, externalIds);
    }

    public List<HtmlCorpusImporter.Outcome> importManifest(ObjectStore store, String manifestKey,
                                                           PolicyCorpusRepository.Profile profile,
                                                           HtmlCorpusImporter.Encoder encoder) throws Exception {
        return importManifest(store, manifestKey, profile, encoder, null);
    }

    public List<HtmlCorpusImporter.Outcome> importManifest(ObjectStore store, String manifestKey,
                                                           PolicyCorpusRepository.Profile profile,
                                                           HtmlCorpusImporter.Encoder encoder,
                                                           java.util.Set<String> externalIds) throws Exception {
        byte[] manifestBytes = store.get(manifestKey);
        var report = new CorpusManifestValidator().validate(store, manifestKey);
        if (!report.valid()) throw new IllegalArgumentException("采集清单未通过验收：" + report.issues());
        if (!CorpusFiles.hash(manifestBytes).equals(CorpusFiles.hash(store.get(manifestKey)))) {
            throw new IllegalArgumentException("验收期间清单已变化，请重试");
        }
        if ((profile == null) != (encoder == null)) throw new IllegalArgumentException("索引需要同时提供profile与模型");
        requireSchemaV2(manifestBytes);
        String datasetRoot = store.location();
        return importBytes(datasetRoot, manifestBytes, entry -> {
            JsonNode normalized = entry.get("normalized_html");
            String path = normalized.path("path").asText("");
            byte[] bytes = store.get(path);
            verifyNormalizedHash(bytes, normalized.path("sha256").asText(""));
            return bytes;
        }, profile, encoder, externalIds);
    }

    private List<HtmlCorpusImporter.Outcome> importBytes(String datasetRoot, byte[] manifestBytes, HtmlLoader loader,
                                                         PolicyCorpusRepository.Profile profile,
                                                         HtmlCorpusImporter.Encoder encoder,
                                                         java.util.Set<String> externalIds) throws Exception {
        List<HtmlCorpusImporter.Outcome> outcomes = new ArrayList<>();
        int lineNumber = 0;
        try (var reader = new BufferedReader(new InputStreamReader(
                new ByteArrayInputStream(manifestBytes), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                lineNumber++;
                if (lineNumber == 1 && line.startsWith("\uFEFF")) line = line.substring(1);
                if (line.isBlank()) continue;
                JsonNode entry = CorpusFiles.JSON.readTree(line);
                if (!SCHEMA_VERSION.equals(entry.path("schema_version").asText(""))) {
                    throw new IllegalArgumentException("第 " + lineNumber + " 行不是 2.0 版清单");
                }
                if (externalIds != null && !externalIds.contains(entry.path("external_id").asText(""))) {
                    continue;
                }
                GovernmentWebReaderTool.officialUri(entry.path("url").asText());
                if (entry.hasNonNull("final_url")) {
                    GovernmentWebReaderTool.officialUri(entry.path("final_url").asText());
                }
                int status = entry.path("http_status").asInt(0);
                String state = "FETCH_FAILED";
                String detail = "抓取失败记录已保留";
                HtmlPolicyParser.Parsed parsed = null;
                if (status >= 200 && status < 300 || status == 304) {
                    if (entry.path("content_type").asText("").toLowerCase(java.util.Locale.ROOT).contains("html")) {
                        try {
                            byte[] bytes = loader.load(entry);
                            if (bytes.length > MAX_NORMALIZED_HTML_BYTES) {
                                throw new IllegalArgumentException("规范化正文超过2MB，请单独处理");
                            }
                            String url = entry.path("final_url").asText(entry.path("url").asText());
                            parsed = new HtmlPolicyParser().parse(bytes, url, PARSER_SELECTOR,
                                    entry.path("title").asText(""));
                            state = "PARSED";
                            detail = "正文已入库，尚未向量发布";
                        } catch (HtmlPolicyParser.NeedsOcr e) {
                            state = "DEFERRED";
                            detail = e.getMessage();
                        } catch (IllegalArgumentException e) {
                            state = "REJECTED";
                            detail = e.getMessage();
                        }
                    } else {
                        state = "DEFERRED";
                        detail = "非HTML原件已登记，等待PDF或其他解析器";
                    }
                }
                List<float[]> vectors = null;
                if (parsed != null && encoder != null) {
                    repository.save(datasetRoot, entry, parsed, null, null, "PARSED", null);
                    var current = parsed;
                    // 正文版本与向量已齐备时只更新元数据快照，不重复调用模型。
                    if (!repository.hasCompleteEmbeddings(entry, parsed, profile)) {
                        // 模型失败直接暴露，不把基础设施故障写成资料质量问题。
                        vectors = encoder.encode(current.blocks().stream()
                                .map(b -> PolicyCorpusRepository.embeddingText(current.title(), b.text())).toList());
                    }
                    state = "INDEXED";
                    detail = "全部向量已校验，当前观察可参与检索发布";
                }
                repository.save(datasetRoot, entry, parsed, parsed == null ? null : profile, vectors, state,
                        state.equals("REJECTED") || state.equals("DEFERRED") ? detail : null);
                if (parsed != null && !entry.path("links").isEmpty()) {
                    detail += "；附件／图片仅保留原件，尚未解析入索引";
                }
                outcomes.add(new HtmlCorpusImporter.Outcome(lineNumber, state, detail));
            }
        }
        return List.copyOf(outcomes);
    }

    private static void requireSchemaV2(byte[] manifestBytes) throws IOException {
        try (var reader = new BufferedReader(new InputStreamReader(
                new ByteArrayInputStream(manifestBytes), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith("\uFEFF")) line = line.substring(1);
                if (line.isBlank()) continue;
                JsonNode first = CorpusFiles.JSON.readTree(line);
                if (!SCHEMA_VERSION.equals(first.path("schema_version").asText(""))) {
                    throw new IllegalArgumentException("仅支持 2.0 版采集清单，1.0 清单请使用既有 HTML 导入流程");
                }
                return;
            }
        }
        throw new IllegalArgumentException("采集清单为空");
    }

    private static void verifyNormalizedHash(byte[] bytes, String expectedHash) {
        if (!CorpusFiles.hash(bytes).equalsIgnoreCase(expectedHash)) {
            throw new IllegalArgumentException("规范化正文在验收后发生变化");
        }
    }
}
