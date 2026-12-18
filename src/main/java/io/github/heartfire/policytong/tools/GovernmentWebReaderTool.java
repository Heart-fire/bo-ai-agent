package io.github.heartfire.policytong.tools;

import cn.hutool.json.JSONUtil;
import org.jsoup.Jsoup;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;

/** 读取官方原文，搜索摘要仅作线索。 */
@Component
public class GovernmentWebReaderTool {
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NEVER).build();

    @Tool(description = "读取 gov.cn 官方原文，返回来源、观察时间和正文。")
    public String readOfficialPage(String url) throws IOException, InterruptedException {
        URI uri = officialUri(url);
        for (int redirect = 0; redirect <= 3; redirect++) {
            var request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(25))
                    .header("User-Agent", "PolicyResearch/1.0").GET().build();
            var response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
            try (var body = response.body()) {
                if (response.statusCode() >= 300 && response.statusCode() < 400) {
                    String location = response.headers().firstValue("location").orElseThrow(() -> new IOException("跳转响应缺少目标地址"));
                    uri = officialUri(uri.resolve(location).toString());
                    continue;
                }
                if (response.statusCode() != 200) throw new IOException("官方网页读取失败，状态码：" + response.statusCode());
                String contentType = response.headers().firstValue("content-type").orElse("");
                if (!contentType.toLowerCase(java.util.Locale.ROOT).contains("html"))
                    throw new IOException("此工具只读网页，PDF 需使用文档解析服务");
                byte[] bytes = body.readNBytes(2_000_001);
                if (bytes.length > 2_000_000) throw new IOException("官方网页超过读取大小限制");
                var document = Jsoup.parse(new java.io.ByteArrayInputStream(bytes), null, uri.toString());
                document.select("script,style,nav,header,footer,noscript").remove();
                var main = document.selectFirst("article,main,#mainText,.TRS_Editor,.article-content");
                String text = main == null ? document.body().text() : main.text();
                boolean truncated = text.length() > 24_000;
                return JSONUtil.toJsonStr(Map.of("url", uri.toString(), "title", document.title(),
                        "observedAt", Instant.now().toString(), "text", text.substring(0, Math.min(24_000, text.length())),
                        "truncated", truncated, "validity", "UNKNOWN"));
            }
        }
        throw new IOException("网页跳转次数超过限制");
    }

    public static URI officialUri(String value) {
        URI uri = URI.create(value);
        String host = uri.getHost();
        if (host == null || !(host.equalsIgnoreCase("gov.cn") || host.toLowerCase(java.util.Locale.ROOT).endsWith(".gov.cn"))
                || !("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                || uri.getUserInfo() != null || (uri.getPort() != -1 && uri.getPort() != 80 && uri.getPort() != 443))
            throw new IllegalArgumentException("此工具只读取 gov.cn 官方网页");
        return uri;
    }
}
