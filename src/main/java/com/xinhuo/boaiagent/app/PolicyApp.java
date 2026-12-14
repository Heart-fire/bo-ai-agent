package com.xinhuo.boaiagent.app;

import com.xinhuo.boaiagent.policy.retrieval.PolicyEvidenceService;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.MessageChatMemoryAdvisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;

/** 检索依据与用户原始问题分开处理。 */
@Component
public class PolicyApp {
    private final ChatModel defaultModel;
    private final ChatMemory chatMemory;
    private final PolicyEvidenceService evidenceService;

    private static final String SYSTEM_PROMPT = loadAnswerSkill();

    private static String loadAnswerSkill() {
        try (var input = PolicyApp.class.getResourceAsStream("/skills/beijing-policy-answer/SKILL.md")) {
            if (input == null) throw new IllegalStateException("未找到政策问答流程");
            return new String(input.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException e) { throw new IllegalStateException("无法读取政策问答流程", e); }
    }

    public record StreamEvent(String event, Object data) { }

    public PolicyApp(@Qualifier("dashScopeChatModel") ChatModel defaultModel,
                     ChatMemory chatMemory, PolicyEvidenceService evidenceService) {
        this.defaultModel = defaultModel;
        this.chatMemory = chatMemory;
        this.evidenceService = evidenceService;
    }

    public Flux<StreamEvent> streamAnswer(String question, String conversationId, ChatModel model) {
        return streamAnswer(question, conversationId, model, chatMemory);
    }

    public Flux<StreamEvent> streamAnswer(String question, String conversationId, ChatModel model, ChatMemory memory) {
        // 重写与检索在工作线程执行。
        return Flux.defer(() -> {
            var history = memory.get(conversationId).stream()
                    .filter(message -> message instanceof org.springframework.ai.chat.messages.UserMessage)
                    .map(org.springframework.ai.chat.messages.Message::getText).toList();
            String retrievalInput = question;
            if (!history.isEmpty()) {
                String previous = String.join("\n", history.subList(Math.max(0, history.size() - 3), history.size()));
                previous = previous.substring(Math.max(0, previous.length() - 4000));
                retrievalInput = "本轮问题：" + question + "\n此前用户补充（仅用于理解本轮问题）：\n" + previous;
            }
            var bundle = evidenceService.retrieve(retrievalInput);
            var sources = bundle.evidence().stream().map(item -> {
                var source = new java.util.LinkedHashMap<String, Object>();
                source.put("id", item.id()); source.put("documentId", item.documentId());
                source.put("title", item.title()); source.put("url", item.sourceUrl());
                source.put("location", item.location());
                source.put("text", item.text());
                source.put("chunkId", item.chunkId()); source.put("versionId", item.versionId());
                source.put("captureId", item.captureId()); source.put("rawSha256", item.rawSha256());
                source.put("publishedAt", item.publishedAt());
                return source;
            }).toList();
            Flux<StreamEvent> sourceEvent = Flux.just(new StreamEvent("sources", sources));
            if (bundle.evidence().isEmpty()) {
                return sourceEvent.concatWithValues(new StreamEvent(null,
                        "当前资料未找到足够依据，暂不能给出确定的政策条件或材料清单。请补充具体事项、地区和办理时间，或核对官方办事指南。"));
            }
            ChatClient client = ChatClient.builder(model)
                    .defaultSystem(SYSTEM_PROMPT)
                    .defaultAdvisors(MessageChatMemoryAdvisor.builder(memory).build())
                    .build();
            return sourceEvent.concatWith(client.prompt()
                    .system(SYSTEM_PROMPT + "\n本次请求日期（北京时间）："
                            + java.time.LocalDate.now(java.time.ZoneId.of("Asia/Shanghai")) + "\n\n本次证据：\n" + bundle.context())
                    .user(question)
                    .advisors(spec -> spec.param(ChatMemory.CONVERSATION_ID, conversationId))
                    .stream().content().map(chunk -> new StreamEvent(null, chunk)));
        });
    }

    public Flux<String> doChatByStream(String question, String conversationId, ChatModel model) {
        return streamAnswer(question, conversationId, model)
                .filter(event -> event.event() == null).map(event -> event.data().toString());
    }

    public String doChatWithRag(String question, String conversationId) {
        return doChatByStream(question, conversationId, defaultModel).reduce("", String::concat).block();
    }
}
