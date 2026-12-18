package io.github.heartfire.policytong.crawler.site.bjpolicy;

import java.io.IOException;

/** HTTP 抽象，便于单测替换为本机桩；生产实现校验官方域名并限速。 */
public interface HttpTransport {
    record Response(int status, String contentType, byte[] body) { }

    Response get(String url) throws IOException, InterruptedException;
}
