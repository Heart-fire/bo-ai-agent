package com.xinhuo.boaiagent.policy.ingestion;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.*;

class CorpusManifestValidatorTest {
    @TempDir
    Path root;
    private final ObjectMapper mapper = new ObjectMapper();
    private final CorpusManifestValidator validator = new CorpusManifestValidator();

    @Test
    void validatesRawFilesWithoutCountingRepeatedCapturesAsNewContent() throws Exception {
        ObjectNode entry = successfulEntry();
        var report = validate(entry + "\n" + entry);
        assertTrue(report.valid());
        assertEquals(2, report.validRecords());
        assertEquals(2, report.verifiedFileReferences());
        assertEquals(1, report.distinctVerifiedHashes());
    }

    @Test
    void detectsCorruptionButContinuesCheckingLaterRecords() throws Exception {
        ObjectNode good = successfulEntry();
        ObjectNode bad = good.deepCopy().put("raw_sha256", "0".repeat(64));
        var report = validate(bad + "\n" + good);
        assertFalse(report.valid());
        assertEquals(1, report.invalidRecords());
        assertEquals(1, report.validRecords());
        assertEquals("raw_sha256", report.issues().getFirst().field());
        assertEquals(1, report.issues().getFirst().line());
    }

    @Test
    void rejectsMissingFilesAndWrongByteCounts() throws Exception {
        ObjectNode entry = successfulEntry();
        assertFalse(validate(entry.deepCopy().put("raw_path", "missing.pdf").toString()).valid());
        assertFalse(validate(entry.put("raw_bytes", 999).toString()).valid());
    }

    @Test
    void rejectsFilesOutsideTheDataset() throws Exception {
        ObjectNode entry = successfulEntry();
        assertFalse(validate(entry.deepCopy().put("raw_path", "../outside.html").toString()).valid());
        assertFalse(validate(entry.put("raw_path", root.resolve("raw.html").toString()).toString()).valid());
    }

    @Test
    void requiresErrorDetailsForHttpAndTransportFailures() throws Exception {
        ObjectNode entry = successfulEntry().put("http_status", 404);
        assertFalse(validate(entry.toString()).valid());
        entry.put("fetch_error", "HTTP_NOT_FOUND");
        var report = validate(entry.toString());
        assertTrue(report.valid());
        assertEquals(1, report.failedFetchRecords());
        assertEquals(0, report.verifiedFileReferences());
        entry.putNull("http_status").put("fetch_error", "CONNECT_TIMEOUT");
        assertTrue(validate(entry.toString()).valid());
    }

    @Test
    void requires304ToReferencePreviouslySavedBytes() throws Exception {
        ObjectNode entry = successfulEntry().put("http_status", 304);
        assertTrue(validate(entry.toString()).valid());
        entry.remove("raw_path");
        assertFalse(validate(entry.toString()).valid());
    }

    @Test
    void checksSuccessfulAttachmentsAndKeepsFailedDownloadRecords() throws Exception {
        ObjectNode entry = successfulEntry();
        ObjectNode link = entry.putArray("links").addObject();
        link.put("url", "https://example.org/annex.pdf").put("download_status", "success")
                .put("raw_path", entry.path("raw_path").asText())
                .put("raw_sha256", "0".repeat(64));
        var report = validate(entry.toString());
        assertFalse(report.valid());
        assertEquals("links[0].raw_sha256", report.issues().getFirst().field());
        link.put("raw_sha256", entry.path("raw_sha256").asText());
        assertTrue(validate(entry.toString()).valid());
        link.put("download_status", "failed");
        link.remove("raw_path");
        link.remove("raw_sha256");
        assertTrue(validate(entry.toString()).valid());
    }

    @Test
    void rejectsAmbiguousJsonAndMissingTimezoneAndUnknownSchema() throws Exception {
        assertFalse(validate("{broken}\n{\"schema_version\":\"1.0\",\"schema_version\":\"2.0\"}").valid());
        assertFalse(validate(successfulEntry() + " {}").valid());
        assertFalse(validate(successfulEntry().put("fetched_at", "2026-11-29T10:00:00").toString()).valid());
        assertFalse(validate(successfulEntry().put("schema_version", "2.0").toString()).valid());
        assertFalse(validate(successfulEntry().put("http_status", "200").toString()).valid());
    }

    @Test
    void acceptsUtf8BomButRejectsEmptyManifestAndEmptySuccessfulFiles() throws Exception {
        ObjectNode entry = successfulEntry();
        assertTrue(validate("\uFEFF" + entry).valid());
        assertFalse(validate("").valid());
        Files.writeString(root.resolve("raw.html"), "");
        entry.put("raw_bytes", 0).put("raw_sha256", hash(new byte[0]));
        assertFalse(validate(entry.toString()).valid());
    }

    @Test
    void rejectsNonHttpUrlsAndInvalidAttachmentStates() throws Exception {
        assertFalse(validate(successfulEntry().put("url", "file:///tmp/raw.html").toString()).valid());
        ObjectNode entry = successfulEntry();
        entry.putArray("links").addObject().put("url", "https://example.org/file.pdf")
                .put("download_status", "unknown");
        assertFalse(validate(entry.toString()).valid());
    }

    private ObjectNode successfulEntry() throws IOException, NoSuchAlgorithmException {
        byte[] raw = "<html><body>本地测试样本，并非真实政策</body></html>".getBytes(StandardCharsets.UTF_8);
        Files.write(root.resolve("raw.html"), raw);
        ObjectNode entry = mapper.createObjectNode();
        entry.put("schema_version", "1.0").put("batch_id", "test-001").put("source_id", "test-source")
                .put("url", "https://example.org/policy/1").put("fetched_at", "2026-11-29T10:00:00+08:00")
                .put("http_status", 200).put("content_type", "text/html").put("raw_path", "raw.html")
                .put("raw_bytes", raw.length).put("raw_sha256", hash(raw));
        return entry;
    }

    private CorpusManifestValidator.Report validate(String jsonl) throws IOException {
        Path manifest = root.resolve("manifest.jsonl");
        Files.writeString(manifest, jsonl, StandardCharsets.UTF_8);
        return validator.validate(root, manifest);
    }

    private static String hash(byte[] data) throws NoSuchAlgorithmException {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
    }
}
