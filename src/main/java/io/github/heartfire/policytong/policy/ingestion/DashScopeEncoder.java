package io.github.heartfire.policytong.policy.ingestion;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/** DashScope OpenAI 兼容向量接口的最小客户端，供离线 CLI 使用；密钥只从环境变量读取。 */
public final class DashScopeEncoder implements HtmlCorpusImporter.Encoder {
    private static final int BATCH_SIZE = 8;
    private final HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    private final ObjectMapper mapper = new ObjectMapper();
    private final URI endpoint;
    private final String apiKey;
    private final String model;
    private final int dimensions;

    public DashScopeEncoder(URI endpoint, String apiKey, String model, int dimensions) {
        if (apiKey == null || apiKey.isBlank()) throw new IllegalArgumentException("向量服务密钥不能为空");
        if (!"https".equalsIgnoreCase(endpoint.getScheme())
                && !("http".equalsIgnoreCase(endpoint.getScheme())
                && ("127.0.0.1".equals(endpoint.getHost()) || "localhost".equals(endpoint.getHost())))) {
            throw new IllegalArgumentException("向量服务地址必须为 HTTPS，或本机测试地址");
        }
        if (dimensions < 1 || dimensions > 2000) throw new IllegalArgumentException("向量维度必须为 1 至 2000");
        this.endpoint = endpoint;
        this.apiKey = apiKey;
        this.model = model;
        this.dimensions = dimensions;
    }

    public static DashScopeEncoder fromEnv() {
        String key = env("DASHSCOPE_API_KEY", env("POLICY_EMBEDDING_API_KEY", ""));
        if (key.isBlank()) {
            return null;
        }
        String base = env("POLICY_EMBEDDING_ENDPOINT", "https://dashscope.aliyuncs.com/compatible-mode/v1/embeddings");
        String model = env("POLICY_EMBEDDING_MODEL", "text-embedding-v4");
        int dimensions = Integer.parseInt(env("POLICY_EMBEDDING_DIMENSIONS", "1024"));
        return new DashScopeEncoder(URI.create(base), key, model, dimensions);
    }

    public String model() {
        return model;
    }

    public int dimensions() {
        return dimensions;
    }

    @Override
    public List<float[]> encode(List<String> texts) {
        if (texts == null || texts.isEmpty()) {
            return List.of();
        }
        List<float[]> vectors = new ArrayList<>(texts.size());
        for (int start = 0; start < texts.size(); start += BATCH_SIZE) {
            vectors.addAll(embed(texts.subList(start, Math.min(start + BATCH_SIZE, texts.size()))));
        }
        return vectors;
    }

    private List<float[]> embed(List<String> batch) {
        try {
            ObjectNode body = mapper.createObjectNode();
            body.put("model", model);
            body.put("dimensions", dimensions);
            ArrayNode input = body.putArray("input");
            batch.forEach(input::add);
            HttpRequest request = HttpRequest.newBuilder(endpoint).timeout(Duration.ofSeconds(60))
                    .header("Authorization", "Bearer " + apiKey)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body)))
                    .build();
            HttpResponse<byte[]> response = client.send(request, HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IllegalStateException("向量服务调用失败，状态码：" + response.statusCode());
            }
            JsonNode data = mapper.readTree(response.body()).path("data");
            if (!data.isArray() || data.size() != batch.size()) {
                throw new IllegalStateException("向量服务返回数量与输入不一致");
            }
            List<float[]> result = new ArrayList<>(batch.size());
            for (int i = 0; i < batch.size(); i++) {
                result.add(null);
            }
            for (JsonNode item : data) {
                int index = item.path("index").asInt(-1);
                JsonNode embedding = item.path("embedding");
                if (index < 0 || index >= batch.size() || !embedding.isArray() || embedding.size() != dimensions) {
                    throw new IllegalStateException("向量服务返回的维度或序号不正确");
                }
                float[] vector = new float[dimensions];
                for (int i = 0; i < dimensions; i++) {
                    if (!embedding.get(i).isNumber()) {
                        throw new IllegalStateException("向量服务返回了非数值内容");
                    }
                    vector[i] = (float) embedding.get(i).asDouble();
                    if (!Float.isFinite(vector[i])) {
                        throw new IllegalStateException("向量包含无效数值");
                    }
                }
                result.set(index, vector);
            }
            for (float[] vector : result) {
                if (vector == null) {
                    throw new IllegalStateException("向量服务返回序号不完整");
                }
            }
            return result;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("向量服务调用被中断", e);
        } catch (IOException e) {
            throw new IllegalStateException("向量服务调用失败：" + e.getClass().getSimpleName(), e);
        }
    }

    private static String env(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }
}
