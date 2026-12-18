package io.github.heartfire.policytong.policy.retrieval;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 确定性引用修正：句中出现引用编号，但所引证据正文与句子词面几乎无重合、
 * 而另一条证据高度重合时，把弱引用改为更匹配的证据编号。
 * 只做保守修正（大阈值差距），不调用模型，不处理无法判断的引用。
 */
public final class CitationCorrector {
    private static final Pattern CITATION = Pattern.compile("[\\[［](E\\d+)[\\]］]");
    private static final Pattern MALFORMED_CITATION = Pattern.compile("[\\[［](E\\d+)[^\\]］]*[\\]］]");
    private static final Pattern NON_WORD = Pattern.compile("[^\\p{IsHan}A-Za-z0-9]");
    private static final int MIN_NORMALIZED_LENGTH = 8;
    private static final double MAX_CITED_SCORE = 0.20;
    private static final double MIN_BEST_SCORE = 0.35;
    private static final double MIN_SCORE_GAP = 0.25;

    private CitationCorrector() { }

    public static String correct(String sentence, List<PolicyEvidenceService.Evidence> evidence) {
        if (sentence == null || sentence.isBlank() || evidence == null || evidence.isEmpty()) return sentence;
        // 模型偶发写出 [E13相关条款为E9] 这类畸形引用，先归一为 [E13] 再按正文匹配修正
        sentence = MALFORMED_CITATION.matcher(sentence).replaceAll("[$1]");
        Matcher matcher = CITATION.matcher(sentence);
        List<String> cited = new ArrayList<>();
        while (matcher.find()) cited.add(matcher.group(1));
        if (cited.isEmpty()) return sentence;

        String claim = normalize(CITATION.matcher(sentence).replaceAll("")).toLowerCase(Locale.ROOT);
        if (claim.length() < MIN_NORMALIZED_LENGTH) return sentence;
        Set<String> claimBigrams = bigrams(claim);
        if (claimBigrams.isEmpty()) return sentence;

        Map<String, String> evidenceText = new java.util.LinkedHashMap<>();
        for (PolicyEvidenceService.Evidence item : evidence) {
            evidenceText.put(item.id(), normalize(item.text() == null ? "" : item.text()).toLowerCase(Locale.ROOT));
        }
        Double citedMax = null;
        for (String id : cited) {
            String text = evidenceText.get(id);
            if (text == null) return sentence; // 引用了未知编号时不擅自改写
            double score = score(claimBigrams, text);
            citedMax = citedMax == null ? score : Math.max(citedMax, score);
        }
        String bestId = null;
        double bestScore = -1;
        for (var entry : evidenceText.entrySet()) {
            double score = score(claimBigrams, entry.getValue());
            if (score > bestScore) { bestScore = score; bestId = entry.getKey(); }
        }
        if (bestId == null || cited.contains(bestId)) return sentence;
        if (citedMax == null || citedMax >= MAX_CITED_SCORE) return sentence;
        if (bestScore < MIN_BEST_SCORE || bestScore - citedMax < MIN_SCORE_GAP) return sentence;

        // 只替换本身与句子不匹配的弱引用，保留句内其他有效引用
        Matcher replace = CITATION.matcher(sentence);
        StringBuilder out = new StringBuilder();
        int last = 0;
        while (replace.find()) {
            out.append(sentence, last, replace.start());
            String id = replace.group(1);
            double score = score(claimBigrams, evidenceText.getOrDefault(id, ""));
            out.append(score < MAX_CITED_SCORE ? "[" + bestId + "]" : replace.group());
            last = replace.end();
        }
        out.append(sentence, last, sentence.length());
        return collapseDuplicateCitations(out.toString());
    }

    private static String collapseDuplicateCitations(String text) {
        Matcher matcher = Pattern.compile("(\\[E\\d+\\])\\1+").matcher(text);
        StringBuilder out = new StringBuilder();
        int last = 0;
        while (matcher.find()) {
            out.append(text, last, matcher.start()).append(matcher.group(1));
            last = matcher.end();
        }
        out.append(text, last, text.length());
        return out.toString();
    }

    private static String normalize(String text) {
        return NON_WORD.matcher(text == null ? "" : text).replaceAll("");
    }

    private static Set<String> bigrams(String text) {
        String safe = text == null ? "" : text;
        Set<String> result = new HashSet<>();
        for (int i = 0; i + 1 < safe.length(); i++) result.add(safe.substring(i, i + 2));
        return result;
    }

    private static double score(Set<String> claimBigrams, String normalizedEvidence) {
        if (normalizedEvidence == null || normalizedEvidence.length() < 2) return 0;
        Set<String> evidenceBigrams = bigrams(normalizedEvidence);
        int hit = 0;
        for (String bigram : claimBigrams) if (evidenceBigrams.contains(bigram)) hit++;
        return (double) hit / claimBigrams.size();
    }
}
