package io.github.heartfire.policytong.policy.parsing;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 对接解析服务，分开提交与查询，便于恢复。 */
public final class MineruClient {
    private static final long MAX_RESULT_ZIP_BYTES = 50_000_000L;
    public record UploadTicket(String batchId, String fileName, URI uploadUrl) { }
    public record ParseStatus(String fileName, String dataId, String state, URI resultZip, String error) { }
    private final HttpClient client;
    private final URI base;
    private final String token;
    private final ObjectMapper mapper = new ObjectMapper();

    public MineruClient(String token) {
        this(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).followRedirects(HttpClient.Redirect.NEVER).build(),
                URI.create("https://mineru.net/"), token);
    }

    public MineruClient(HttpClient client, URI base, String token) {
        if (token == null || token.isBlank()) throw new IllegalArgumentException("请配置 MINERU_API_TOKEN 密钥");
        if (base == null || base.getScheme() == null || base.getHost() == null) {
            throw new IllegalArgumentException("解析服务地址无效");
        }
        boolean local = "http".equalsIgnoreCase(base.getScheme())
                && java.util.Set.of("127.0.0.1", "localhost", "[::1]", "::1").contains(base.getHost());
        if (!"https".equalsIgnoreCase(base.getScheme()) && !local) {
            throw new IllegalArgumentException("解析服务地址必须为 HTTPS 或本机测试地址");
        }
        this.client = client; this.base = base; this.token = token;
    }

    /** 先保存批次号再上传，避免中断后重复提交。 */
    public UploadTicket requestUpload(String fileName, String dataId) throws IOException, InterruptedException {
        if (!fileName.matches("[^/\\\\]{1,180}\\.(?i:pdf|png|jpg|jpeg|docx?|pptx?|xlsx?)")
                || !dataId.matches("[A-Za-z0-9_.-]{1,128}")) throw new IllegalArgumentException("文件名或数据标识不符合要求");
        String body = mapper.writeValueAsString(Map.of("files", List.of(Map.of("name", fileName, "data_id", dataId,
                "is_ocr", true)), "model_version", "vlm", "enable_table", true, "enable_formula", true, "language", "ch"));
        var request = api("api/v4/file-urls/batch").header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body)).build();
        JsonNode data = sendJson(request);
        String batchId = data.path("batch_id").asText();
        JsonNode urls = data.path("file_urls");
        if (batchId.isBlank() || !urls.isArray() || urls.size() != 1) throw new IOException("解析服务未返回完整上传信息");
        return new UploadTicket(batchId, fileName, remoteUri(urls.get(0).asText()));
    }

    public void upload(UploadTicket ticket, Path file) throws IOException, InterruptedException {
        long bytes = Files.size(file);
        if (bytes <= 0 || bytes > 200_000_000L) throw new IllegalArgumentException("待解析文件大小必须为 1 至 200000000 字节");
        // 上传临时地址不携带解析服务密钥。
        var request = HttpRequest.newBuilder(remoteUri(ticket.uploadUrl().toString())).timeout(Duration.ofMinutes(3))
                .PUT(HttpRequest.BodyPublishers.ofFile(file)).build();
        var response = client.send(request, HttpResponse.BodyHandlers.discarding());
        if (response.statusCode() < 200 || response.statusCode() >= 300)
            throw new IOException("解析文件上传失败，状态码：" + response.statusCode());
    }

    /** 直接上传字节，不落临时文件；预签名地址不携带解析服务密钥。 */
    public void upload(UploadTicket ticket, byte[] content) throws IOException, InterruptedException {
        if (content == null || content.length == 0 || content.length > 200_000_000)
            throw new IllegalArgumentException("待解析文件大小必须为 1 至 200000000 字节");
        var request = HttpRequest.newBuilder(remoteUri(ticket.uploadUrl().toString())).timeout(Duration.ofMinutes(3))
                .PUT(HttpRequest.BodyPublishers.ofByteArray(content)).build();
        var response = client.send(request, HttpResponse.BodyHandlers.discarding());
        if (response.statusCode() < 200 || response.statusCode() >= 300)
            throw new IOException("解析文件上传失败，状态码：" + response.statusCode());
    }

    /** 下载结果 ZIP（不携带解析服务密钥）；限制体积，防止异常响应占满内存。 */
    public byte[] downloadResult(URI resultZip) throws IOException, InterruptedException {
        if (resultZip == null) throw new IOException("解析服务未返回结果地址");
        URI target = remoteUri(resultZip.toString());
        var request = HttpRequest.newBuilder(target).timeout(Duration.ofMinutes(2)).GET().build();
        var response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
        try (var body = response.body()) {
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                body.readNBytes(1024);
                throw new IOException("解析结果下载失败，状态码：" + response.statusCode());
            }
            byte[] bytes = body.readNBytes((int) Math.min(Integer.MAX_VALUE, MAX_RESULT_ZIP_BYTES + 1));
            if (bytes.length > MAX_RESULT_ZIP_BYTES) throw new IOException("解析结果压缩包超过大小限制");
            if (bytes.length == 0) throw new IOException("解析结果压缩包为空");
            return bytes;
        }
    }

    public List<ParseStatus> poll(String batchId) throws IOException, InterruptedException {
        if (!batchId.matches("[A-Za-z0-9_-]{1,128}")) throw new IllegalArgumentException("批次编号不符合要求");
        JsonNode data = sendJson(api("api/v4/extract-results/batch/" + batchId).GET().build());
        JsonNode results = data.path("extract_result");
        if (!results.isArray()) throw new IOException("解析服务未返回结果列表");
        List<ParseStatus> states = new ArrayList<>();
        for (JsonNode item : results) {
            String state = item.path("state").asText();
            if (!java.util.Set.of("waiting-file", "pending", "running", "converting", "done", "failed").contains(state))
                throw new IOException("解析服务返回未知状态");
            URI result = "done".equals(state) ? remoteUri(item.path("full_zip_url").asText()) : null;
            states.add(new ParseStatus(item.path("file_name").asText(), item.path("data_id").asText(), state,
                    result, item.path("err_msg").asText())) ;
        }
        return List.copyOf(states);
    }

    private HttpRequest.Builder api(String path) {
        return HttpRequest.newBuilder(base.resolve(path)).timeout(Duration.ofSeconds(30))
                .header("Authorization", "Bearer " + token).header("Accept", "application/json");
    }

    private JsonNode sendJson(HttpRequest request) throws IOException, InterruptedException {
        var response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
        try (var body = response.body()) {
            if (response.statusCode() != 200) throw new IOException("解析服务请求失败，状态码：" + response.statusCode());
            byte[] bytes = body.readNBytes(2_000_001);
            if (bytes.length > 2_000_000) throw new IOException("解析服务返回内容超过大小限制");
            JsonNode result = mapper.readTree(bytes);
            if (result == null || !result.path("code").isIntegralNumber() || result.path("code").asInt() != 0)
                throw new IOException("解析服务拒绝请求，请核对账号、额度和错误码");
            if (!result.path("data").isObject()) throw new IOException("解析服务未返回有效数据");
            return result.get("data");
        }
    }

    private URI remoteUri(String value) throws IOException {
        try {
            URI uri = URI.create(value);
            // 仅测试服务允许本地明文连接。
            boolean localTest = "http".equals(base.getScheme()) && base.getHost().equals(uri.getHost())
                    && "http".equals(uri.getScheme()) && base.getPort() == uri.getPort();
            if (!("https".equals(uri.getScheme()) || localTest) || uri.getHost() == null || uri.getUserInfo() != null)
                throw new IllegalArgumentException();
            return uri;
        } catch (IllegalArgumentException e) { throw new IOException("解析服务返回的文件地址无效"); }
    }
}
