package io.github.heartfire.policytong.crawler.web;

import io.github.heartfire.policytong.crawler.service.CollectorAdminService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/** 抓取管理只读/触发 API；与页面共用，独立端口 8124，默认无登录鉴权（本地管理使用）。 */
@RestController
@RequestMapping("/api/collector")
public class CollectorController {
    private final CollectorAdminService admin;

    public CollectorController(CollectorAdminService admin) {
        this.admin = admin;
    }

    @GetMapping("/sites")
    public List<Map<String, Object>> sites() {
        return admin.listSites();
    }

    @PostMapping("/sites")
    public Map<String, Object> createSite(@RequestBody Map<String, Object> body) {
        return admin.createSite(body);
    }

    @PutMapping("/sites/{siteCode}")
    public Map<String, Object> updateSite(@PathVariable("siteCode") String siteCode,
                                          @RequestBody Map<String, Object> body) {
        return admin.updateSite(siteCode, body);
    }

    @GetMapping("/sites/{siteCode}/batches")
    public Map<String, Object> siteBatches(@PathVariable("siteCode") String siteCode,
                                          @RequestParam(defaultValue = "15") int limit,
                                          @RequestParam(defaultValue = "0") int offset) {
        return admin.siteBatches(siteCode, limit, offset);
    }

    @GetMapping("/sites/{siteCode}/batches/{id}")
    public Map<String, Object> siteBatch(@PathVariable("siteCode") String siteCode, @PathVariable("id") Long id) {
        return admin.batchDetail(siteCode, id);
    }

    @GetMapping("/sites/{siteCode}/overview")
    public Map<String, Object> siteOverview(@PathVariable("siteCode") String siteCode,
                                            @RequestParam(defaultValue = "20") int policyLimit,
                                            @RequestParam(defaultValue = "0") int policyOffset) {
        return admin.siteOverview(siteCode, policyLimit, policyOffset);
    }

    @GetMapping("/runs")
    public Map<String, Object> runs(@RequestParam(required = false) String site,
                                    @RequestParam(required = false) String status,
                                    @RequestParam(defaultValue = "50") int limit,
                                    @RequestParam(defaultValue = "0") int offset) {
        return Map.of("items", admin.listRuns(site, status, limit, offset));
    }

    @PostMapping("/runs")
    public Map<String, Object> start(@RequestBody CollectorAdminService.StartRequest request) {
        return admin.start(request);
    }

    @GetMapping("/runs/{id}")
    public Map<String, Object> run(@PathVariable("id") Long id) {
        return admin.runDetail(id);
    }

    @GetMapping("/schedule")
    public Map<String, Object> schedule() {
        return admin.scheduleConfig();
    }

    @PutMapping("/schedule")
    public Map<String, Object> updateSchedule(@RequestBody io.github.heartfire.policytong.crawler.service.ScheduleConfigService.UpdateRequest request) {
        return admin.updateSchedule(request);
    }

    @PostMapping("/sites/{siteCode}/batches/{id}/vector-trigger")
    public Map<String, Object> triggerVector(@PathVariable("siteCode") String siteCode,
                                             @PathVariable("id") Long id) {
        return admin.triggerVector(siteCode, id);
    }

    @GetMapping("/runs/{id}/manifest")
    public Map<String, Object> manifest(@PathVariable("id") Long id) {
        return admin.manifest(id);
    }

    @PostMapping("/runs/{id}/stop")
    public Map<String, Object> stop(@PathVariable("id") Long id) {
        return admin.stop(id);
    }

    @PostMapping("/runs/{id}/resume")
    public Map<String, Object> resume(@PathVariable("id") Long id) {
        return admin.resume(id);
    }

    @GetMapping("/guides")
    public Map<String, Object> guides(@RequestParam(required = false) String site,
                                      @RequestParam(required = false) Long runId,
                                      @RequestParam(required = false) String changeType,
                                      @RequestParam(required = false) String keyword,
                                      @RequestParam(defaultValue = "20") int limit,
                                      @RequestParam(defaultValue = "0") int offset) {
        return admin.guidesPage(site, runId, changeType, keyword, limit, offset);
    }

    @GetMapping("/guides/{id}")
    public Map<String, Object> guide(@PathVariable("id") Long id) {
        return admin.guideDetail(id);
    }

    @GetMapping("/errors")
    public Map<String, Object> errors(@RequestParam Long runId,
                                      @RequestParam(required = false) String stage,
                                      @RequestParam(defaultValue = "50") int limit,
                                      @RequestParam(defaultValue = "0") int offset) {
        return Map.of("items", admin.listErrors(runId, stage, limit, offset));
    }

    @GetMapping("/objects")
    public ResponseEntity<byte[]> object(@RequestParam("key") String key,
                                         @RequestParam(defaultValue = "false") boolean download) {
        byte[] bytes = admin.object(key);
        String lower = key.toLowerCase(Locale.ROOT);
        String contentType;
        if (lower.endsWith(".md") || lower.endsWith(".html") || lower.endsWith(".jsonl") || lower.endsWith(".txt")) {
            contentType = "text/plain; charset=utf-8";
        } else if (lower.endsWith(".json")) {
            contentType = "application/json; charset=utf-8";
        } else {
            contentType = "application/octet-stream";
        }
        ResponseEntity.BodyBuilder builder = ResponseEntity.ok().contentType(MediaType.parseMediaType(contentType));
        if (download) {
            String name = key.substring(key.lastIndexOf('/') + 1);
            builder.header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + name.replace("\"", "_") + "\"");
        }
        return builder.body(bytes);
    }
}
