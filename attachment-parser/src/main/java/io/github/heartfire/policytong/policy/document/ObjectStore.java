package io.github.heartfire.policytong.policy.document;

import java.io.IOException;
import java.util.List;

/** 对象存储抽象：采集原件/清单与用户头像共用同一 MinIO 桶，不同前缀隔离。 */
public interface ObjectStore {
    /** 记录到 t_source_capture.dataset_root 的存储位置标识。 */
    String location();

    boolean exists(String key) throws IOException;

    byte[] get(String key) throws IOException;

    long size(String key) throws IOException;

    /** 按内容哈希保存原件，返回相对对象键；同哈希内容必须一致。 */
    String putRaw(byte[] bytes, boolean html) throws IOException;

    /** 写入新对象，已存在时抛 FileAlreadyExistsException（批次清单不可覆盖）。 */
    void putNew(String key, byte[] bytes) throws IOException;

    /** 写入或覆盖指定对象（头像等可变对象）。 */
    void put(String key, byte[] bytes, String contentType) throws IOException;

    /** 列出前缀下的对象（逻辑键，不含存储前缀）。 */
    List<StoredObject> list(String prefix) throws IOException;

    void delete(String key) throws IOException;

    record StoredObject(String key, long size) { }
}
