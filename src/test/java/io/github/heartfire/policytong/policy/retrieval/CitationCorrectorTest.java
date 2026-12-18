package io.github.heartfire.policytong.policy.retrieval;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CitationCorrectorTest {

    private static PolicyEvidenceService.Evidence ev(String id, String text) {
        return new PolicyEvidenceService.Evidence(id, "doc-" + id, "标题-" + id, null, "loc", text,
                "chunk-" + id, null, null, null, null, "",
                "", "", "", "", "", "", "", "", "UNKNOWN", "", "UNKNOWN", "");
    }

    private static final List<PolicyEvidenceService.Evidence> EVIDENCE = List.of(
            ev("E13", "（二）户口转至外区的；"),
            ev("E8", "第十三条 本办法自发布之日起执行，原《海淀区农业户籍及农转非劳动力灵活就业社会保险补贴办法》（海人社发〔2018〕24号）同时废止，按照原政策享受期未满人员享受至期满。"));

    @Test void rewritesWrongCitationToLexicallyMatchingEvidence() {
        String sentence = "如果您属于原政策享受期未满的人员，则该办法规定这类人员按原政策享受至期满[E13]。";
        String fixed = CitationCorrector.correct(sentence, EVIDENCE);
        assertTrue(fixed.contains("[E8]"), fixed);
        assertFalse(fixed.contains("[E13]"), fixed);
        assertTrue(fixed.endsWith("享受至期满[E8]。"));
    }

    @Test void keepsCorrectCitationUntouched() {
        String sentence = "如果您属于原政策享受期未满的人员，则该办法规定这类人员按原政策享受至期满[E8]。";
        assertEquals(sentence, CitationCorrector.correct(sentence, EVIDENCE));
    }

    @Test void leavesShortGenericSentenceUntouched() {
        String sentence = "不能再次申请[E13]。";
        assertEquals(sentence, CitationCorrector.correct(sentence, EVIDENCE));
    }

    @Test void doesNotTouchUnknownCitationId() {
        String sentence = "如果您属于原政策享受期未满的人员，则该办法规定这类人员按原政策享受至期满[E99]。";
        assertEquals(sentence, CitationCorrector.correct(sentence, EVIDENCE));
    }

    @Test void doesNotRewriteWhenNoStrongAlternativeExists() {
        String sentence = "这项补贴的公示期为五个工作日[E13]。";
        assertEquals(sentence, CitationCorrector.correct(sentence, EVIDENCE));
    }

    @Test void collapsesAdjacentDuplicateCitationsAfterRewrite() {
        String sentence = "如果您属于原政策享受期未满的人员，则该办法规定这类人员按原政策享受至期满[E13][E13]。";
        String fixed = CitationCorrector.correct(sentence, EVIDENCE);
        assertTrue(fixed.endsWith("享受至期满[E8]。"), fixed);
    }

    @Test void normalizesMalformedCitationAndRewritesIt() {
        String sentence = "如果您属于原政策享受期未满的人员，则该办法规定这类人员按原政策享受至期满[E13相关条款为E9]。";
        String fixed = CitationCorrector.correct(sentence, EVIDENCE);
        assertTrue(fixed.endsWith("享受至期满[E8]。"), fixed);
    }

    @Test void rewritesStopNotificationCitationWithPartialLexicalOverlap() {
        List<PolicyEvidenceService.Evidence> evidence = List.of(
                ev("E5", "第八条 停止享受社会保险补贴的人员，经办人应及时通知本人并告知停止原因。"),
                ev("E8", "灵活就业人员就业状况报告的内容包括：工作地点、工作时间、工作内容和劳动收入等。灵活就业人员享受社会保险补贴期间，每3个月至少报告一次。"));
        String sentence = "停止享受后，经办人应及时通知本人并告知停止原因 [E8]。";
        String fixed = CitationCorrector.correct(sentence, evidence);
        assertTrue(fixed.contains("[E5]"), fixed);
        assertFalse(fixed.contains("[E8]"), fixed);
    }
}
