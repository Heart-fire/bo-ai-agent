package io.github.heartfire.policytong.agent;

import cn.hutool.json.JSONUtil;
import io.github.heartfire.policytong.agent.model.AgentState;
import io.github.heartfire.policytong.agent.model.SseClosedException;
import lombok.Data;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/** 执行状态与业务结果分开记录。 */
@Data
public abstract class BaseAgent {
    private String name;
    private String systemPrompt;
    private String nextStepPrompt;
    private volatile AgentState state = AgentState.IDLE;
    private int currentStep;
    private int maxSteps = 8;
    private ChatClient chatClient;
    private List<Message> messageList = new ArrayList<>();
    private final AtomicBoolean cancellation = new AtomicBoolean();
    private final AtomicBoolean cleaned = new AtomicBoolean();
    private static final ThreadPoolExecutor LEGACY_EXECUTOR = new ThreadPoolExecutor(2, 2, 0, TimeUnit.SECONDS,
            new SynchronousQueue<>(), task -> { var thread = new Thread(task, "legacy-agent"); thread.setDaemon(true); return thread; });

    private synchronized void begin(String prompt) {
        if (state != AgentState.IDLE || prompt == null || prompt.isBlank()) throw new IllegalStateException("代理状态不可运行，或问题为空");
        checkActive();
        state = AgentState.RUNNING;
        messageList.add(new UserMessage(prompt));
    }

    public void cancel() { cancellation.set(true); }
    protected void checkActive() {
        if (cancellation.get() || Thread.currentThread().isInterrupted()) throw new CancellationException("代理已取消");
    }

    public String run(String prompt) {
        begin(prompt);
        List<String> results = new ArrayList<>();
        try {
            while (state == AgentState.RUNNING && currentStep < maxSteps) {
                checkActive(); currentStep++; results.add(step());
            }
            if (state == AgentState.RUNNING) state = AgentState.STEP_LIMIT;
            return String.join("\n", results);
        } catch (CancellationException e) { state = AgentState.CANCELLED; return "任务已取消"; }
        catch (RuntimeException e) { state = AgentState.ERROR; throw e; }
        finally { safeCleanup(); }
    }

    /** 在受控线程中执行，不重复创建异步任务。 */
    public AgentState runOnEmitter(String prompt, SseEmitter emitter) {
        begin(prompt);
        List<String> results = new ArrayList<>();
        try {
            while (state == AgentState.RUNNING && currentStep < maxSteps) {
                checkActive(); currentStep++; results.add(stepStream(emitter));
            }
            checkActive();
            if (state == AgentState.RUNNING) {
                state = AgentState.STEP_LIMIT;
                sendSse(emitter, JSONUtil.toJsonStr(Map.of("type", "error", "code", "STEP_LIMIT",
                        "message", "达到本次研究步骤上限，结果可能不完整，请缩小问题范围后继续。")));
            }
            if (state == AgentState.FINISHED) {
                sendSse(emitter, generateSummary(results));
                checkActive();
                streamSummary(emitter, results);
            }
            return state;
        } catch (CancellationException | SseClosedException e) {
            state = AgentState.CANCELLED;
            return state;
        } catch (RuntimeException e) {
            state = AgentState.ERROR;
            throw e;
        } finally { safeCleanup(); }
    }

    /** 兼容本地调用；网页请求走统一运行入口。 */
    public SseEmitter runStream(String prompt) {
        var emitter = new SseEmitter(300_000L);
        emitter.onTimeout(this::cancel);
        emitter.onError(error -> cancel());
        emitter.onCompletion(this::cancel);
        try {
            LEGACY_EXECUTOR.execute(() -> {
                try { runOnEmitter(prompt, emitter); emitter.send("[DONE]"); emitter.complete(); }
                catch (Exception e) { emitter.completeWithError(e); }
            });
        } catch (java.util.concurrent.RejectedExecutionException e) { emitter.completeWithError(e); }
        return emitter;
    }

    private void safeCleanup() { if (cleaned.compareAndSet(false, true)) cleanup(); }
    public abstract String step();
    public String stepStream(SseEmitter emitter) { return step(); }
    protected void sendSse(SseEmitter emitter, Object data) {
        checkActive();
        try { emitter.send(data); }
        catch (IllegalStateException | IOException e) { cancel(); throw new SseClosedException(e); }
    }
    protected String generateSummary(List<String> results) {
        return JSONUtil.toJsonStr(Map.of("type", "summary", "conclusion", "本次执行结束，共 " + results.size() + " 步。"));
    }
    protected void streamSummary(SseEmitter emitter, List<String> results) { }
    protected void cleanup() { }
}