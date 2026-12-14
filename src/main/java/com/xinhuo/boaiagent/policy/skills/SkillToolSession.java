package com.xinhuo.boaiagent.policy.skills;

import org.springframework.ai.support.ToolCallbacks;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.annotation.Tool;

import java.util.Set;
import java.util.stream.Stream;

/** 流程按请求加载，只解锁服务端允许的工具。 */
public final class SkillToolSession {
    private static final Set<String> RESEARCH_TOOLS = Set.of("webSearchAdvanced", "readOfficialPage", "generatePDF", "doTerminate");
    private final PolicySkillCatalog catalog;
    private final ToolCallback[] supplied;
    private final ToolCallback[] loader;
    private boolean researchLoaded;

    public SkillToolSession(PolicySkillCatalog catalog, ToolCallback[] supplied) {
        this.catalog = catalog;
        this.supplied = supplied.clone();
        this.loader = ToolCallbacks.from(this);
    }
    @Tool(description = "按名称加载业务流程，并解锁所需工具。")
    public String loadSkill(String name) {
        String manual = catalog.load(name);
        researchLoaded = true;
        return manual;
    }
    public String metadata() { return catalog.metadata(); }
    public ToolCallback[] activeTools() {
        if (!researchLoaded) return loader.clone();
        return Stream.concat(Stream.of(loader), Stream.of(supplied)
                .filter(tool -> RESEARCH_TOOLS.contains(tool.getToolDefinition().name()))).toArray(ToolCallback[]::new);
    }
}
