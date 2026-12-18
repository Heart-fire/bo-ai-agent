package io.github.heartfire.policytong.controller;

import io.github.heartfire.policytong.policy.preparation.*;
import io.github.heartfire.policytong.policy.runtime.SseRunCoordinator;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/ai/preparation")
public class PreparationController {
    private final PreparationRepository repository;
    private final PreparationService service;
    private final PreparationIdentity identity;
    private final SseRunCoordinator runs;
    private final ChatModel defaultModel;
    private final Map<String, ChatModel> models;

    public PreparationController(PreparationRepository repository, PreparationService service, PreparationIdentity identity,
                                 SseRunCoordinator runs, @Qualifier("dashScopeChatModel") ChatModel defaultModel,
                                 @Qualifier("modelRoute") Map<String, ChatModel> models) {
        this.repository = repository; this.service = service; this.identity = identity;
        this.runs = runs; this.defaultModel = defaultModel; this.models = models;
    }

    @GetMapping("/workspace")
    public Map<String, String> workspace(HttpServletRequest request, HttpServletResponse response) {
        identity.bootstrap(request, response);
        response.setHeader("Cache-Control", "no-store");
        return Map.of("mode", "BROWSER_WORKSPACE", "message", "此浏览器保存个人准备任务；清除凭证后无法找回，尚不支持账号同步。");
    }

    @PostMapping(value = "/drafts/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter generate(@RequestBody PreparationModels.Generate command,
                               HttpServletRequest request, HttpServletResponse response) {
        identity.requireWrite(request);
        String owner = identity.require(request);
        if (command == null || command.input() == null) throw new IllegalArgumentException("请填写办理事项和申请人情况");
        var input = command.input();
        String model = command.model();
        ChatModel selected = model == null || model.isBlank() ? defaultModel : models.get(model.toLowerCase(Locale.ROOT));
        if (selected == null) throw new IllegalArgumentException("所选模型不存在");
        response.setHeader("Cache-Control", "no-store");
        return runs.open("preparation:" + owner, Duration.ofMinutes(3), context -> {
            context.emit("phase", Map.of("message", "正在查证依据并整理准备清单"));
            try {
                var draft = service.generate(owner, input, selected, context::checkActive);
                context.checkActive(); context.emit("draft", draft);
                return draft.state();
            } catch (PreparationFailure e) {
                context.emit("preparation_error", Map.of("code", e.code(), "message", e.getMessage()));
                return "REJECTED";
            } catch (RuntimeException e) { throw e; }
            catch (Exception e) { throw new IllegalStateException("清单生成失败", e); }
        });
    }

    @GetMapping("/drafts/{id}")
    public PreparationRepository.Draft draft(@PathVariable UUID id, HttpServletRequest request) throws Exception {
        return repository.findDraft(identity.require(request), id);
    }

    @PostMapping("/drafts/{id}/confirm")
    public PreparationRepository.Task confirm(@PathVariable UUID id, @RequestBody PreparationModels.Confirm command,
                                               HttpServletRequest request) throws Exception {
        identity.requireWrite(request);
        return repository.confirm(identity.require(request), id, command);
    }

    @GetMapping("/tasks")
    public List<PreparationRepository.Task> tasks(HttpServletRequest request) throws Exception { return repository.listTasks(identity.require(request)); }

    @GetMapping("/tasks/{id}")
    public PreparationRepository.Task task(@PathVariable UUID id, HttpServletRequest request) throws Exception {
        return repository.findTask(identity.require(request), id);
    }

    @PatchMapping("/tasks/{id}/progress")
    public PreparationRepository.Task progress(@PathVariable UUID id, @RequestBody PreparationModels.Progress command,
                                                HttpServletRequest request) throws Exception {
        identity.requireWrite(request);
        return repository.progress(identity.require(request), id, command);
    }

    @ModelAttribute
    public void noCache(HttpServletResponse response) { response.setHeader("Cache-Control", "no-store"); }

    @ExceptionHandler(PreparationFailure.class)
    ResponseEntity<?> failure(PreparationFailure failure) {
        return ResponseEntity.status(failure.status()).cacheControl(CacheControl.noStore())
                .body(Map.of("code", failure.code(), "message", failure.getMessage()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<?> invalid(IllegalArgumentException exception) {
        return ResponseEntity.badRequest().body(Map.of("code", "INVALID_REQUEST", "message", exception.getMessage()));
    }
}
