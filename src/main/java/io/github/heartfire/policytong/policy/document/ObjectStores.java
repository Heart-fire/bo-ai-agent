package io.github.heartfire.policytong.policy.document;

import java.io.IOException;
import java.nio.file.Path;

/** 存储位置标识解析：minio://bucket/prefix 或本地目录路径。 */
public final class ObjectStores {
    public static final String DEFAULT_ENDPOINT = "http://127.0.0.1:9000";
    public static final String DEFAULT_ACCESS_KEY = "policy_minio";
    public static final String DEFAULT_SECRET_KEY = "policy_minio_dev";
    public static final String DEFAULT_BUCKET = "policy-corpus";
    public static final String DEFAULT_PREFIX = "corpus";

    private ObjectStores() { }

    public static ObjectStore fromLocation(String location) throws IOException {
        if (location == null || location.isBlank()) throw new IllegalArgumentException("存储位置不能为空");
        if (location.startsWith("minio://")) {
            String rest = location.substring("minio://".length());
            int slash = rest.indexOf('/');
            String bucket = slash < 0 ? rest : rest.substring(0, slash);
            String prefix = slash < 0 ? "" : rest.substring(slash + 1);
            if (bucket.isBlank()) throw new IllegalArgumentException("MinIO 地址需为 minio://bucket/prefix");
            return new MinioObjectStore(
                    env("MINIO_ENDPOINT", DEFAULT_ENDPOINT),
                    env("MINIO_ACCESS_KEY", DEFAULT_ACCESS_KEY),
                    env("MINIO_SECRET_KEY", DEFAULT_SECRET_KEY),
                    bucket, prefix);
        }
        return new LocalObjectStore(Path.of(location));
    }

    public static String defaultLocation() {
        return "minio://" + env("MINIO_BUCKET", DEFAULT_BUCKET) + "/" + env("MINIO_PREFIX", DEFAULT_PREFIX);
    }

    private static String env(String name, String fallback) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? fallback : value;
    }
}
