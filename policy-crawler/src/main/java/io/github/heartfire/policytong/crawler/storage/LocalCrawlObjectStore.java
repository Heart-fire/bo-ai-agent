package io.github.heartfire.policytong.crawler.storage;


import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/** 本地目录实现，供离线/单测使用；键规则与 MinIO 一致。 */
public final class LocalCrawlObjectStore implements CrawlObjectStore {
    private final Path root;

    public LocalCrawlObjectStore(Path root) throws IOException {
        Files.createDirectories(root);
        this.root = root.toRealPath();
    }

    @Override public String location() { return root.toString(); }

    @Override public boolean exists(String key) {
        try {
            return Files.isRegularFile(resolve(key));
        } catch (IOException | IllegalArgumentException e) {
            return false;
        }
    }

    @Override public byte[] get(String key) throws IOException {
        return Files.readAllBytes(resolve(key));
    }

    @Override public long size(String key) throws IOException {
        return Files.size(resolve(key));
    }

    @Override public void put(String key, byte[] bytes, String contentType) throws IOException {
        Path target = resolve(CrawlKeys.normalizeKey(key));
        Files.createDirectories(target.getParent());
        Files.write(target, bytes, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
    }

    private Path resolve(String key) throws IOException {
        Path target = root.resolve(CrawlKeys.normalizeKey(key)).normalize();
        if (!target.startsWith(root)) throw new IOException("对象路径越界");
        return target;
    }
}
