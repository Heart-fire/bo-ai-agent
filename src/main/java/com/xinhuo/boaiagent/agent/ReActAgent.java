package com.xinhuo.boaiagent.agent;

import cn.hutool.json.JSONUtil;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.Map;

@EqualsAndHashCode(callSuper = true)
@Data
public abstract class ReActAgent extends BaseAgent {
    public abstract boolean think();
    public abstract String act();
    protected String getThoughtContent() { return ""; }

    private Map<String, Object> stepMessage() {
        return Map.of("type", "thought", "data", Map.of("step", getCurrentStep(),
                "content", getThoughtContent() == null ? "" : getThoughtContent()));
    }

    @Override
    public String step() {
        boolean shouldAct = think();
        String progress = JSONUtil.toJsonStr(stepMessage());
        if (!shouldAct) return progress;
        checkActive();
        return JSONUtil.toJsonStr(List.of(progress, act()));
    }

    @Override
    public String stepStream(SseEmitter emitter) {
        boolean shouldAct = think();
        String progress = JSONUtil.toJsonStr(stepMessage());
        sendSse(emitter, progress);
        if (!shouldAct) return progress;
        checkActive();
        String action = act();
        sendSse(emitter, action);
        return JSONUtil.toJsonStr(List.of(progress, action));
    }
}