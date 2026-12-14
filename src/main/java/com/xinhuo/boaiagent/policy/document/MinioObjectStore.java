package com.xinhuo.boaiagent.policy.document;

import io.minio.BucketExistsArgs;
import io.minio.GetObjectArgs;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.StatObjectArgs;
import io.minio.errors.ErrorResponseException;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;

/** MinIO 实现：原件按内容 SHA-256 寻址，写入后回读校验。 */
public final class MinioObjectStore implements ObjectStore {
    private final MinioClient client;
    private final String bucket;
    private final String prefix;
    private final String location;

    public MinioObjectStore(String endpoint, String accessKey, String secretKey, String bucket, String prefix)
            throws IOException {
        if (endpoint == null || endpoint.isBlank() || accessKey == null || accessKey.isBlank()
                || secretKey == null || secretKey.isBlank() || bucket == null
                || !bucket.matches("[a-z0-9][a-z0-9.-]{1,61}[a-z0-9]"))
            throw new IllegalArgumentException("MinIO 配置无效");
        this.client = MinioClient.builder().endpoint(endpoint).credentials(accessKey, secretKey).build();
        this.bucket = bucket;
        this.prefix = normalizePrefix(prefix);
        this.location = "minio://" + bucket + (this.prefix.isEmpty() ? "" : "/" + this.prefix);
        try {
            if (!client.bucketExists(BucketExistsArgs.builder().bucket(bucket).build()))
                client.makeBucket(MakeBucketArgs.builder().bucket(bucket).build());
        } catch (Exception e) {
            throw new IOException("MinIO 桶初始化失败：" + e.getMessage(), e);
        }
    }

    private static String normalizePrefix(String prefix) {
        if (prefix == null) return "";
        String value = prefix.trim().replaceAll("^/+|/+$", "");
        if (value.contains("..")) throw new IllegalArgumentException("MinIO 前缀无效");
        return value;
    }

    private String objectKey(String key) {
        return prefix.isEmpty() ? key : prefix + "/" + key;
    }

    @Override
    public String location() { return location; }

    @Override
    public boolean exists(String key) throws IOException {
        try {
            client.statObject(StatObjectArgs.builder().bucket(bucket).object(objectKey(CorpusFiles.normalizeKey(key))).build());
            return true;
        } catch (ErrorResponseException e) {
            String code = e.errorResponse() == null ? "" : e.errorResponse().code();
            if ("NoSuchKey".equals(code) || "NoSuchObject".equals(code)
                    || (e.response() != null && e.response().code() == 404))
                return false;
            throw new IOException("MinIO 查询失败：" + key, e);
        } catch (Exception e) {
            throw new IOException("MinIO 查询失败：" + key, e);
        }
    }

    @Override
    public byte[] get(String key) throws IOException {
        try (var stream = client.getObject(GetObjectArgs.builder().bucket(bucket)
                .object(objectKey(CorpusFiles.normalizeKey(key))).build())) {
            return stream.readAllBytes();
        } catch (Exception e) {
            throw new IOException("MinIO 读取失败：" + key, e);
        }
    }

    @Override
    public long size(String key) throws IOException {
        try {
            return client.statObject(StatObjectArgs.builder().bucket(bucket)
                    .object(objectKey(CorpusFiles.normalizeKey(key))).build()).size();
        } catch (Exception e) {
            throw new IOException("MinIO 大小查询失败：" + key, e);
        }
    }

    @Override
    public String putRaw(byte[] bytes, boolean html) throws IOException {
        if (bytes.length == 0) throw new IOException("成功响应不能是空文件");
        String key = CorpusFiles.rawKey(bytes, html);
        String expectedHash = CorpusFiles.hash(bytes);
        if (!exists(key)) upload(key, bytes, html ? "text/html; charset=utf-8" : "application/octet-stream");
        verify(key, bytes.length, expectedHash);
        return key;
    }

    @Override
    public void putNew(String key, byte[] bytes) throws IOException {
        String safe = CorpusFiles.normalizeKey(key);
        if (exists(safe)) throw new FileAlreadyExistsException(safe);
        upload(safe, bytes, "application/x-ndjson; charset=utf-8");
        if (size(safe) != bytes.length) throw new IOException("MinIO 写入校验失败：" + safe);
    }

    private void upload(String key, byte[] bytes, String contentType) throws IOException {
        try (var input = new ByteArrayInputStream(bytes)) {
            client.putObject(PutObjectArgs.builder().bucket(bucket).object(objectKey(key))
                    .stream(input, bytes.length, -1).contentType(contentType).build());
        } catch (Exception e) {
            throw new IOException("MinIO 上传失败：" + key, e);
        }
    }

    private void verify(String key, long length, String expectedHash) throws IOException {
        byte[] stored = get(key);
        if (stored.length != length || !CorpusFiles.hash(stored).equals(expectedHash))
            throw new IOException("MinIO 原件校验不一致：" + key);
    }
}
