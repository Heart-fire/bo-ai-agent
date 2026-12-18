package io.github.heartfire.policytong.rag;

import jakarta.annotation.Resource;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.pgvector.PgVectorStore;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

import static org.springframework.ai.vectorstore.pgvector.PgVectorStore.PgDistanceType.COSINE_DISTANCE;
import static org.springframework.ai.vectorstore.pgvector.PgVectorStore.PgIndexType.HNSW;


// 旧向量配置未启用，当前问答仍使用内存向量库。
//@Configuration
public class PgVectorVectorStoreConfig {

//    @Resource
//    private PolicyDocumentLoader policyDocumentLoader;
//
//    @Bean
//    public VectorStore pgVectorVectorStore(JdbcTemplate jdbcTemplate, EmbeddingModel dashscopeEmbeddingModel) {
//        VectorStore vectorStore = PgVectorStore.builder(jdbcTemplate, dashscopeEmbeddingModel)
//                .dimensions(1536)                    // 默认使用模型维度，需与实际索引一致
//                .distanceType(COSINE_DISTANCE)       // 使用余弦距离
//                .indexType(HNSW)                     // 使用近邻索引
//                .initializeSchema(true)              // 默认不自动建表
//                .schemaName("public")                // 默认模式名
//                .vectorTableName("vector_store")     // 默认向量表名
//                .maxDocumentBatchSize(10000)         // 默认批量大小
//                .build();
//        // 批量加载文档
//        List<Document> documents = policyDocumentLoader.loadMarkdowns();
//            int batchSize = 10;
//            for (int i = 0; i < documents.size(); i += batchSize) {
//                int end = Math.min(i + batchSize, documents.size());
//                vectorStore.add(documents.subList(i, end));
//            }
//            return vectorStore;
//    }
}
