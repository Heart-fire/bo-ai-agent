package io.github.heartfire.policytong.controller;

import io.github.heartfire.policytong.policy.document.PolicyDocumentPreviewService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;

/** 引用原文预览（只读、公开）：供问答页在原文中定位并高亮被引用的段落。 */
@RestController
@RequestMapping("/ai/documents")
public class PolicyDocumentController {
    private final PolicyDocumentPreviewService previewService;

    public PolicyDocumentController(PolicyDocumentPreviewService previewService) {
        this.previewService = previewService;
    }

    @GetMapping("/{versionId}/preview")
    public Map<String, Object> preview(@PathVariable String versionId) {
        Map<String, Object> preview;
        try {
            preview = previewService.preview(versionId);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "原文标识无效");
        }
        if (preview == null) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "未找到对应原文");
        return preview;
    }
}
