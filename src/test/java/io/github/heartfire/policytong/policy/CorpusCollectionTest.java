package io.github.heartfire.policytong.policy;

import io.github.heartfire.policytong.policy.document.CorpusFiles;
import io.github.heartfire.policytong.policy.ingestion.CorpusManifestValidator;
import io.github.heartfire.policytong.policy.ingestion.OfficialCorpusFetcher;
import io.github.heartfire.policytong.policy.parsing.HtmlPolicyParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** 合成响应验证交付，不代表真实站点效果。 */
class CorpusCollectionTest {
    @TempDir Path root;
    private static final String URL = "https://rsj.beijing.gov.cn/__synthetic__/guide.html";
    private static byte[] bytes(String value) { return value.getBytes(StandardCharsets.UTF_8); }
    private static OfficialCorpusFetcher.Plan plan(String batch) {
        return new OfficialCorpusFetcher.Plan("synthetic-bj", batch, List.of("rsj.beijing.gov.cn"),
                List.of(new OfficialCorpusFetcher.Target(URL, "test-guide", "article")));
    }

    @Test void collectionPreservesRawFilesAttachmentFailuresAndCanBeValidated() throws Exception {
        var fetcher = new OfficialCorpusFetcher((uri, max) -> {
            if (uri.getPath().endsWith("ok.pdf")) return new OfficialCorpusFetcher.Response(200, "application/pdf", null, bytes("%PDF-合成测试文件"));
            if (uri.getPath().endsWith("missing.pdf")) return new OfficialCorpusFetcher.Response(404, "text/plain", null, bytes("missing"));
            return new OfficialCorpusFetcher.Response(200, "text/html;charset=utf-8", null,
                    bytes("<html><title>合成指南</title><article><p>仅用于测试，不是真实政策。请准备示例材料并核对来源。</p>"
                            + "<a href='ok.pdf'>示例附件</a><a href='missing.pdf'>缺失附件</a></article></html>"));
        }, 0);
        Path manifest = fetcher.fetch(plan("batch-one"), root);
        var report = new CorpusManifestValidator().validate(root, manifest);
        assertTrue(report.valid(), report.issues().toString());
        var entry = CorpusFiles.JSON.readTree(Files.readString(manifest));
        assertEquals("success", entry.path("links").get(0).path("download_status").asText());
        assertEquals("failed", entry.path("links").get(1).path("download_status").asText());
        assertEquals(2, report.verifiedFileReferences());
        assertThrows(java.nio.file.FileAlreadyExistsException.class, () -> fetcher.fetch(plan("batch-one"), root));
    }

    @Test void redirectsCannotEscapeTheExplicitSourceScope() throws Exception {
        var fetcher = new OfficialCorpusFetcher((uri, max) -> new OfficialCorpusFetcher.Response(302, "text/html",
                "https://other.gov.cn/unselected", new byte[0]), 0);
        Path manifest = fetcher.fetch(plan("redirect"), root);
        var report = new CorpusManifestValidator().validate(root, manifest);
        assertTrue(report.valid());
        assertEquals(1, report.failedFetchRecords());
    }

    @Test void networkFailureIsAValidFailedObservation() throws Exception {
        var fetcher = new OfficialCorpusFetcher((uri, max) -> { throw new java.io.IOException("合成断网"); }, 0);
        Path manifest = fetcher.fetch(plan("offline"), root);
        var report = new CorpusManifestValidator().validate(root, manifest);
        assertTrue(report.valid());
        assertEquals(1, report.failedFetchRecords());
        assertEquals(0, report.successfulFetchRecords());
    }

    @Test void invalidBatchPathIsRejectedBeforeWriting() {
        var invalid = plan("../escape");
        assertThrows(IllegalArgumentException.class, () -> new OfficialCorpusFetcher((uri, max) -> null, 0).fetch(invalid, root));
    }

    @Test void htmlKeepsTableRowsAndLocationsWhileExcludingNavigation() throws Exception {
        String html = "<title>合成指南</title><nav>错误导航文本</nav><article><h2>申请材料</h2>"
                + "<p>合成测试正文，用来验证申请材料、结构位置和表格信息的完整保存。</p>"
                + "<table><tr><th>材料</th><th>份数</th></tr><tr><td>示例证明</td><td>1份</td></tr></table></article>";
        var parsed = new HtmlPolicyParser().parse(bytes(html), URL, "article");
        assertFalse(parsed.blocks().stream().anyMatch(b -> b.text().contains("错误导航")));
        var table = parsed.blocks().stream().filter(b -> b.kind().equals("TABLE")).findFirst().orElseThrow();
        assertTrue(table.text().contains("| 示例证明 | 1份 |"));
        assertTrue(table.location().contains("table"));
    }

