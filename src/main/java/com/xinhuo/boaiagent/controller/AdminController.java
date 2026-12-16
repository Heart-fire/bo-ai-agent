package com.xinhuo.boaiagent.controller;

import com.xinhuo.boaiagent.policy.admin.AdminService;
import com.xinhuo.boaiagent.policy.auth.AuthFailure;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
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

    public AdminController(AdminService adminService) { this.adminService = adminService; }

    @GetMapping("/overview")
    public Map<String, Object> overview() { return adminService.overview(); }

    @GetMapping("/dashboard")
    public Map<String, Object> dashboard(@RequestParam(defaultValue = "7") int days) {
        return adminService.dashboard(days);
    }

    @GetMapping("/documents/{versionId}/chunks")
    public Map<String, Object> documentChunks(@org.springframework.web.bind.annotation.PathVariable String versionId) {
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
