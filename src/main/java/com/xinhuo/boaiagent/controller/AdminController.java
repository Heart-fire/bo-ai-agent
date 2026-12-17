package com.xinhuo.boaiagent.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.xinhuo.boaiagent.policy.admin.AdminService;
import com.xinhuo.boaiagent.policy.admin.CollectorAdminClient;
import com.xinhuo.boaiagent.policy.auth.AuthFailure;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;

@RestController
@RequestMapping("/ai/admin")
public class AdminController {
    private final AdminService adminService;

    private final CollectorAdminClient collector;

    public AdminController(AdminService adminService, CollectorAdminClient collector) {
        this.adminService = adminService;
        this.collector = collector;
    }

    @GetMapping("/overview")
    public Map<String, Object> overview() { return adminService.overview(); }

    @GetMapping("/dashboard")
    public Map<String, Object> dashboard(@RequestParam(defaultValue = "7") int days) {
        return adminService.dashboard(days);
    }

    @GetMapping("/sources")
    public JsonNode sources() { return collector.sites(); }

    @GetMapping("/sources/{siteCode}/batches")
    public JsonNode sourceBatches(@PathVariable("siteCode") String siteCode,
                                  @RequestParam(defaultValue = "15") int limit,
                                  @RequestParam(defaultValue = "0") int offset) {
        return collector.batches(siteCode, limit, offset);
    }

    @GetMapping("/sources/{siteCode}/batches/{id}")
    public JsonNode sourceBatch(@PathVariable("siteCode") String siteCode, @PathVariable("id") long id) {
        return collector.batch(siteCode, id);
    }

    @GetMapping("/sources/{siteCode}/overview")
    public JsonNode sourceOverview(@PathVariable("siteCode") String siteCode,
                                   @RequestParam(defaultValue = "20") int policyLimit,
                                   @RequestParam(defaultValue = "0") int policyOffset) {
        return collector.overview(siteCode, policyLimit, policyOffset);
    }

    @PostMapping("/runs")
    public JsonNode startRun(@RequestBody JsonNode request) {
        return collector.startRun(request);
    }

    @PostMapping("/runs/{id}/stop")
    public JsonNode stopRun(@PathVariable("id") long id) {
        return collector.stopRun(id);
    }

    @PostMapping("/runs/{id}/resume")
    public JsonNode resumeRun(@PathVariable("id") long id) {
        return collector.resumeRun(id);
    }

    @GetMapping("/guides")
    public JsonNode guides(@RequestParam("site") String siteCode,
                           @RequestParam(required = false) Long runId,
                           @RequestParam(defaultValue = "20") int limit,
                           @RequestParam(defaultValue = "0") int offset) {
        return collector.guides(siteCode, runId, limit, offset);
    }

    @GetMapping("/guides/{id}")
    public JsonNode guide(@PathVariable("id") long id) {
        return collector.guide(id);
    }

    @GetMapping("/errors")
    public JsonNode errors(@RequestParam("runId") long runId,
                           @RequestParam(defaultValue = "50") int limit,
                           @RequestParam(defaultValue = "0") int offset) {
        return collector.errors(runId, limit, offset);
    }

    @GetMapping("/schedule")
    public JsonNode schedule() {
        return collector.schedule();
    }

    @PutMapping("/schedule")
    public JsonNode updateSchedule(@RequestBody JsonNode request) {
        return collector.updateSchedule(request);
    }

    @PostMapping("/sources/{siteCode}/batches/{id}/vector-trigger")
    public JsonNode triggerVector(@PathVariable("siteCode") String siteCode, @PathVariable("id") long id) {
        return collector.triggerVector(siteCode, id);
    }

    @GetMapping("/documents")
    public Map<String, Object> documents() {
        return Map.of("documents", adminService.documents());
    }

    @GetMapping("/documents/{versionId}/chunks")
    public Map<String, Object> documentChunks(@PathVariable("versionId") String versionId) {
        return adminService.documentChunks(versionId);
    }

    @GetMapping("/users")
    public Map<String, Object> users() {
        return Map.of("users", adminService.users());
    }

    @GetMapping("/auth-events")
    public Map<String, Object> authEvents(@RequestParam(defaultValue = "100") int limit) {
        return Map.of("events", adminService.authEvents(limit));
    }

    @GetMapping("/runs")
    public Map<String, Object> runs() { return adminService.runs(); }

    @GetMapping("/policy-updates")
    public Map<String, Object> policyUpdates() { return adminService.policyUpdates(); }

    @GetMapping("/objects")
    public ResponseEntity<byte[]> object(@RequestParam String key,
                                         @RequestParam(defaultValue = "false") boolean download) {
        var read = adminService.readObject(key, download);
        String encoded = URLEncoder.encode(read.filename(), StandardCharsets.UTF_8).replace("+", "%20");
        String disposition = (read.inline() ? "inline" : "attachment") + "; filename=\"download\"; filename*=UTF-8''" + encoded;
        MediaType type;
        try { type = MediaType.parseMediaType(read.contentType()); }
        catch (RuntimeException e) { type = MediaType.APPLICATION_OCTET_STREAM; }
        return ResponseEntity.ok().contentType(type).cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition)
                .header("X-Content-Type-Options", "nosniff")
                .body(read.bytes());
    }

    @ModelAttribute
    public void noCache(jakarta.servlet.http.HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-store");
    }

    @ExceptionHandler(AuthFailure.class)
    ResponseEntity<?> failure(AuthFailure failure) {
        return ResponseEntity.status(failure.status()).cacheControl(CacheControl.noStore())
                .body(Map.of("code", failure.code(), "message", failure.getMessage()));
    }
}
