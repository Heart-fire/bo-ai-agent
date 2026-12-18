package io.github.heartfire.policytong.crawler.site.bjpolicy;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.LongSupplier;

/** 北京站 HTTP 访问：仅允许配置的官方域名，随机限速，正常 TLS 校验（不绕过证书）。 */
public final class JdkHttpTransport implements HttpTransport {
    private final BeijingConfig config;
    private final HttpClient client;
    private final LongSupplier intervalMinMs;
    private final LongSupplier intervalMaxMs;
    private long lastRequestNanos;

    public JdkHttpTransport(BeijingConfig config) {
        this(config, HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(config.timeoutMs()))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build());
    }

    public JdkHttpTransport(BeijingConfig config, HttpClient client) {
        this(config, client, config::intervalMinMs, config::intervalMaxMs);
    }

    public JdkHttpTransport(BeijingConfig config, HttpClient client, LongSupplier intervalMinMs, LongSupplier intervalMaxMs) {
        this.config = config;
        this.client = client;
        this.intervalMinMs = intervalMinMs;
        this.intervalMaxMs = intervalMaxMs;
    }

    public JdkHttpTransport(BeijingConfig config, LongSupplier intervalMinMs, LongSupplier intervalMaxMs) {
        this(config, HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(config.timeoutMs()))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build(), intervalMinMs, intervalMaxMs);
    }

    @Override
    public synchronized HttpTransport.Response get(String url) throws IOException, InterruptedException {
        URI uri = validate(url);
        throttle();
        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofMillis(config.timeoutMs()))
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                        + "(KHTML, like Gecko) Chrome/143.0.0.0 Safari/537.36")
                .header("Accept", "*/*")
                .GET().build();
        HttpResponse<byte[]> response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());
        String contentType = response.headers().firstValue("content-type").orElse("application/octet-stream");
        return new HttpTransport.Response(response.statusCode(), contentType, response.body());
    }

    private URI validate(String url) {
        URI uri;
        try {
            uri = URI.create(url);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("URL 无效");
        }
        if (uri.getHost() == null || uri.getUserInfo() != null
                || !"https".equalsIgnoreCase(uri.getScheme())
                || !config.allowedHost().equalsIgnoreCase(uri.getHost().toLowerCase(Locale.ROOT))) {
            throw new IllegalArgumentException("仅允许访问北京官方域名的 HTTPS 地址");
        }
        return uri;
    }

    private void throttle() throws InterruptedException {
        long min = Math.max(0, intervalMinMs.getAsLong());
        long max = Math.max(min, intervalMaxMs.getAsLong());
        long waitMs = min == max ? min : ThreadLocalRandom.current().nextLong(min, max + 1);
        long waitNanos = waitMs * 1_000_000L - (System.nanoTime() - lastRequestNanos);
        if (lastRequestNanos != 0 && waitNanos > 0) {
            Thread.sleep(waitNanos / 1_000_000L, (int) (waitNanos % 1_000_000L));
        }
        lastRequestNanos = System.nanoTime();
    }
}
