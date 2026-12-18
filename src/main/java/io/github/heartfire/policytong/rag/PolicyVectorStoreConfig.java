package io.github.heartfire.policytong.rag;

import jakarta.annotation.Resource;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

import java.util.List;

@Configuration
@ConditionalOnProperty(name = "policy.retrieval.store", havingValue = "memory")
/** 旧内存向量库仅保留给显式 memory 模式的离线调试，问答默认走 policy-corpus 的 pgvector。 */
public class PolicyVectorStoreConfig {
    @Resource
    private PolicyDocumentLoader policyDocumentLoader;

    @Resource
    private MyTokenTextSplitter myTokenTextSplitter;

    @Resource
    private MyKeywordEnricher myKeywordEnricher;

    @Bean
    VectorStore policyVectorStore(EmbeddingModel dashscopeEmbeddingModel) {
        SimpleVectorStore simpleVectorStore = SimpleVectorStore.builder(dashscopeEmbeddingModel).build();

        // 加载政策 Markdown 文档
        List<Document> documentList = policyDocumentLoader.loadMarkdowns();

        // 自定义分词切分
        List<Document> splitDocumentList = myTokenTextSplitter.splitCustomized(documentList);

        // 关键词元数据增强，提升召回准确率
        List<Document> enrichedDocumentList = myKeywordEnricher.enrichDocuments(splitDocumentList);

        // 写入本地向量库
        simpleVectorStore.add(enrichedDocumentList);

        return simpleVectorStore;
    }
}
