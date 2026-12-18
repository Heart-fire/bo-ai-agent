package io.github.heartfire.policytong.policy.ingestion;

import com.fasterxml.jackson.databind.node.ObjectNode;
import io.github.heartfire.policytong.policy.document.CorpusFiles;
import io.github.heartfire.policytong.policy.document.LocalObjectStore;
import io.github.heartfire.policytong.policy.document.ObjectStore;
import io.github.heartfire.policytong.tools.GovernmentWebReaderTool;
import org.jsoup.Jsoup;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;

/** 指定详情页采集；列表发现与分页按站点另接。 */
public final class OfficialCorpusFetcher {
    public record Target(String url, String externalId, String contentSelector) { }
    public record Plan(String sourceId, String batchId, List<String> allowedHosts, List<Target> targets) { }
    public record Response(int status, String contentType, String location, byte[] bytes) { }
    @FunctionalInterface public interface Transport { Response get(URI uri, int maxBytes) throws Exception; }
    private final Transport transport;
    private final long intervalMillis;
    private long lastRequest;

    public OfficialCorpusFetcher(Transport transport, long intervalMillis) {
        if (intervalMillis < 0) throw new IllegalArgumentException("请求间隔不能为负");
        this.transport = transport; this.intervalMillis = intervalMillis;
    }

