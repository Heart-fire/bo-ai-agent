package io.github.heartfire.policytong.policy.document;

import io.github.heartfire.policytong.policy.ingestion.CorpusManifestValidator;
import io.github.heartfire.policytong.policy.ingestion.OfficialCorpusFetcher;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ObjectStoreFlowTest {
    @TempDir Path temp;

    private static OfficialCorpusFetcher fetcher() {
        return new OfficialCorpusFetcher((uri, max) -> {
            if (uri.getPath().endsWith("a.pdf"))
                return new OfficialCorpusFetcher.Response(200, "application/pdf", null,
                        "%PDF-对象存储测试".getBytes(StandardCharsets.UTF_8));
            return new OfficialCorpusFetcher.Response(200, "text/html;charset=utf-8", null,
                    ("<html><title>合成指南</title><article><p>仅用于对象存储测试，不是真实政策。</p>"
                            + "<a href='a.pdf'>附件</a></article></html>").getBytes(StandardCharsets.UTF_8));
        }, 0);
    }

    private static OfficialCorpusFetcher.Plan plan(String batch) {
        return new OfficialCorpusFetcher.Plan("synthetic-store", batch, List.of("rsj.beijing.gov.cn"),
                List.of(new OfficialCorpusFetcher.Target("https://rsj.beijing.gov.cn/guide.html", "g-1", "article")));
    }

    @Test
    void localStoreFetchesValidatesAndKeepsManifestImmutable() throws Exception {
        var store = new LocalObjectStore(temp.resolve("dataset"));
        String key = fetcher().fetch(plan("batch-local"), store);
        assertEquals("batches/batch-local/manifest.jsonl", key);
        var report = new CorpusManifestValidator().validate(store, key);
        assertTrue(report.valid(), report.issues().toString());
        assertEquals(2, report.verifiedFileReferences());
        assertTrue(store.exists(key));
        assertThrows(FileAlreadyExistsException.class, () -> fetcher().fetch(plan("batch-local"), store));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "POLICY_MINIO_TEST", matches = "true")
    void minioStoreFetchesValidatesAndKeepsManifestImmutable() throws Exception {
        String endpoint = env("MINIO_ENDPOINT", "http://127.0.0.1:9000");
        String access = env("MINIO_ACCESS_KEY", "policy_minio");
        String secret = env("MINIO_SECRET_KEY", "policy_minio_dev");
        String bucket = env("MINIO_TEST_BUCKET", "policy-corpus-test");
        String prefix = "test-" + UUID.randomUUID().toString().substring(0, 8);
        var store = new MinioObjectStore(endpoint, access, secret, bucket, prefix);
        String key = fetcher().fetch(plan("batch-" + prefix), store);
        var report = new CorpusManifestValidator().validate(store, key);
        assertTrue(report.valid(), report.issues().toString());
        assertEquals(2, report.verifiedFileReferences());
        byte[] manifest = store.get(key);
        assertTrue(manifest.length > 0);
        assertThrows(FileAlreadyExistsException.class, () -> fetcher().fetch(plan("batch-" + prefix), store));
        assertEquals(store.location(), "minio://" + bucket + "/" + prefix);
        assertTrue(store.putRaw("同一哈希内容".getBytes(StandardCharsets.UTF_8), false).startsWith("raw/files/"));
    }

    private static String env(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }
}
