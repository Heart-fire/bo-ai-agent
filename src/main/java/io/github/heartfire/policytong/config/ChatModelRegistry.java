package io.github.heartfire.policytong.config;

import com.alibaba.cloud.ai.dashscope.chat.DashScopeChatOptions;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.deepseek.DeepSeekChatOptions;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** 将前端模型 ID 解析为对应厂商 ChatModel，并生成不影响共享默认值的单次请求 ChatOptions。 */
public final class ChatModelRegistry {
    public record ModelOption(String id, String label, String description) { }
    public record ProviderView(String id, String label, List<ModelOption> models) { }
    public record View(String defaultModel, List<ProviderView> providers) { }
    public record Resolved(String id, ChatModel chatModel, ChatOptions options) { }

    private record Entry(String id, String label, String description, String providerId, String route, ChatModel chatModel) { }

    private final Map<String, Entry> models = new LinkedHashMap<>();
    private final Map<String, String> aliases = new HashMap<>();
    private final String defaultModel;
    private final View view;

    public ChatModelRegistry(ChatModelProperties properties, Map<String, ChatModel> routes) {
        if (properties == null || properties.getProviders() == null || properties.getProviders().isEmpty())
            throw new IllegalStateException("未配置可选聊天模型 policy.chat-models.providers");
        if (routes == null) throw new IllegalStateException("未配置模型路由");
        List<ProviderView> providerViews = new ArrayList<>();
        for (ChatModelProperties.Provider provider : properties.getProviders()) {
            if (provider == null || blank(provider.getId()) || blank(provider.getRoute()))
                throw new IllegalStateException("模型厂商配置缺少 id 或 route");
            ChatModel routeModel = routes.get(provider.getRoute().trim().toLowerCase(Locale.ROOT));
            if (routeModel == null) throw new IllegalStateException("模型路由不存在：" + provider.getRoute());
            if (provider.getModels() == null || provider.getModels().isEmpty())
                throw new IllegalStateException("模型厂商至少配置一个模型：" + provider.getId());
            List<ModelOption> options = new ArrayList<>();
            String firstModelId = null;
            for (ChatModelProperties.Model model : provider.getModels()) {
                if (model == null || blank(model.getId())) throw new IllegalStateException("模型 ID 不能为空");
                String id = model.getId().trim().toLowerCase(Locale.ROOT);
                if (!id.matches("[a-z0-9._-]{1,80}")) throw new IllegalStateException("模型 ID 格式无效：" + id);
                if (models.containsKey(id)) throw new IllegalStateException("模型 ID 重复：" + id);
                String label = blank(model.getLabel()) ? id : model.getLabel().trim();
                String description = model.getDescription() == null ? "" : model.getDescription().trim();
                models.put(id, new Entry(id, label, description, provider.getId(), provider.getRoute().trim().toLowerCase(Locale.ROOT), routeModel));
                if (firstModelId == null) firstModelId = id;
                options.add(new ModelOption(id, label, description));
            }
            // 兼容旧参数：model=dashscope / deepseek 映射到该厂商首个模型。
            aliases.putIfAbsent(provider.getRoute().trim().toLowerCase(Locale.ROOT), firstModelId);
            aliases.putIfAbsent(provider.getId().trim().toLowerCase(Locale.ROOT), firstModelId);
            providerViews.add(new ProviderView(provider.getId(), blank(provider.getLabel()) ? provider.getId() : provider.getLabel(), List.copyOf(options)));
        }
        String configuredDefault = blank(properties.getDefaultModel())
                ? models.keySet().iterator().next()
                : properties.getDefaultModel().trim().toLowerCase(Locale.ROOT);
        if (!models.containsKey(configuredDefault))
            throw new IllegalStateException("默认模型未在模型列表中：" + configuredDefault);
        this.defaultModel = configuredDefault;
        this.view = new View(defaultModel, List.copyOf(providerViews));
    }

    public View view() { return view; }

    public Resolved resolve(String requested) {
        String key = blank(requested) ? defaultModel : requested.trim().toLowerCase(Locale.ROOT);
        String id = aliases.getOrDefault(key, key);
        Entry entry = models.get(id);
        if (entry == null) throw new IllegalArgumentException("所选模型不存在");
        return new Resolved(entry.id(), entry.chatModel(), optionsFor(entry));
    }

    private static ChatOptions optionsFor(Entry entry) {
        ChatOptions defaults = entry.chatModel().getDefaultOptions();
        ChatOptions copy = defaults == null ? null : defaults.copy();
        if (copy instanceof DashScopeChatOptions dashScope) {
            dashScope.setModel(entry.id());
            return dashScope;
        }
        if (copy instanceof DeepSeekChatOptions deepSeek) {
            deepSeek.setModel(entry.id());
            return deepSeek;
        }
        if ("deepseek".equals(entry.route())) {
            var options = new DeepSeekChatOptions();
            options.setModel(entry.id());
            return options;
        }
        var options = new DashScopeChatOptions();
        options.setModel(entry.id());
        return options;
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }
}
