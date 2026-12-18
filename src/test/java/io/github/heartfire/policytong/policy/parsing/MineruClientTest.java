package io.github.heartfire.policytong.policy.parsing;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class MineruClientTest {
    private HttpServer server;
    private URI base;
    private MineruClient client;
    @TempDir Path root;

    @BeforeEach void setup() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.start();
        base = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/");
        client = new MineruClient(HttpClient.newHttpClient(), base, "test-token-only");
    }
    @AfterEach void stop() { server.stop(0); }

    @Test void requestsVlmTableParsingAndDoesNotLeakTokenToUploadStorage() throws Exception {
        AtomicReference<String> received = new AtomicReference<>();
        AtomicReference<String> uploadAuth = new AtomicReference<>();
        server.createContext("/api/v4/file-urls/batch", exchange -> {
            assertEquals("Bearer test-token-only", exchange.getRequestHeaders().getFirst("Authorization"));
            received.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            respond(exchange, "{\"code\":0,\"data\":{\"batch_id\":\"batch-1\",\"file_urls\":[\"" + base.resolve("upload") + "\"]}}");
        });
        server.createContext("/upload", exchange -> {
            uploadAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            assertEquals("sample PDF bytes", new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            respond(exchange, "");
        });
        var ticket = client.requestUpload("test.pdf", "document-1");
        Path file = root.resolve("test.pdf"); Files.writeString(file, "sample PDF bytes");
        client.upload(ticket, file);
        assertEquals("batch-1", ticket.batchId());
        assertTrue(received.get().contains("\"model_version\":\"vlm\""));
        assertTrue(received.get().contains("\"enable_table\":true"));
        assertNull(uploadAuth.get());
    }
    @Test void distinguishesPendingDoneAndFailedWithoutWaitingInsideTheClient() throws Exception {
        server.createContext("/api/v4/extract-results/batch/b1", exchange -> respond(exchange,
                "{\"code\":0,\"data\":{\"extract_result\":[{\"state\":\"pending\"},{\"state\":\"done\",\"full_zip_url\":\"https://example.org/result.zip\"},{\"state\":\"failed\",\"err_msg\":\"unreadable\"}]}}"));
        var status = client.poll("b1");
        assertEquals(3, status.size());
        assertNull(status.get(0).resultZip());
        assertEquals(URI.create("https://example.org/result.zip"), status.get(1).resultZip());
        assertEquals("failed", status.get(2).state());
    }
    @Test void rejectsProviderErrorsAndInvalidOrOversizedInputs() throws Exception {
        server.createContext("/api/v4/file-urls/batch", exchange -> respond(exchange, "{\"code\":-10001,\"msg\":\"failure\"}"));
        assertThrows(java.io.IOException.class, () -> client.requestUpload("test.pdf", "doc-1"));
        assertThrows(IllegalArgumentException.class, () -> client.requestUpload("../test.pdf", "doc-1"));
        assertThrows(IllegalArgumentException.class, () -> client.poll("../wrong"));
        Path file = root.resolve("empty.pdf"); Files.writeString(file, "");
        assertThrows(IllegalArgumentException.class, () -> client.upload(new MineruClient.UploadTicket("b1", "empty.pdf", base), file));
        assertThrows(IllegalArgumentException.class, () -> new MineruClient(""));
    }
    private static void respond(com.sun.net.httpserver.HttpExchange exchange, String text) throws java.io.IOException {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(200, bytes.length == 0 ? -1 : bytes.length);
        if (bytes.length > 0) exchange.getResponseBody().write(bytes);
        exchange.close();
    }
}
