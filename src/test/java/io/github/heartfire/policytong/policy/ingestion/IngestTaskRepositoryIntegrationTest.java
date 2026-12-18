package io.github.heartfire.policytong.policy.ingestion;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.time.Duration;
import java.util.HashSet;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.*;

/** 显式启用后验证真实本机数据库。 */
@EnabledIfEnvironmentVariable(named = "POLICY_INGEST_TEST_DB", matches = "true")
class IngestTaskRepositoryIntegrationTest {
    private static IngestTaskRepository repository;
    private static IngestTaskRepository.Connections connections;
    private final ObjectMapper mapper = new ObjectMapper();

    @TempDir
    Path root;

    @BeforeAll
    static void setupSchema() throws Exception {
        String port = System.getenv().getOrDefault("POLICY_INGEST_DB_PORT", "55432");
        if (!port.matches("[0-9]{1,5}")) {
            throw new IllegalArgumentException("Invalid local test port");
        }
        String password = System.getenv().getOrDefault("POLICY_INGEST_DB_PASSWORD", "policy_local_dev");
        connections = () -> DriverManager.getConnection(
                "jdbc:postgresql://127.0.0.1:" + port + "/policy_agent_local_test", "policy_dev", password);
        repository = new IngestTaskRepository(connections);
        repository.initializeSchema();
    }

    @BeforeEach
    void clearDedicatedTestTable() throws Exception {
        try (var connection = connections.open(); var statement = connection.createStatement()) {
            statement.execute("TRUNCATE policy_ingestion.t_policy_ingest_task");
        }
    }

    @Test
    void initializesSchemaIdempotently() throws Exception {
        repository.initializeSchema();
        repository.initializeSchema();
        try (var connection = connections.open(); var statement = connection.createStatement();
             var result = statement.executeQuery("SELECT count(*) FROM policy_ingestion.schema_migration")) {
            assertTrue(result.next());
            assertEquals(3, result.getInt(1));
        }
    }

    @Test
    void deduplicatesSubmissionAndRejectsDifferentInputsUnderTheSameKey() throws Exception {
        var task = repository.submit("pilot-001", "{\"manifest\":\"a\"}", 3);
        assertEquals(task.id(), repository.submit("pilot-001", "{\"manifest\":\"a\"}", 3).id());
        assertThrows(IllegalArgumentException.class,
                () -> repository.submit("pilot-001", "{\"manifest\":\"b\"}", 3));
        assertThrows(IllegalArgumentException.class,
                () -> repository.submit("pilot-001", "{\"manifest\":\"a\"}", 2));
    }

    @Test
    void concurrentDuplicateSubmissionsReturnOneId() throws Exception {
        try (var executor = Executors.newFixedThreadPool(6)) {
            var calls = java.util.stream.IntStream.range(0, 12)
                    .<Callable<UUID>>mapToObj(i -> () -> repository.submit("same-key", "{}", 3).id()).toList();
            var ids = new HashSet<UUID>();
            for (var future : executor.invokeAll(calls)) {
                ids.add(future.get());
            }
            assertEquals(1, ids.size());
        }
    }

    @Test
    void concurrentWorkersCannotClaimTheSameLiveTask() throws Exception {
        for (int i = 0; i < 12; i++) {
            repository.submit("parallel-" + i, "{}", 3);
        }
        try (var executor = Executors.newFixedThreadPool(6)) {
            var calls = java.util.stream.IntStream.range(0, 18)
                    .<Callable<java.util.Optional<IngestTask>>>mapToObj(i -> () -> repository.claim(Duration.ofMinutes(2))).toList();
            var ids = new HashSet<UUID>();
            int claimed = 0;
            for (var future : executor.invokeAll(calls)) {
                var task = future.get();
                if (task.isPresent()) {
                    claimed++;
                    assertTrue(ids.add(task.orElseThrow().id()));
                    assertEquals(1, task.orElseThrow().attempts());
                }
            }
            assertEquals(12, claimed);
        }
    }

