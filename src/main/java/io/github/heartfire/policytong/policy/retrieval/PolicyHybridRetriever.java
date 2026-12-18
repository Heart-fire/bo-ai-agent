package io.github.heartfire.policytong.policy.retrieval;

import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;

import java.util.List;

/** 支持语义与关键词联合检索的证据库。 */
public interface PolicyHybridRetriever {
    List<Document> hybridSearch(String originalQuestion, SearchRequest request);
}
