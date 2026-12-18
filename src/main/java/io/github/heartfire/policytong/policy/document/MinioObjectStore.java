package io.github.heartfire.policytong.policy.document;

import io.minio.BucketExistsArgs;
import io.minio.GetObjectArgs;
import io.minio.ListObjectsArgs;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.RemoveObjectArgs;
import io.minio.Result;
import io.minio.StatObjectArgs;
import io.minio.errors.ErrorResponseException;
import io.minio.messages.Item;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.FileAlreadyExistsException;
import java.util.ArrayList;
import java.util.List;

/** MinIO 实现：桶/前缀可配置；构造时不连接网络，首次操作时惰性确保桶存在。 */
public final class MinioObjectStore implements ObjectStore {
    private final MinioClient client;
    private final String bucket;
    private final String prefix;
    private final String location;
    private volatile boolean bucketReady;

    public MinioObjectStore(String endpoint, String accessKey, String secretKey, String bucket, String prefix) {
        if (endpoint == null || endpoint.isBlank() || accessKey == null || accessKey.isBlank()
                || secretKey == null || secretKey.isBlank() || bucket == null
                || !bucket.matches("[a-z0-9][a-z0-9.-]{1,61}[a-z0-9]"))
            throw new IllegalArgumentException("MinIO 配置无效");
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
                if (!client.bucketExists(BucketExistsArgs.builder().bucket(bucket).build()))
                    client.makeBucket(MakeBucketArgs.builder().bucket(bucket).build());
                bucketReady = true;
            } catch (Exception e) {
                throw new IOException("MinIO 桶初始化失败：" + e.getMessage(), e);
            }
        }
    }

    private String objectKey(String key) {
        return prefix.isEmpty() ? key : prefix + "/" + key;
    }

    private String logicalKey(String objectName) {
        if (prefix.isEmpty()) return objectName;
        String base = prefix + "/";
        return objectName.startsWith(base) ? objectName.substring(base.length()) : objectName;
    }

    @Override public String location() { return location; }

    @Override public boolean exists(String key) throws IOException {
        ensureBucket();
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

    @Override public byte[] get(String key) throws IOException {
        ensureBucket();
        try (var stream = client.getObject(GetObjectArgs.builder().bucket(bucket)
                .object(objectKey(CorpusFiles.normalizeKey(key))).build())) {
            return stream.readAllBytes();
        } catch (Exception e) {
            throw new IOException("MinIO 读取失败：" + key, e);
        }
    }

    @Override public long size(String key) throws IOException {
        ensureBucket();
        try {
            return client.statObject(StatObjectArgs.builder().bucket(bucket)
                    .object(objectKey(CorpusFiles.normalizeKey(key))).build()).size();
        } catch (Exception e) {
            throw new IOException("MinIO 大小查询失败：" + key, e);
        }
    }

    @Override public String putRaw(byte[] bytes, boolean html) throws IOException {
        if (bytes.length == 0) throw new IOException("成功响应不能是空文件");
        String key = CorpusFiles.rawKey(bytes, html);
        String expectedHash = CorpusFiles.hash(bytes);
        if (!exists(key)) upload(key, bytes, html ? "text/html; charset=utf-8" : "application/octet-stream");
        verify(key, bytes.length, expectedHash);
        return key;
    }

    @Override public void putNew(String key, byte[] bytes) throws IOException {
        String safe = CorpusFiles.normalizeKey(key);
        if (exists(safe)) throw new FileAlreadyExistsException(safe);
        upload(safe, bytes, "application/x-ndjson; charset=utf-8");
        if (size(safe) != bytes.length) throw new IOException("MinIO 写入校验失败：" + safe);
    }

    @Override public void put(String key, byte[] bytes, String contentType) throws IOException {
        String safe = CorpusFiles.normalizeKey(key);
        upload(safe, bytes, contentType == null || contentType.isBlank() ? "application/octet-stream" : contentType);
        if (size(safe) != bytes.length) throw new IOException("MinIO 写入校验失败：" + safe);
    }

    @Override public List<StoredObject> list(String prefix) throws IOException {
        ensureBucket();
        String searchPrefix = prefix == null ? "" : prefix.replaceAll("^/+", "");
        String fullPrefix = searchPrefix.isBlank() ? objectKey("") : objectKey(searchPrefix);
        List<StoredObject> result = new ArrayList<>();
        try {
            Iterable<Result<Item>> items = client.listObjects(ListObjectsArgs.builder()
                    .bucket(bucket).prefix(fullPrefix).recursive(true).build());
            for (Result<Item> resultItem : items) {
                Item item = resultItem.get();
                String name = item.objectName();
                if (name.endsWith("/")) continue;
                result.add(new StoredObject(logicalKey(name), item.size()));
            }
        } catch (Exception e) {
            throw new IOException("MinIO 对象列表查询失败", e);
        }
        result.sort(java.util.Comparator.comparing(StoredObject::key));
        return result;
    }

    @Override public void delete(String key) throws IOException {
        ensureBucket();
        try {
            client.removeObject(RemoveObjectArgs.builder().bucket(bucket)
                    .object(objectKey(CorpusFiles.normalizeKey(key))).build());
        } catch (Exception e) {
            throw new IOException("MinIO 删除失败：" + key, e);
        }
    }

    private void upload(String key, byte[] bytes, String contentType) throws IOException {
        ensureBucket();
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
