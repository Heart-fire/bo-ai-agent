package io.github.heartfire.policytong.crawler.storage;

import java.io.IOException;

/** 抓取模块对象存储抽象：正文/附件/manifest 写入与审计读取。 */
public interface CrawlObjectStore {
    String location();

    boolean exists(String key) throws IOException;

    byte[] get(String key) throws IOException;

    long size(String key) throws IOException;

    void put(String key, byte[] bytes, String contentType) throws IOException;
}
