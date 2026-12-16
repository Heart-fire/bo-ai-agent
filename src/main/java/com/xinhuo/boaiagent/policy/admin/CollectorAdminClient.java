package com.xinhuo.boaiagent.policy.admin;

import com.fasterxml.jackson.databind.JsonNode;
import com.xinhuo.boaiagent.policy.auth.AuthFailure;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.net.http.HttpClient;
import java.time.Duration;

@Component
public class CollectorAdminClient {
    private final RestClient client;

    public CollectorAdminClient(@Value("${policy.collector.base-url:http://127.0.0.1:8124}") String baseUrl) {
        var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
        var factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(Duration.ofSeconds(5));
        client = RestClient.builder().baseUrl(baseUrl).requestFactory(factory).build();
    }

    public JsonNode sites() {
        var data = read(client.get().uri("/api/collector/sites"));
        if (!data.isArray()) throw unavailable();
        return data;
    }

    public JsonNode batches(String siteCode, int limit, int offset) {
        return read(client.get().uri(uri -> uri.path("/api/collector/sites/{siteCode}/batches")
                .queryParam("limit", Math.clamp(limit, 1, 100))
                .queryParam("offset", Math.max(0, offset))
                .build(siteCode(siteCode))));
    }

    public JsonNode batch(String siteCode, long id) {
        return read(client.get().uri("/api/collector/sites/{siteCode}/batches/{id}", siteCode(siteCode), id));
    }

    private JsonNode read(RestClient.RequestHeadersSpec<?> request) {
        try {
            var data = request.retrieve().body(JsonNode.class);
            if (data == null || data.isNull()) throw unavailable();
            return data;
        } catch (RestClientResponseException e) {
            if (e.getStatusCode().value() == 404) {
                throw new AuthFailure(404, "COLLECTOR_NOT_FOUND", "站点或抓取批次不存在");
            }
            throw unavailable();
        } catch (RestClientException e) {
            throw unavailable();
        }
    }

    private static String siteCode(String code) {
        if (!code.matches("[A-Za-z0-9_-]{1,64}")) {
            throw new AuthFailure(400, "INVALID_SITE_CODE", "站点编码无效");
        }
        return code;
    }

    private static AuthFailure unavailable() {
        return new AuthFailure(503, "COLLECTOR_UNAVAILABLE", "暂时无法读取抓取服务，请稍后重试");
    }
}
