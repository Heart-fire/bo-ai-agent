package io.github.heartfire.policytong.crawler.storage;

import io.minio.BucketExistsArgs;
import io.minio.GetObjectArgs;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.StatObjectArgs;
import io.minio.errors.ErrorResponseException;

import java.io.ByteArrayInputStream;
import java.io.IOException;

/** MinIO 实现：与 policy-tong 共用存储桶/前缀时可直接交接 raw/files 等对象。 */
public final class MinioCrawlObjectStore implements CrawlObjectStore {
    private final MinioClient client;
    private final String bucket;
    private final String prefix;
    private final String location;
    private volatile boolean bucketReady;

    public MinioCrawlObjectStore(String endpoint, String accessKey, String secretKey, String bucket, String prefix) {
        if (endpoint == null || endpoint.isBlank() || accessKey == null || accessKey.isBlank()
                || secretKey == null || secretKey.isBlank() || bucket == null
                || !bucket.matches("[a-z0-9][a-z0-9.-]{1,61}[a-z0-9]")) {
            throw new IllegalArgumentException("MinIO 配置无效");
        }
        this.client = MinioClient.builder().endpoint(endpoint).credentials(accessKey, secretKey).build();
        this.bucket = bucket;
        this.prefix = normalizePrefix(prefix);
        this.location = "minio://" + bucket + (this.prefix.isEmpty() ? "" : "/" + this.prefix);
    }

    private static String normalizePrefix(String prefix) {
        if (prefix == null) return "";
        String value = prefix.trim().replaceAll("^/+|/+$", "");
        if (value.contains("..")) throw new IllegalArgumentException("MinIO 前缀无效");
        return value;
    }

    private void ensureBucket() throws IOException {
        if (bucketReady) return;
        synchronized (this) {
            if (bucketReady) return;
            try {
                if (!client.bucketExists(BucketExistsArgs.builder().bucket(bucket).build())) {
                    client.makeBucket(MakeBucketArgs.builder().bucket(bucket).build());
                }
                bucketReady = true;
            } catch (Exception e) {
                throw new IOException("MinIO 桶初始化失败：" + e.getMessage(), e);
            }
        }
    }

    private String objectKey(String key) {
        return prefix.isEmpty() ? key : prefix + "/" + key;
    }

    @Override public String location() { return location; }

    @Override public boolean exists(String key) throws IOException {
        ensureBucket();
        try {
            client.statObject(StatObjectArgs.builder().bucket(bucket)
                    .object(objectKey(CrawlKeys.normalizeKey(key))).build());
            return true;
        } catch (ErrorResponseException e) {
            String code = e.errorResponse() == null ? "" : e.errorResponse().code();
            if ("NoSuchKey".equals(code) || "NoSuchObject".equals(code)
                    || (e.response() != null && e.response().code() == 404)) return false;
            throw new IOException("MinIO 查询失败：" + key, e);
        } catch (Exception e) {
            throw new IOException("MinIO 查询失败：" + key, e);
        }
    }

    @Override public byte[] get(String key) throws IOException {
        ensureBucket();
        try (var stream = client.getObject(GetObjectArgs.builder().bucket(bucket)
                .object(objectKey(CrawlKeys.normalizeKey(key))).build())) {
            return stream.readAllBytes();
        } catch (Exception e) {
            throw new IOException("MinIO 读取失败：" + key, e);
        }
    }

    @Override public long size(String key) throws IOException {
        ensureBucket();
        try {
            return client.statObject(StatObjectArgs.builder().bucket(bucket)
                    .object(objectKey(CrawlKeys.normalizeKey(key))).build()).size();
        } catch (Exception e) {
            throw new IOException("MinIO 大小查询失败：" + key, e);
        }
    }

    @Override public void put(String key, byte[] bytes, String contentType) throws IOException {
        if (bytes == null) throw new IOException("对象内容不能为空");
        ensureBucket();
        String object = objectKey(CrawlKeys.normalizeKey(key));
        try {
            client.putObject(PutObjectArgs.builder().bucket(bucket).object(object)
                    .stream(new ByteArrayInputStream(bytes), bytes.length, -1)
                    .contentType(contentType == null || contentType.isBlank() ? "application/octet-stream" : contentType)
                    .build());
        } catch (Exception e) {
            throw new IOException("MinIO 写入失败：" + key, e);
        }
    }
}
