package io.github.heartfire.policytong.crawler.storage;

import java.io.IOException;
import java.nio.file.Path;

/** 按存储位置创建对象存储：minio://bucket/prefix 或本地目录。 */
public final class CrawlStores {
    private CrawlStores() { }

    public static CrawlObjectStore fromLocation(String location, String endpoint, String accessKey,
                                                String secretKey) throws IOException {
        if (location == null || location.isBlank()) throw new IllegalArgumentException("存储位置不能为空");
        if (location.startsWith("minio://")) {
            String rest = location.substring("minio://".length());
            int slash = rest.indexOf('/');
            String bucket = slash < 0 ? rest : rest.substring(0, slash);
            String prefix = slash < 0 ? "" : rest.substring(slash + 1);
            if (bucket.isBlank()) throw new IllegalArgumentException("MinIO 地址需为 minio://bucket/prefix");
            return new MinioCrawlObjectStore(endpoint, accessKey, secretKey, bucket, prefix);
        }
        return new LocalCrawlObjectStore(Path.of(location));
    }
}
