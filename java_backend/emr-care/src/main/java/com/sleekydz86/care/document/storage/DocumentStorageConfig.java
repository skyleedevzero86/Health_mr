package com.sleekydz86.care.document.storage;

import io.minio.MinioClient;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties(MinioProperties.class)
@ConditionalOnProperty(prefix = "minio", name = "endpoint")
public class DocumentStorageConfig {

    private static final long CONNECT_TIMEOUT_MILLIS = 5_000;
    private static final long TRANSFER_TIMEOUT_MILLIS = 20_000;

    @Bean
    public MinioClient minioClient(MinioProperties properties) {
        MinioClient client = MinioClient.builder()
                .endpoint(properties.endpoint())
                .credentials(properties.accessKey(), properties.secretKey())
                .build();
        client.setTimeout(CONNECT_TIMEOUT_MILLIS, TRANSFER_TIMEOUT_MILLIS, TRANSFER_TIMEOUT_MILLIS);
        return client;
    }

    @Bean
    public DocumentObjectStorage documentObjectStorage(MinioClient client, MinioProperties properties) {
        return new MinioDocumentObjectStorage(client, properties.bucket());
    }
}
