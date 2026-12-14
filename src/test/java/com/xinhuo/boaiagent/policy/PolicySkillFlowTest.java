package com.xinhuo.boaiagent.policy;

import com.xinhuo.boaiagent.agent.ResearchAgent;
import com.xinhuo.boaiagent.agent.model.AgentState;
import com.xinhuo.boaiagent.policy.skills.PolicySkillCatalog;
import com.xinhuo.boaiagent.policy.skills.SkillToolSession;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class PolicySkillFlowTest {
    @Test void researchPreservesProviderEndpointOptionsWithoutMutatingModelDefaults() {
        var defaults = new com.alibaba.cloud.ai.dashscope.chat.DashScopeChatOptions();
        defaults.setModel("synthetic-multimodal-model");
        defaults.setMultiModel(true);
        ChatModel model = new ChatModel() {
            @Override public org.springframework.ai.chat.prompt.ChatOptions getDefaultOptions() { return defaults; }
            @Override public ChatResponse call(Prompt prompt) {
                var options = (com.alibaba.cloud.ai.dashscope.chat.DashScopeChatOptions) prompt.getOptions();
                assertTrue(options.getMultiModel());
                assertEquals("synthetic-multimodal-model", options.getModel());
                assertFalse(options.getInternalToolExecutionEnabled());
                assertEquals(List.of("loadSkill"), names(options.getToolCallbacks().toArray(ToolCallback[]::new)));
                return new ChatResponse(List.of(new Generation(new AssistantMessage("请补充办理事项。"))));
            }
        };
        var before = defaults.copy();
        assertEquals(AgentState.FINISHED, new ResearchAgent(new ToolCallback[0], model).runOnEmitter("研究政策", new SseEmitter()));
        assertEquals(((ToolCallingChatOptions) before).getInternalToolExecutionEnabled(), defaults.getInternalToolExecutionEnabled());
        assertEquals(((ToolCallingChatOptions) before).getToolCallbacks(), defaults.getToolCallbacks());
    }

    public static class FakeExecution {
        int reads;
        @Tool(description = "读取本地测试样本，不访问真实网页")
        public String readOfficialPage(String url) { reads++; return "fixture evidence from " + url; }
        @Tool(description = "测试专用工具，政策流程不可解锁")
        public String runTerminal(String command) { throw new AssertionError("Must not execute"); }
        @Tool(description = "结束测试流程")
        public String doTerminate() { return "任务结束"; }
    }

    @Test void skillLoadsProgressivelyAndOnlyUnlocksToolsInTheSuppliedServerScope() {
        var execution = new FakeExecution();
        var session = new SkillToolSession(new PolicySkillCatalog(), ToolCallbacks.from(execution));
        assertEquals(List.of("loadSkill"), names(session.activeTools()));
        assertThrows(IllegalArgumentException.class, () -> session.loadSkill("../secret"));
        String manual = session.loadSkill("beijing-policy-research");
        assertTrue(manual.contains("SKILL") || manual.contains("北京政策查证"));
        assertTrue(names(session.activeTools()).contains("readOfficialPage"));
        assertFalse(names(session.activeTools()).contains("runTerminal"));
        assertEquals(List.of("loadSkill"), names(new SkillToolSession(new PolicySkillCatalog(), ToolCallbacks.from(execution)).activeTools()));
    }

    @Test void researchActuallyLoadsTheSkillExecutesAnUnlockedToolAndReturnsTheFinalAnswer() {
        var execution = new FakeExecution();
        AtomicInteger iteration = new AtomicInteger();
        ChatModel model = new ChatModel() {
            @Override public ChatResponse call(Prompt prompt) {
                int step = iteration.incrementAndGet();
                var options = (ToolCallingChatOptions) prompt.getOptions();
                if (step == 1) {
                    assertEquals(List.of("loadSkill"), options.getToolCallbacks().stream().map(t -> t.getToolDefinition().name()).toList());
                    return response(AssistantMessage.builder().content("").toolCalls(List.of(new AssistantMessage.ToolCall(
                            "call-1", "function", "loadSkill", "{\"name\":\"beijing-policy-research\"}"))).build());
                }
                if (step == 2) {
                    assertTrue(options.getToolCallbacks().stream().anyMatch(t -> t.getToolDefinition().name().equals("readOfficialPage")));
                    assertTrue(prompt.getInstructions().stream().filter(m -> m instanceof ToolResponseMessage)
                            .map(m -> (ToolResponseMessage)m).flatMap(m -> m.getResponses().stream())
                            .anyMatch(r -> r.name().equals("loadSkill") && r.responseData().contains("北京政策查证")));
                    return response(AssistantMessage.builder().content("").toolCalls(List.of(new AssistantMessage.ToolCall(
                            "call-2", "function", "readOfficialPage", "{\"url\":\"https://example.gov.cn/policy\"}"))).build());
                }
                return response(new AssistantMessage("已核对样本依据，仍需确认申请人类型。"));
            }
        };
        var agent = new ResearchAgent(ToolCallbacks.from(execution), model);
        assertEquals(AgentState.FINISHED, agent.runOnEmitter("核对政策", new SseEmitter()));
        assertEquals(3, agent.getCurrentStep());
        assertEquals(1, execution.reads);
        assertEquals("已核对样本依据，仍需确认申请人类型。", agent.getFinalAnswer());
        assertFalse(agent.getMessageList().stream().anyMatch(m -> m.getText().contains("【当前进度】")));
    }

    @Test void modelCannotInvokeAnExecutionToolBeforeLoadingTheSkill() {
        ChatModel model = prompt -> response(AssistantMessage.builder().content("").toolCalls(List.of(
                new AssistantMessage.ToolCall("call-1", "function", "readOfficialPage", "{\"url\":\"https://example.gov.cn/\"}"))).build());
        var execution = new FakeExecution();
        var agent = new ResearchAgent(ToolCallbacks.from(execution), model);
        assertThrows(IllegalStateException.class, () -> agent.runOnEmitter("查证", new SseEmitter()));
        assertEquals(0, execution.reads);
        assertEquals(AgentState.ERROR, agent.getState());
    }

    @Test void terminationSummaryRetainsOriginalQuestionAndToolEvidence() {
        var iteration = new AtomicInteger();
        ChatModel model = prompt -> {
            int step = iteration.incrementAndGet();
            String tool = step == 1 ? "loadSkill" : step == 2 ? "readOfficialPage" : "doTerminate";
            if (step <= 3) return response(AssistantMessage.builder().content("").toolCalls(List.of(
                    new AssistantMessage.ToolCall("call-" + step, "function", tool,
                            step == 1 ? "{\"name\":\"beijing-policy-research\"}" : step == 2
                                    ? "{\"url\":\"https://example.gov.cn/policy\"}" : "{}"))).build());
            assertTrue(prompt.getInstructions().stream().anyMatch(message -> message.getText().contains("查询文号")));
            assertTrue(prompt.getInstructions().stream().filter(message -> message instanceof ToolResponseMessage)
                    .map(message -> (ToolResponseMessage) message).flatMap(message -> message.getResponses().stream())
                    .anyMatch(result -> result.responseData().contains("fixture evidence")));
            return response(new AssistantMessage("合成测试文号，不是真实政策。"));
        };
        var agent = new ResearchAgent(ToolCallbacks.from(new FakeExecution()), model);
        assertEquals(AgentState.FINISHED, agent.runOnEmitter("查询文号", new SseEmitter()));
        assertEquals("合成测试文号，不是真实政策。", agent.getFinalAnswer());
        assertEquals(4, iteration.get());
    }

    @Test void officialReaderJsonKeepsTextAndSourceLinkInDisplayCard() {
        var cards = com.xinhuo.boaiagent.agent.model.SearchResultParser.parseToCards(
                "{\"title\":\"合成通知\",\"text\":\"合成文号\",\"url\":\"https://example.gov.cn/policy\"}");
        assertEquals("合成文号", cards.getFirst().getDescription());
        assertEquals("https://example.gov.cn/policy", cards.getFirst().getLinks().getFirst().getUrl());
    }

    @Test void failedFinalSummaryMarksResearchAsError() {
        var iteration = new AtomicInteger();
        ChatModel model = prompt -> switch (iteration.incrementAndGet()) {
            case 1 -> response(AssistantMessage.builder().content("").toolCalls(List.of(new AssistantMessage.ToolCall(
                    "load", "function", "loadSkill", "{\"name\":\"beijing-policy-research\"}"))).build());
            case 2 -> response(AssistantMessage.builder().content("").toolCalls(List.of(new AssistantMessage.ToolCall(
                    "stop", "function", "doTerminate", "{}"))).build());
            default -> throw new IllegalStateException("模拟总结服务故障");
        };
        var agent = new ResearchAgent(ToolCallbacks.from(new FakeExecution()), model);
        assertThrows(IllegalStateException.class, () -> agent.runOnEmitter("查询文号", new SseEmitter()));
        assertEquals(AgentState.ERROR, agent.getState());
    }

    private static List<String> names(ToolCallback[] tools) {
        return java.util.Arrays.stream(tools).map(t -> t.getToolDefinition().name()).sorted().toList();
    }
    private static ChatResponse response(AssistantMessage message) { return new ChatResponse(List.of(new Generation(message))); }
}
