package io.github.heartfire.policytong.policy.ingestion;

import io.github.heartfire.policytong.policy.document.ObjectStores;
import io.github.heartfire.policytong.policy.document.PolicyCorpusRepository;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 供抓取服务内部调用的向量入库触发：把 Crawl Manifest v2 导入资料库并生成向量。
 * 复用主应用既有 CaptureManifestV2Importer 与 DashScope EmbeddingModel，不新增入库链路。
 */
@Service
public class PolicyVectorTriggerService {
    private final ObjectProvider<PolicyCorpusRepository> repositories;
    private final ObjectProvider<PolicyCorpusRepository.Profile> profiles;
    private final ObjectProvider<EmbeddingModel> embeddingModels;
    private final String corpusLocation;

    public PolicyVectorTriggerService(ObjectProvider<PolicyCorpusRepository> repositories,
                                      ObjectProvider<PolicyCorpusRepository.Profile> profiles,
                                      @Qualifier("dashscopeEmbeddingModel") ObjectProvider<EmbeddingModel> embeddingModels,
                                      @Value("${policy.storage.corpus-location:minio://policy-corpus/corpus}") String corpusLocation) {
        this.repositories = repositories;
        this.profiles = profiles;
        this.embeddingModels = embeddingModels;
        this.corpusLocation = corpusLocation;
    }

    /** 串行执行更新与发布核验，避免同一时间多批次同时写资料库。 */
    public synchronized Map<String, Object> trigger(String location, String manifestKey, String changesKey) throws Exception {
        PolicyCorpusRepository repository = repositories.getIfAvailable();
        PolicyCorpusRepository.Profile profile = profiles.getIfAvailable();
        EmbeddingModel model = embeddingModels.getIfAvailable();
        if (repository == null || profile == null || model == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "主应用未启用 pgvector 资料库或 DashScope 嵌入模型");
        }
        String loc = location == null || location.isBlank() ? corpusLocation : location.strip();
        if (!loc.equals(corpusLocation)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "存储位置与主应用配置不一致");
        }
        if (manifestKey == null || manifestKey.isBlank() || manifestKey.contains("..")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "manifestKey 无效");
        }
        String manifest = manifestKey.strip();
        String changes = changesKey == null || changesKey.isBlank() ? deriveChangesKey(manifest) : changesKey.strip();
        if (changes.contains("..")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "changesKey 无效");
        }
        var store = ObjectStores.fromLocation(loc);
        HtmlCorpusImporter.Encoder encoder = texts -> {
            List<float[]> vectors = new ArrayList<>();
            for (int start = 0; start < texts.size(); start += 8) {
                vectors.addAll(model.embed(texts.subList(start, Math.min(start + 8, texts.size()))));
            }
            return vectors;
        };
        return new PolicyUpdateService(repository).apply(store, changes, manifest,
                new PolicyUpdateService.Publisher(profile, encoder));
    }

    /** 与清单同目录的 changes.json 为默认更新清单。 */
    static String deriveChangesKey(String manifestKey) {
        int slash = manifestKey.lastIndexOf('/');
        return slash < 0 ? "changes.json" : manifestKey.substring(0, slash + 1) + "changes.json";
    }
}
