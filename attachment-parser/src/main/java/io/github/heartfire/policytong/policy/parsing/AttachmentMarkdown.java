package io.github.heartfire.policytong.policy.parsing;

/** 将结构化附件 Block 渲染为完整 Markdown，供人工验收与审计留存。 */
public final class AttachmentMarkdown {
    private AttachmentMarkdown() { }

    public static String render(ParsedAttachment parsed) {
        if (parsed == null) {
            throw new IllegalArgumentException("解析结果不能为空");
        }
        StringBuilder out = new StringBuilder();
        out.append("# ").append(parsed.title()).append("\n\n");
        for (HtmlPolicyParser.Block block : parsed.blocks()) {
            out.append(block.text()).append("\n\n");
        }
        return out.toString().stripTrailing() + "\n";
    }
}
