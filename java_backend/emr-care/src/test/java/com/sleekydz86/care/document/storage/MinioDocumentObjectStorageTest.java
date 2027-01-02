package com.sleekydz86.care.document.storage;

import com.sleekydz86.core.file.storage.MinioDocumentObjectStorage;
import com.sleekydz86.core.testsupport.EnabledWhenContainersAllowed;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import io.minio.BucketExistsArgs;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.MinIOContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

@EnabledWhenContainersAllowed
@Testcontainers(disabledWithoutDocker = true)
class MinioDocumentObjectStorageTest {

    private static final String BUCKET = "health-mr";

    @Container
    static final MinIOContainer MINIO = new MinIOContainer("minio/minio:RELEASE.2025-04-22T22-12-26Z");

    private static MinioClient client;
    private static MinioDocumentObjectStorage storage;

    @BeforeAll
    static void setUpBucket() throws Exception {
        client = MinioClient.builder()
                .endpoint(MINIO.getS3URL())
                .credentials(MINIO.getUserName(), MINIO.getPassword())
                .build();
        if (!client.bucketExists(BucketExistsArgs.builder().bucket(BUCKET).build())) {
            client.makeBucket(MakeBucketArgs.builder().bucket(BUCKET).build());
        }
        storage = new MinioDocumentObjectStorage(client, BUCKET);
    }

    @Test
    @DisplayName("올린 파일이 그대로 읽히고 같은 위치에 다시 올리면 거절된다")
    void roundTripAndNoOverwrite() {
        // given
        byte[] content = "%PDF-1.7 body".getBytes(StandardCharsets.US_ASCII);

        // when
        storage.put("documents/1/1/v1-a", content, "application/pdf");
        Throwable thrown = org.assertj.core.api.Assertions.catchThrowable(
                () -> storage.put("documents/1/1/v1-a", "%PDF-1.7 other".getBytes(StandardCharsets.US_ASCII), "application/pdf"));

        // then
        assertThat(storage.get("documents/1/1/v1-a")).isEqualTo(content);
        assertThat(storage.exists("documents/1/1/v1-a")).isTrue();
        assertThat(storage.exists("documents/1/1/none")).isFalse();
        assertThat(thrown).isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("로그인 없이는 저장된 파일을 읽을 수 없다")
    void anonymousReadIsDenied() throws Exception {
        // given
        storage.put("documents/2/2/v1-b", "%PDF-1.7 secret".getBytes(StandardCharsets.US_ASCII), "application/pdf");
        HttpRequest request = HttpRequest.newBuilder(
                URI.create(MINIO.getS3URL() + "/" + BUCKET + "/documents/2/2/v1-b")).GET().build();

        // when
        HttpResponse<String> response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());

        // then
        assertThat(response.statusCode()).isEqualTo(403);
    }
}
