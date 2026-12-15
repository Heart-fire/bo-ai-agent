package com.xinhuo.boaiagent.controller;

import com.xinhuo.boaiagent.app.PolicyApp;
import com.xinhuo.boaiagent.config.ChatModelRegistry;
import com.xinhuo.boaiagent.config.WritingTypeCatalog;
import com.xinhuo.boaiagent.policy.conversation.GuestChatMemory;
import com.xinhuo.boaiagent.policy.conversation.GuestConversationIdentity;
import jakarta.servlet.http.HttpServletRequest;
import com.xinhuo.boaiagent.policy.runtime.SseRunCoordinator;
import com.xinhuo.boaiagent.security.guard.InputGuard;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.io.UrlResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/ai")
public class PolicyController {
    private final PolicyApp policyApp;
    private final SseRunCoordinator runs;
    private final ChatModelRegistry modelRegistry;
    private final WritingTypeCatalog writingTypeCatalog;
    private final InputGuard guard;
    private final GuestChatMemory guestMemory = new GuestChatMemory();

    public PolicyController(PolicyApp policyApp, SseRunCoordinator runs,
                            ChatModelRegistry modelRegistry, WritingTypeCatalog writingTypeCatalog,
                            @Qualifier("inputGuard") ObjectProvider<InputGuard> guard) {
        this.policyApp = policyApp; this.runs = runs;
        this.modelRegistry = modelRegistry; this.writingTypeCatalog = writingTypeCatalog;
        this.guard = guard.getIfAvailable();
    }

    @GetMapping("/models")
    public ChatModelRegistry.View models() { return modelRegistry.view(); }

    @GetMapping("/writing/types")
    public java.util.List<WritingTypeCatalog.TypeView> writingTypes() { return writingTypeCatalog.list(); }

    @GetMapping(value = "/policy_app/chat/sse", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter doChatWithPolicyAppBySse(String message, String chatId, String model, HttpServletRequest request) {
        validateMessage(message);
        var selected = resolveModel(model);
        String conversation = GuestConversationIdentity.scope(request, conversationId(chatId));
        var attributes = Map.of("mode", "qa", "model", selected.id(), "endpoint", "/ai/policy_app/chat/sse");
        var outputChars = new java.util.concurrent.atomic.AtomicLong();
        return runs.open(conversation, Duration.ofMinutes(3), attributes, context -> {
            if (blocked(message, context)) return "REJECTED";
            policyApp.streamAnswer(message, conversation, selected.chatModel(), guestMemory, selected.options())
                    .doOnNext(event -> {
                        context.emit(event.event(), event.data());
                        if (event.event() == null && event.data() != null)
                            outputChars.addAndGet(event.data().toString().length());
                    })
                    .doFinally(signal -> context.attribute("outputChars", String.valueOf(outputChars.get())))
                    .blockLast();
            return "COMPLETED";
        });
    }

    @GetMapping(value = "/research/chat", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter doChatWithResearchAgent(String message, String model, String chatId, HttpServletRequest request) {
        validateMessage(message);
        var selected = resolveModel(model);
        String conversation = GuestConversationIdentity.scope(request, conversationId(chatId));
        var attributes = Map.of("mode", "research", "model", selected.id(), "endpoint", "/ai/research/chat");
        var outputChars = new java.util.concurrent.atomic.AtomicLong();
        return runs.open(conversation, Duration.ofMinutes(3), attributes, context -> {
            if (blocked(message, context)) return "REJECTED";
            policyApp.streamAnalysis(message, conversation, selected.chatModel(), guestMemory, selected.options())
                    .doOnNext(event -> {
                        context.emit(event.event(), event.data());
                        if (event.event() == null && event.data() != null)
                            outputChars.addAndGet(event.data().toString().length());
                    })
                    .doFinally(signal -> context.attribute("outputChars", String.valueOf(outputChars.get())))
                    .blockLast();
            return "COMPLETED";
        });
    }

    @GetMapping(value = "/writing/chat/sse", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter doChatWithWriting(String message, String model, String chatId, String writingType,
                                        HttpServletRequest request) {
        validateMessage(message);
        var selected = resolveModel(model);
        String typeLabel = resolveWritingType(writingType);
        String conversation = GuestConversationIdentity.scope(request, conversationId(chatId));
        var attributes = new java.util.HashMap<String, String>();
        attributes.put("mode", "writing");
        attributes.put("model", selected.id());
        attributes.put("endpoint", "/ai/writing/chat/sse");
        if (typeLabel != null) attributes.put("writingType", writingType == null ? "unknown" : writingType.trim().toLowerCase(Locale.ROOT));
        var outputChars = new java.util.concurrent.atomic.AtomicLong();
        return runs.open(conversation, Duration.ofMinutes(3), attributes, context -> {
            if (blocked(message, context)) return "REJECTED";
            policyApp.streamWriting(message, conversation, selected.chatModel(), guestMemory, selected.options(), typeLabel)
                    .doOnNext(event -> {
                        context.emit(event.event(), event.data());
                        if (event.event() == null && event.data() != null)
                            outputChars.addAndGet(event.data().toString().length());
                    })
                    .doFinally(signal -> context.attribute("outputChars", String.valueOf(outputChars.get())))
                    .blockLast();
            return "COMPLETED";
        });
    }

    private String resolveWritingType(String writingType) {
        if (writingType == null || writingType.isBlank()) return null;
        return writingTypeCatalog.find(writingType)
                .map(WritingTypeCatalog.TypeView::label)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "所选写作类型不存在"));
    }

    private boolean blocked(String message, SseRunCoordinator.RunContext context) {
        context.checkActive();
        if (guard == null) return false;
        var result = guard.check(message);
        context.checkActive();
        if (!result.isBlocked()) return false;
        context.emit(null, cn.hutool.json.JSONUtil.toJsonStr(Map.of("type", "error", "message", result.getMessage())));
        return true;
    }

    private ChatModelRegistry.Resolved resolveModel(String name) {
        try { return modelRegistry.resolve(name); }
        catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }

    private static void validateMessage(String message) {
        if (message == null || message.isBlank() || message.length() > 8_000)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "问题长度需为 1 至 8000 字符");
    }
    private static String conversationId(String id) {
        if (id == null || id.isBlank()) return UUID.randomUUID().toString();
        if (!id.matches("[A-Za-z0-9_:-]{1,128}"))
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "会话编号不符合要求");
        return id;
    }

    @GetMapping("/files/{*filename}")
    public ResponseEntity<org.springframework.core.io.Resource> downloadFile(@PathVariable String filename) {
        try {
            String name = filename.startsWith("/") ? filename.substring(1) : filename;
            Path root = Path.of(System.getProperty("user.dir"), "tmp", "pdf").toRealPath();
            Path candidate = root.resolve(name).normalize();
            if (!candidate.startsWith(root) || !Files.isRegularFile(candidate)) return ResponseEntity.notFound().build();
            Path real = candidate.toRealPath();
            if (!real.startsWith(root)) return ResponseEntity.notFound().build();
            String encoded = URLEncoder.encode(real.getFileName().toString(), StandardCharsets.UTF_8).replace("+", "%20");
            return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF)
                    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"download.pdf\"; filename*=UTF-8''" + encoded)
                    .body(new UrlResource(real.toUri()));
        } catch (IOException | IllegalArgumentException e) { return ResponseEntity.notFound().build(); }
    }
}