    @Test
    void expiredLeaseIsReclaimedAndOldOwnerCannotCommitOrRenew() throws Exception {
        var created = repository.submit("crash-recover", "{}", 3);
        var oldOwner = repository.claim(Duration.ofMinutes(2)).orElseThrow();
        expireLease(created.id());
        assertFalse(repository.renew(oldOwner, Duration.ofMinutes(2)));
        assertFalse(repository.finish(oldOwner, "SUCCEEDED", "{}", null));
        var newOwner = new IngestTaskRepository(connections).claim(Duration.ofMinutes(2)).orElseThrow();
        assertEquals(created.id(), newOwner.id());
        assertEquals(2, newOwner.attempts());
        assertNotEquals(oldOwner.leaseToken(), newOwner.leaseToken());
        assertFalse(repository.retry(oldOwner, Duration.ZERO, "STALE_WORKER"));
        assertFalse(repository.finish(oldOwner, "SUCCEEDED", "{}", null));
        assertTrue(repository.finish(newOwner, "SUCCEEDED", "{\"ok\":true}", null));
        assertEquals("SUCCEEDED", repository.find(created.id()).orElseThrow().status());
        assertTrue(repository.claim(Duration.ofSeconds(30)).isEmpty());
    }

    @Test
    void appliesBackoffAndStopsAtTheRetryLimit() throws Exception {
        var task = repository.submit("retry-limit", "{}", 2);
        var first = repository.claim(Duration.ofMinutes(2)).orElseThrow();
        assertTrue(repository.retry(first, Duration.ofHours(1), "INPUT_IO_ERROR"));
        assertEquals("RETRY_WAIT", repository.find(task.id()).orElseThrow().status());
        assertTrue(repository.claim(Duration.ofMinutes(2)).isEmpty());
        try (var connection = connections.open(); var statement = connection.createStatement()) {
            statement.executeUpdate("UPDATE policy_ingestion.t_policy_ingest_task SET next_attempt_at = clock_timestamp() - interval '1 second'");
        }
        var second = repository.claim(Duration.ofMinutes(2)).orElseThrow();
        assertEquals(2, second.attempts());
        assertTrue(repository.retry(second, Duration.ZERO, "INPUT_IO_ERROR"));
        assertEquals("FAILED", repository.find(task.id()).orElseThrow().status());
        assertTrue(repository.claim(Duration.ofMinutes(2)).isEmpty());
    }

    @Test
    void workerDyingOnItsLastAttemptDoesNotStrandRunningState() throws Exception {
        var task = repository.submit("last-crash", "{}", 1);
        repository.claim(Duration.ofMinutes(2)).orElseThrow();
        expireLease(task.id());
        assertTrue(repository.claim(Duration.ofMinutes(2)).isEmpty());
        var recovered = repository.find(task.id()).orElseThrow();
        assertEquals("FAILED", recovered.status());
        assertEquals("LEASE_EXPIRED_MAX_ATTEMPTS", recovered.lastErrorCode());
    }

    @Test
    void heartbeatExtendsOwnershipAndTerminalRowsCannotChangeAgain() throws Exception {
        var task = repository.submit("renew", "{}", 3);
        var owner = repository.claim(Duration.ofSeconds(5)).orElseThrow();
        assertTrue(repository.renew(owner, Duration.ofMinutes(2)));
        assertTrue(repository.find(task.id()).orElseThrow().leaseExpiresAt().isAfter(owner.leaseExpiresAt()));
        assertTrue(repository.finish(owner, "REJECTED", "{\"valid\":false}", "CORPUS_VALIDATION_FAILED"));
        assertFalse(repository.finish(owner, "SUCCEEDED", "{}", null));
        assertFalse(repository.retry(owner, Duration.ZERO, "INPUT_IO_ERROR"));
    }

