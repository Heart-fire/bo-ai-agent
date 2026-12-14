package com.xinhuo.boaiagent.policy.skills;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/** 只加载内置流程，不把模型输入当文件路径。 */
public final class PolicySkillCatalog {
    public static final String RESEARCH = "beijing-policy-research";
    private final String content;
    private final String description;

    public PolicySkillCatalog() {
        try (var input = getClass().getResourceAsStream("/skills/" + RESEARCH + "/SKILL.md")) {
            if (input == null) throw new IllegalStateException("未找到内置政策流程");
            content = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            var matcher = Pattern.compile("(?m)^description: (.+)$").matcher(content);
            if (!matcher.find() || !content.startsWith("---") || !content.contains("name: " + RESEARCH))
                throw new IllegalStateException("内置政策流程的名称或说明无效");
            description = matcher.group(1);
        } catch (IOException e) { throw new IllegalStateException("无法读取内置政策流程", e); }
    }
    public String metadata() { return RESEARCH + ": " + description; }
    public String load(String name) {
        if (!RESEARCH.equals(name)) throw new IllegalArgumentException("未找到指定流程");
        return content;
    }
}
