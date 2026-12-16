package com.xinhuo.boaiagent.policy.retrieval;

import com.xinhuo.boaiagent.rag.QueryRewriter;
import org.junit.jupiter.api.Test;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PolicyEvidenceServiceTest {

    private static final LocalDate DAY = LocalDate.of(2026, 12, 16);

    private static PolicyEvidenceService serviceReturning(List<Document> documents) {
        VectorStore store = mock(VectorStore.class);
        QueryRewriter rewriter = mock(QueryRewriter.class);
        when(rewriter.doQueryRewrite(any())).thenReturn("query");
        when(store.similaritySearch(any(SearchRequest.class))).thenReturn(documents);
        return new PolicyEvidenceService(store, rewriter, 5, 0.6);
    }

    private static Document doc(String title, String validity, String implementation) {
        Map<String, Object> metadata = new java.util.HashMap<>();
        metadata.put("title", title);
        metadata.put("validity_status", validity);
        if (implementation != null) metadata.put("implementation_date", implementation);
        return new Document(title + "正文", metadata);
    }

    @Test void currentQuestionRanksEffectiveBeforeUnknownNotYetAndAbolished() {
        var service = serviceReturning(List.of(
                doc("已废止文件", "INVALID", "2020-01-01"),
                doc("尚未施行文件", "VALID", "2026-12-28"),
                doc("时效缺失文件", "VALID", null),
                doc("已施行文件", "VALID", "2026-11-20")));

        var bundle = service.retrieve("办理需要哪些材料", DAY);

        assertEquals(List.of("已施行文件", "时效缺失文件", "尚未施行文件", "已废止文件"),
                bundle.evidence().stream().map(PolicyEvidenceService.Evidence::title).toList());
        assertEquals(List.of("EFFECTIVE", "UNKNOWN", "NOT_YET_EFFECTIVE", "ABOLISHED"),
                bundle.evidence().stream().map(PolicyEvidenceService.Evidence::effectiveStatus).toList());
        assertEquals("E1", bundle.evidence().getFirst().id());
        assertEquals(DAY, bundle.asOf());
    }

    @Test void historicalQuestionKeepsRetrievalOrderWithoutReranking() {
        var service = serviceReturning(List.of(
                doc("已废止旧文件", "INVALID", "2020-01-01"),
                doc("现行文件", "VALID", "2026-11-20")));

        var bundle = service.retrieve("旧办法还有效吗？", DAY);

        assertEquals(List.of("已废止旧文件", "现行文件"),
                bundle.evidence().stream().map(PolicyEvidenceService.Evidence::title).toList());
        assertEquals("ABOLISHED", bundle.evidence().getFirst().effectiveStatus());
    }

    @Test void contextCarriesEffectivenessLabelAndBasis() {
        var service = serviceReturning(List.of(
                doc("尚未施行文件", "VALID", "2026-12-28"),
                doc("时效缺失文件", "VALID", null)));

        String context = service.retrieve("办理需要哪些材料", DAY).context();

        assertTrue(context.contains("时效标注（截至 2026-12-16） 尚未施行（依据：实施日期 2026-12-28）"));
        assertTrue(context.contains("时效标注（截至 2026-12-16） 库内未收录明确时效信息（依据：未收录实施日期或废止日期）"));
    }

    @Test void unparseableDateFallsBackToUnknownInsteadOfThrowing() {
        var service = serviceReturning(List.of(doc("脏日期文件", "VALID", "2026/12/28")));

        var bundle = service.retrieve("办理条件", DAY);

        assertEquals("UNKNOWN", bundle.evidence().getFirst().effectiveStatus());
    }

    @Test void duplicateEvidenceTextIsNumberedOnce() {
        var service = serviceReturning(List.of(
                new Document("第九条 区人力社保局负责监督检查。", Map.of("title", "HTML正文")),
                new Document("第九条  区人力社保局负责监督检查。\n", Map.of("title", "附件副本")),
                new Document("第十条 公示期为5个工作日。", Map.of("title", "其他条款"))));

        var bundle = service.retrieve("由哪个部门监督检查？", DAY);

        assertEquals(2, bundle.evidence().size());
        assertEquals(List.of("E1", "E2"), bundle.evidence().stream().map(PolicyEvidenceService.Evidence::id).toList());
        assertEquals("HTML正文", bundle.evidence().getFirst().title());
        assertEquals("其他条款", bundle.evidence().get(1).title());
    }
}
