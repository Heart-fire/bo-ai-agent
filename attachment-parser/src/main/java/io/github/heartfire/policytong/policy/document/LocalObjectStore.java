package io.github.heartfire.policytong.policy.document;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;

/** 本地目录实现，供离线和单元测试使用。 */
public final class LocalObjectStore implements ObjectStore {
    private final Path root;

    public LocalObjectStore(Path root) throws IOException {
        Files.createDirectories(root);
        this.root = root.toRealPath();
    }

    @Override public String location() { return root.toString(); }

    @Override public boolean exists(String key) {
        try { return Files.isRegularFile(resolve(key)); }
        catch (IOException | IllegalArgumentException e) { return false; }
    }

    @Override public byte[] get(String key) throws IOException { return Files.readAllBytes(resolve(key)); }

    @Override public long size(String key) throws IOException { return Files.size(resolve(key)); }

    @Override public String putRaw(byte[] bytes, boolean html) throws IOException { return CorpusFiles.saveRaw(root, bytes, html); }

    @Override public void putNew(String key, byte[] bytes) throws IOException {
        Path target = safeTarget(key);
        Path parent = target.getParent();
        Files.createDirectories(parent);
        if (!parent.toRealPath().startsWith(root)) throw new IOException("对象目录越界");
        try (var out = Files.newOutputStream(target, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            out.write(bytes);
        }
    }

    @Override public void put(String key, byte[] bytes, String contentType) throws IOException {
        Path target = safeTarget(key);
        Files.createDirectories(target.getParent());
        Files.write(target, bytes, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE);
    }

    @Override public List<StoredObject> list(String prefix) throws IOException {
        String normalizedPrefix = prefix == null ? "" : prefix.replaceAll("^/+", "");
        List<StoredObject> result = new ArrayList<>();
        Path start = normalizedPrefix.isBlank() ? root : root.resolve(normalizedPrefix).normalize();
        if (!start.startsWith(root) || !Files.exists(start)) return result;
        try (var stream = Files.walk(start)) {
            stream.filter(Files::isRegularFile).forEach(path -> {
                String key = root.relativize(path).toString().replace('\\', '/');
                try { result.add(new StoredObject(key, Files.size(path))); } catch (IOException ignored) { }
            });
        }
        result.sort(java.util.Comparator.comparing(StoredObject::key));
        return result;
    }

    @Override public void delete(String key) throws IOException {
        try { Files.deleteIfExists(resolve(key)); } catch (IllegalArgumentException ignored) { }
    }

    private Path safeTarget(String key) throws IOException {
        Path target = root.resolve(CorpusFiles.normalizeKey(key)).normalize();
        if (!target.startsWith(root)) throw new IOException("对象路径越界");
        return target;
    }

    private Path resolve(String key) throws IOException { return CorpusFiles.resolve(root, CorpusFiles.normalizeKey(key)); }
}
