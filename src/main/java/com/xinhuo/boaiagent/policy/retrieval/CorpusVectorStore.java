package com.xinhuo.boaiagent.policy.retrieval;

import com.xinhuo.boaiagent.policy.document.PolicyCorpusRepository;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;

import java.sql.SQLException;
import java.util.List;
import java.util.function.Function;

/** 问答只读已完整发布的同空间向量。 */
public final class CorpusVectorStore implements VectorStore {
    private final PolicyCorpusRepository repository;
    private final PolicyCorpusRepository.Profile profile;
    private final Function<String, float[]> encoder;

    public CorpusVectorStore(PolicyCorpusRepository repository, PolicyCorpusRepository.Profile profile, Function<String, float[]> encoder) {
        this.repository = repository; this.profile = profile; this.encoder = encoder;
    }

    @Override public List<Document> similaritySearch(SearchRequest request) {
        if (request.hasFilterExpression()) throw new IllegalArgumentException("地域与时效过滤尚未实现，不能忽略传入条件");
        if (request.getQuery() == null || request.getQuery().isBlank() || request.getTopK() < 1 || request.getTopK() > 20)
            throw new IllegalArgumentException("查询内容不能为空，数量为1至20");
        try { return repository.search(profile, encoder.apply(request.getQuery()), request.getTopK(), request.getSimilarityThreshold()); }
        catch (SQLException e) { throw new IllegalStateException("持久证据库查询失败", e); }
    }

    @Override public void add(List<Document> documents) { throw new UnsupportedOperationException("请通过采集入库流程写入，避免丢失来源与版本"); }
    @Override public void delete(List<String> ids) { throw new UnsupportedOperationException("删除需走版本撤回流程"); }
    @Override public void delete(Filter.Expression filter) { throw new UnsupportedOperationException("删除需走版本撤回流程"); }
}
