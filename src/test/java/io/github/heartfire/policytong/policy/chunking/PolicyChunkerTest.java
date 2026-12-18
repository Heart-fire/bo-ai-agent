package io.github.heartfire.policytong.policy.chunking;

import io.github.heartfire.policytong.policy.parsing.HtmlPolicyParser;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class PolicyChunkerTest {
    private static HtmlPolicyParser.Block block(String kind, String text) {
        return new HtmlPolicyParser.Block("b?", kind, text, "loc");
    }

    @Test
    void headingStrategyAddsBreadcrumbContextWithoutPuttingItInContent() {
        List<HtmlPolicyParser.Block> raw = List.of(
                block("HEADING", "第一章 总则"),
                block("PARAGRAPH", "第一条 为促进就业，制定本办法。".repeat(1)),
                block("HEADING", "第二章 补贴标准"),
                block("PARAGRAPH", "第七条 补贴标准按缴费基数的一定比例确定，具体金额由区人社部门核定。".repeat(2))
        );
        PolicyChunker.Result r = PolicyChunker.chunk(raw, PolicyChunker.Config.defaults());
        assertEquals("heading", r.strategy());
        assertTrue(r.validated());
        assertTrue(r.blocks().size() >= 2);
        assertTrue(r.blocks().stream().anyMatch(b -> b.context().contains("第一章 总则")));
        assertTrue(r.blocks().stream().anyMatch(b -> b.context().contains("第二章 补贴标准")));
        assertTrue(r.blocks().stream().noneMatch(b -> b.text().contains("第一章 总则")));
    }

    @Test
    void tableIsSplitByRowsKeepingHeaderAndRespectingSize() {
        StringBuilder table = new StringBuilder("| 序号 | 事项 | 标准 |\n| --- | --- | --- |\n");
        for (int i = 1; i <= 80; i++) {
            table.append("| ").append(i).append(" | 补贴事项").append(i).append(" | 按标准发放 |\n");
        }
        PolicyChunker.Result r = PolicyChunker.chunk(List.of(block("TABLE", table.toString())), PolicyChunker.Config.defaults());
        assertTrue(r.blocks().size() > 1);
        for (HtmlPolicyParser.Block b : r.blocks()) {
            assertEquals("TABLE", b.kind());
            assertTrue(b.text().startsWith("| 序号 | 事项 | 标准 |\n| --- | --- | --- |"), "每块都应保留表头");
            assertTrue(b.text().length() <= 1600, "表格块不应超过 2x 目标大小");
        }
    }

    @Test
    void longParagraphIsSplitRecursivelyWithOverlap() {
        String longText = "本市户籍灵活就业人员按照规定缴纳社会保险费的，可以申请社会保险补贴。".repeat(80);
        PolicyChunker.Result r = PolicyChunker.chunk(List.of(block("PARAGRAPH", longText)), PolicyChunker.Config.defaults());
        assertTrue(r.blocks().size() > 1);
        for (HtmlPolicyParser.Block b : r.blocks()) {
            assertTrue(b.text().length() <= 1600, "单块不应超过 2x 目标大小");
        }
    }

    @Test
    void tokenLimitConvertsToCharacterBudget() {
        String text = "北京市灵活就业社会保险补贴按缴费基数计算。".repeat(60);
        PolicyChunker.Config cfg = new PolicyChunker.Config(800, 100, 100, "auto", List.of("\n\n", "\n", "。"));
        PolicyChunker.Result r = PolicyChunker.chunk(List.of(block("PARAGRAPH", text)), cfg);
        assertEquals(153, PolicyChunker.tokenBudgetChars(cfg, text));
        assertTrue(r.blocks().size() > 1);
        for (HtmlPolicyParser.Block b : r.blocks()) {
            assertTrue(b.text().length() <= 2 * 153, "应按 token 预算（153 字符）拆分");
        }
    }
}
