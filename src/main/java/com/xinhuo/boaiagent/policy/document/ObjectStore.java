package com.xinhuo.boaiagent.policy.document;

import java.io.IOException;

/** 采集原件与清单的对象存储抽象；目前有本地目录与 MinIO 两种实现。 */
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
}
