package com.xinhuo.boaiagent.policy.document;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/** 本地目录实现，供离线和单元测试使用，保持与旧采集目录完全兼容。 */
public final class LocalObjectStore implements ObjectStore {
    private final Path root;

    public LocalObjectStore(Path root) throws IOException {
        Files.createDirectories(root);
        this.root = root.toRealPath();
    }

    @Override
    public String location() { return root.toString(); }

    @Override
    public boolean exists(String key) {
        try {
            return Files.isRegularFile(resolve(key));
        } catch (IOException | IllegalArgumentException e) {
            return false;
        }
    }

    @Override
    public byte[] get(String key) throws IOException {
        return Files.readAllBytes(resolve(key));
    }

    @Override
    public long size(String key) throws IOException {
        return Files.size(resolve(key));
    }

    @Override
    public String putRaw(byte[] bytes, boolean html) throws IOException {
        return CorpusFiles.saveRaw(root, bytes, html);
    }

    @Override
    public void putNew(String key, byte[] bytes) throws IOException {
        Path target = root.resolve(CorpusFiles.normalizeKey(key)).normalize();
        if (!target.startsWith(root)) throw new IOException("对象路径越界");
        Path parent = target.getParent();
        Files.createDirectories(parent);
        if (!parent.toRealPath().startsWith(root)) throw new IOException("对象目录越界");
        try (var out = Files.newOutputStream(target, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            out.write(bytes);
        }
    }

    private Path resolve(String key) throws IOException {
        return CorpusFiles.resolve(root, CorpusFiles.normalizeKey(key));
    }
}