    public static OfficialCorpusFetcher live() {
        var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NEVER).build();
        return new OfficialCorpusFetcher((uri, maxBytes) -> {
            var request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(30))
                    .header("User-Agent", "BeijingPolicyCorpus/1.0").GET().build();
            var future = client.sendAsync(request, info -> new LimitedBody(maxBytes));
            try {
                var response = future.get(35, TimeUnit.SECONDS);
                return new Response(response.statusCode(), response.headers().firstValue("content-type").orElse("application/octet-stream"),
                        response.headers().firstValue("location").orElse(null), response.body());
            } catch (Exception e) { future.cancel(true); throw e; }
        }, 1_000);
    }

    @FunctionalInterface
    private interface LineSink { void write(String line) throws IOException; }

    public Path fetch(Plan plan, Path datasetRoot) throws Exception {
        validatePlan(plan);
        Files.createDirectories(datasetRoot);
        Path root = datasetRoot.toRealPath();
        Path batch = root.resolve("batches").resolve(plan.batchId());
        Files.createDirectories(batch);
        if (!batch.toRealPath().startsWith(root)) throw new IOException("批次目录越界");
        Path manifest = batch.resolve("manifest.jsonl");
        var store = new LocalObjectStore(root);
        // 不覆盖已有批次，失败时保留已经写下的记录。
        try (var writer = Files.newBufferedWriter(manifest, StandardCharsets.UTF_8, java.nio.file.StandardOpenOption.CREATE_NEW)) {
            fetchInto(plan, store, line -> { writer.write(line); writer.newLine(); writer.flush(); });
        }
        return manifest;
    }

    /** 将原件与清单直接写入对象存储（MinIO 或本地 ObjectStore），返回清单对象键。 */
    public String fetch(Plan plan, ObjectStore store) throws Exception {
        validatePlan(plan);
        var buffer = new ByteArrayOutputStream();
        try (var writer = new java.io.BufferedWriter(new java.io.OutputStreamWriter(buffer, StandardCharsets.UTF_8))) {
            fetchInto(plan, store, line -> { writer.write(line); writer.newLine(); writer.flush(); });
        }
        String key = CorpusFiles.manifestKey(plan.batchId());
        store.putNew(key, buffer.toByteArray());
        return key;
    }

    private void fetchInto(Plan plan, ObjectStore store, LineSink sink) throws Exception {
            for (Target target : plan.targets()) {
                ObjectNode entry = CorpusFiles.JSON.createObjectNode();
                entry.put("schema_version", "1.0").put("source_id", plan.sourceId()).put("batch_id", plan.batchId())
                        .put("url", target.url()).put("fetched_at", OffsetDateTime.now().toString()).put("crawler_version", "official-detail-v1");
                entry.put("external_id", target.externalId()); entry.put("content_selector", target.contentSelector());
                entry.putNull("http_status"); entry.putNull("fetch_error");
                var links = entry.putArray("links");
                try {
                    var fetched = request(allowed(target.url(), plan), plan, 2_000_000);
                    var response = fetched.response();
                    entry.put("http_status", response.status()).put("final_url", fetched.uri().toString())
                            .put("content_type", response.contentType());
                    if (response.status() < 200 || response.status() >= 300) {
                        entry.put("fetch_error", "HTTP_" + response.status());
                    } else {
                        save(entry, store, response);
                        if (response.contentType().toLowerCase(Locale.ROOT).contains("html")) {
                            var html = Jsoup.parse(new java.io.ByteArrayInputStream(response.bytes()), null, fetched.uri().toString());
                            entry.put("title_raw", html.title());
                            for (String field : List.of("PubDate", "ContentSource", "ArticleTitle")) {
                                var meta = html.selectFirst("meta[name=" + field + "]");
                                if (meta != null) entry.put(switch (field) {
                                    case "PubDate" -> "published_at_raw";
                                    case "ContentSource" -> "issuer_raw";
                                    default -> "title_raw";
                                }, meta.attr("content"));
                            }
                            var content = html.select(target.contentSelector() == null || target.contentSelector().isBlank()
                                    ? "article,main,#mainText,.TRS_Editor,.article-content" : target.contentSelector());
                            // 部分站点将附件放在正文旁边，仍按同一页面登记。
                            var assets = content.select("a[href]");
                            assets.addAll(html.select(".fujian a[href],.attachments a[href]"));
                            assets.addAll(content.select("img[src],img[data-src]"));
                            // 部分政务站点把附件链接写在 document.write 脚本里。
                            var scriptLinks = new java.util.ArrayList<String>();
                            for (var script : html.select("script")) {
                                var matcher = java.util.regex.Pattern.compile("(?i)(?:href|url)\\s*=\\s*[\\\"']([^\\\"']+\\.(?:pdf|docx?|xlsx?|zip)(?:[?#][^\\\"']*)?)[\\\"']")
                                        .matcher(script.data());
                                while (matcher.find()) scriptLinks.add(matcher.group(1));
                            }
                            var related = entry.putArray("related_pages");
                            for (var anchor : html.select(".xgjd a[href],.xgzc a[href]")) {
                                String url = anchor.absUrl("href");
                                if (url.isBlank()) continue;
                                related.addObject().put("url", url).put("title", anchor.text())
                                        .put("relation_hint", anchor.closest(".xgjd") == null ? "related_policy" : "interpretation")
                                        .put("fetch_status", "not_requested");
                            }
                            var seen = new java.util.LinkedHashSet<String>();
                            for (String scriptLink : scriptLinks) {
                                var asset = html.createElement("a").attr("href", scriptLink).text("脚本附件");
                                asset.setBaseUri(fetched.uri().toString());
                                assets.add(asset);
                            }
                            for (var anchor : assets) {
                                boolean image = anchor.tagName().equals("img");
                                String url = anchor.absUrl(image ? anchor.hasAttr("data-src") ? "data-src" : "src" : "href");
                                if (url.isBlank() || !image && !url.matches("(?i).*\\.(pdf|docx?|xlsx?|zip)(?:[?#].*)?$") || !seen.add(url)) continue;
                                ObjectNode link = links.addObject().put("url", url)
                                        .put("anchor_text", image ? anchor.attr("title") : anchor.text())
                                        .put("relation_hint", image ? "content_image" : "annex")
                                        .put("parse_status", image ? "needs_ocr" : "pending");
                                link.put("download_status", "pending");
                                if (seen.size() > 20) { link.put("download_error", "附件超过单页自动下载上限"); continue; }
                                try {
                                    var attachment = request(allowed(url, plan), plan, 20_000_000);
                                    if (attachment.response().status() < 200 || attachment.response().status() >= 300)
                                        throw new IOException("附件HTTP状态：" + attachment.response().status());
                                    if (image && !attachment.response().contentType().toLowerCase(Locale.ROOT).startsWith("image/"))
                                        throw new IOException("图片响应类型不正确");
                                    save(link, store, attachment.response());
                                    link.put("content_type", attachment.response().contentType()).put("download_status", "success")
                                            .put("final_url", attachment.uri().toString()).put("downloaded_at", OffsetDateTime.now().toString());
                                } catch (InterruptedException e) { Thread.currentThread().interrupt(); throw e; }
                                catch (Exception e) { link.put("download_status", "failed").put("download_error", e.getClass().getSimpleName()); }
                            }
                        }
                    }
                } catch (InterruptedException e) { Thread.currentThread().interrupt(); throw e; }
                catch (Exception e) { entry.put("fetch_error", "采集未完成：" + e.getClass().getSimpleName()); }
                sink.write(CorpusFiles.JSON.writeValueAsString(entry));
            }
    }

    private record Fetched(URI uri, Response response) { }

    private Fetched request(URI uri, Plan plan, int maxBytes) throws Exception {
        for (int count = 0; count <= 3; count++) {
            long remaining = intervalMillis - (System.nanoTime() - lastRequest) / 1_000_000;
            if (lastRequest != 0 && remaining > 0) Thread.sleep(remaining);
            lastRequest = System.nanoTime();
            Response response = transport.get(uri, maxBytes);
            if (response.bytes().length > maxBytes) throw new IOException("响应体超过大小限制");
            if (Set.of(301, 302, 303, 307, 308).contains(response.status())) {
                if (response.location() == null) throw new IOException("重定向缺少地址");
                uri = allowed(uri.resolve(response.location()).toString(), plan);
            } else return new Fetched(uri, response);
        }
        throw new IOException("重定向次数过多");
    }

    private static void save(ObjectNode node, ObjectStore store, Response response) throws IOException {
        if (response.bytes().length == 0) throw new IOException("成功响应不能是空文件");
        boolean html = response.contentType().toLowerCase(Locale.ROOT).contains("html");
        node.put("raw_path", store.putRaw(response.bytes(), html))
                .put("raw_sha256", CorpusFiles.hash(response.bytes())).put("raw_bytes", response.bytes().length);
    }

    private static void validatePlan(Plan plan) {
        if (plan == null || plan.sourceId() == null || !plan.sourceId().matches("[a-zA-Z0-9_-]{1,100}")
                || plan.batchId() == null || !plan.batchId().matches("[a-zA-Z0-9_-]{1,100}")
                || plan.targets() == null || plan.targets().isEmpty() || plan.targets().size() > 100
                || plan.allowedHosts() == null || plan.allowedHosts().isEmpty())
            throw new IllegalArgumentException("采集计划需有来源、批次、精确域名及1至100个详情页");
        for (String host : plan.allowedHosts()) {
            URI uri = GovernmentWebReaderTool.officialUri("https://" + host);
            if (!host.equals(uri.getHost())) throw new IllegalArgumentException("域名只填主机名，不含路径或端口");
        }
        for (Target target : plan.targets()) {
            allowed(target.url(), plan);
            if (target.contentSelector() != null && !target.contentSelector().isBlank())
                Jsoup.parse("<main></main>").select(target.contentSelector());
        }
    }

    private static URI allowed(String value, Plan plan) {
        URI uri = GovernmentWebReaderTool.officialUri(value);
        if (!plan.allowedHosts().contains(uri.getHost().toLowerCase(Locale.ROOT)))
            throw new IllegalArgumentException("目标域名不在本批次允许范围");
        return uri;
    }

    /** 限制完整响应大小，超限立即取消。 */
    private static final class LimitedBody implements HttpResponse.BodySubscriber<byte[]> {
        private final int maximum;
        private final CompletableFuture<byte[]> future = new CompletableFuture<>();
        private final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        private Flow.Subscription subscription;
        LimitedBody(int maximum) { this.maximum = maximum; }
        @Override public CompletionStage<byte[]> getBody() { return future; }
        @Override public void onSubscribe(Flow.Subscription value) { subscription = value; value.request(1); }
        @Override public void onNext(List<ByteBuffer> buffers) {
            for (ByteBuffer buffer : buffers) {
                if ((long) bytes.size() + buffer.remaining() > maximum) {
                    subscription.cancel(); future.completeExceptionally(new IOException("响应体超过大小限制")); return;
                }
                byte[] part = new byte[buffer.remaining()]; buffer.get(part); bytes.writeBytes(part);
            }
            subscription.request(1);
        }
        @Override public void onError(Throwable error) { future.completeExceptionally(error); }
        @Override public void onComplete() { future.complete(bytes.toByteArray()); }
    }
}