    @Test
    void workerPersistsValidationReportsAndRejectsCorruptedRawContent() throws Exception {
        Path manifest = writeCorpus();
        var input = ManifestValidationInput.capture(root, manifest);
        var good = repository.submit("good-corpus", mapper.writeValueAsString(input), 3);
        var worker = new ManifestValidationWorker(repository);
        assertEquals(new ManifestValidationWorker.RunSummary(1, 1, 0), worker.runAvailable(10, 2));
        var completed = new IngestTaskRepository(connections).find(good.id()).orElseThrow();
        assertEquals("SUCCEEDED", completed.status());
        assertTrue(mapper.readTree(completed.result()).path("valid").asBoolean());
        Files.writeString(root.resolve("raw.html"), "modified raw file");
        var bad = repository.submit("bad-corpus", mapper.writeValueAsString(input), 3);
        worker.runAvailable(1, 1);
        assertEquals("REJECTED", repository.find(bad.id()).orElseThrow().status());
        assertEquals("CORPUS_VALIDATION_FAILED", repository.find(bad.id()).orElseThrow().lastErrorCode());
    }

    @Test
    void refusesChangedManifestsAndRetriesMissingManifestsToLimit() throws Exception {
        Path manifest = writeCorpus();
        var input = ManifestValidationInput.capture(root, manifest);
        var changed = repository.submit("changed-input", mapper.writeValueAsString(input), 3);
        Files.writeString(manifest, "different manifest");
        var worker = new ManifestValidationWorker(repository, Duration.ofSeconds(30), Duration.ZERO);
        worker.runAvailable(1, 1);
        assertEquals("MANIFEST_CHANGED", repository.find(changed.id()).orElseThrow().lastErrorCode());
        var missing = repository.submit("missing-input", mapper.writeValueAsString(input), 3);
        Files.delete(manifest);
        assertEquals(3, worker.runAvailable(3, 1).committed());
        var failed = repository.find(missing.id()).orElseThrow();
        assertEquals("FAILED", failed.status());
        assertEquals(3, failed.attempts());
        assertEquals("INPUT_IO_ERROR", failed.lastErrorCode());
    }

    @Test
    void databaseRejectsInconsistentLeaseStateAndInvalidAttemptPolicy() throws Exception {
        var task = repository.submit("constraint-test", "{}", 3);
        try (var connection = connections.open(); var statement = connection.prepareStatement(
                "UPDATE policy_ingestion.t_policy_ingest_task SET status = 'RUNNING' WHERE id = ?")) {
            statement.setObject(1, task.id());
            assertThrows(java.sql.SQLException.class, statement::executeUpdate);
        }
        assertThrows(IllegalArgumentException.class, () -> repository.submit("bad", "{}", 0));
        assertThrows(IllegalArgumentException.class, () -> repository.claim(Duration.ZERO));
    }

    private Path writeCorpus() throws Exception {
        byte[] html = "<html><body>LOCAL FIXTURE ONLY</body></html>".getBytes(StandardCharsets.UTF_8);
        Files.write(root.resolve("raw.html"), html);
        var entry = mapper.createObjectNode();
        entry.put("schema_version", "1.0").put("batch_id", "test-batch").put("source_id", "fixture")
                .put("url", "https://example.org/policy").put("fetched_at", "2026-11-29T10:00:00+08:00")
                .put("http_status", 200).put("content_type", "text/html").put("raw_path", "raw.html")
                .put("raw_bytes", html.length).put("raw_sha256", IngestTaskRepository.sha256(new String(html, StandardCharsets.UTF_8)));
        Path manifest = root.resolve("manifest.jsonl");
        Files.writeString(manifest, entry.toString());
        return manifest;
    }

    private void expireLease(UUID id) throws Exception {
        try (var connection = connections.open(); var statement = connection.prepareStatement("""
                UPDATE policy_ingestion.t_policy_ingest_task
                SET lease_expires_at = clock_timestamp() - interval '1 second' WHERE id = ?
                """)) {
            statement.setObject(1, id);
            statement.executeUpdate();
        }
    }
}