    @Test void ambiguousBodiesAndMergedTablesAreNotPublishedAsCleanText() {
        assertThrows(IllegalArgumentException.class, () -> new HtmlPolicyParser().parse(bytes("<article>正文一</article><article>正文二</article>"), URL, "article"));
        assertThrows(IllegalArgumentException.class, () -> new HtmlPolicyParser().parse(bytes("<article><table><tr><td colspan='2'>合并单元格</td></tr></table></article>"), URL, "article"));
    }

    @Test void siblingAttachmentsAndBodyImagesAreKeptWithMetadataAndPageRelations() throws Exception {
        var fetcher = new OfficialCorpusFetcher((uri, max) -> {
            if (uri.getPath().endsWith("plan.pdf")) return new OfficialCorpusFetcher.Response(200, "application/pdf", null, bytes("%PDF-合成文件"));
            if (uri.getPath().endsWith("explain.webp")) return new OfficialCorpusFetcher.Response(200, "image/webp", null, bytes("RIFF合成图片"));
            return new OfficialCorpusFetcher.Response(200, "text/html;charset=utf-8", null,
                    bytes("<meta name='ArticleTitle' content='合成规划'><meta name='PubDate' content='2026-11-23'>"
                            + "<main><article><p>合成通知正文仅用于测试，不是真实政策，也不作为办理依据。</p><img src='explain.webp' title='图解'></article>"
                            + "<ul class='fujian'><li><a href='plan.pdf'>规划附件</a></li><li><a href='plan.pdf'>重复附件</a></li></ul></main>"
                            + "<div class='xgjd'><a href='explanation.html'>政策图解</a></div>"));
        }, 0);
        Path manifest = fetcher.fetch(plan("assets"), root);
        var entry = CorpusFiles.JSON.readTree(Files.readString(manifest));
        assertEquals("合成规划", entry.path("title_raw").asText());
        assertEquals("2026-11-23", entry.path("published_at_raw").asText());
        assertEquals(2, entry.path("links").size());
        assertEquals("annex", entry.path("links").get(0).path("relation_hint").asText());
        assertEquals("content_image", entry.path("links").get(1).path("relation_hint").asText());
        assertEquals("needs_ocr", entry.path("links").get(1).path("parse_status").asText());
        assertEquals("interpretation", entry.path("related_pages").get(0).path("relation_hint").asText());
        assertTrue(new CorpusManifestValidator().validate(root, manifest).valid());
    }

    @Test void imageLinksCannotDownloadNonImageResponsesAsSuccessfulImages() throws Exception {
        var fetcher = new OfficialCorpusFetcher((uri, max) -> new OfficialCorpusFetcher.Response(200, "text/html;charset=utf-8", null,
                bytes("<article><img src='bad.webp'></article>")), 0);
        Path manifest = fetcher.fetch(plan("wrong-image-type"), root);
        var entry = CorpusFiles.JSON.readTree(Files.readString(manifest));
        assertEquals("failed", entry.path("links").get(0).path("download_status").asText());
        assertTrue(new CorpusManifestValidator().validate(root, manifest).valid());
    }

    @Test void scriptEmbeddedAttachmentLinksAreDownloadedAndValidated() throws Exception {
        var fetcher = new OfficialCorpusFetcher((uri, max) -> {
            if (uri.getPath().endsWith("notice.doc"))
                return new OfficialCorpusFetcher.Response(200, "application/msword", null, bytes("合成附件"));
            return new OfficialCorpusFetcher.Response(200, "text/html;charset=utf-8", null,
                    bytes("<meta name='ArticleTitle' content='合成通知'><main id='mainText'><p>"
                            + "脚本附件测试正文，长度超过最低限制，用于验证真实站点的隐藏附件提取。</p>"
                            + "<script>var sp='<a href=\"./notice.doc\">附件</a>';</script></main>"));
        }, 0);
        Path manifest = fetcher.fetch(plan("script-attachment"), root);
        var entry = CorpusFiles.JSON.readTree(Files.readString(manifest));
        assertEquals(1, entry.path("links").size());
        assertEquals("success", entry.path("links").get(0).path("download_status").asText());
        assertEquals("application/msword", entry.path("links").get(0).path("content_type").asText());
        assertTrue(new CorpusManifestValidator().validate(root, manifest).valid());
    }

    @Test void imageOnlyBodyWaitsForOcrAndMetadataTitleWinsOverSiteTitle() throws Exception {
        assertThrows(HtmlPolicyParser.NeedsOcr.class, () -> new HtmlPolicyParser().parse(
                bytes("<article><img src='interpretation.webp' title='不能当成正文'></article>"), URL, "article"));
        var parsed = new HtmlPolicyParser().parse(bytes("<title>站点导航标题</title>"
                + "<meta name='ArticleTitle' content='合成政策标题'><article><p>仅用于测试的通知正文，不能作为真实政策或办事依据。</p></article>"), URL, "article");
        assertEquals("合成政策标题", parsed.title());
    }
}
