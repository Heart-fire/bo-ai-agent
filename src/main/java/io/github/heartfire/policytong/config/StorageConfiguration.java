package io.github.heartfire.policytong.config;

import io.github.heartfire.policytong.policy.document.ObjectStore;
import io.github.heartfire.policytong.policy.document.ObjectStores;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.io.IOException;

/** 运行期 MinIO 对象存储：采集原件与头像共用同一桶、不同前缀隔离。 */
@Configuration
public class StorageConfiguration {
    @Bean("corpusObjectStore")
    ObjectStore corpusObjectStore(@Value("${policy.storage.corpus-location:minio://policy-corpus/corpus}") String location)
            throws IOException {
        return ObjectStores.fromLocation(location);
    }

    @Bean("avatarObjectStore")
    ObjectStore avatarObjectStore(@Value("${policy.storage.avatar-location:minio://policy-corpus/avatars}") String location)
            throws IOException {
        return ObjectStores.fromLocation(location);
    }
}
