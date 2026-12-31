package com.sleekydz86.app.flow;

import com.sleekydz86.care.document.storage.DocumentObjectStorage;
import com.sleekydz86.care.document.storage.MinioDocumentObjectStorage;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.testsupport.EnabledOnMySqlTarget;
import io.minio.BucketExistsArgs;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

@EnabledOnMySqlTarget
@EnabledIfEnvironmentVariable(named = "HM_TEST_MINIO_DIRECT", matches = "true")
class MedicalDocumentMinioMySqlTest extends MedicalDocumentMySqlTest {

    private static final String BUCKET = "health-mr-integration-test";
    private static final String ENDPOINT = System.getenv("HM_TEST_MINIO_ENDPOINT");

    @Override
    DocumentObjectStorage storage() throws Exception {
        MinioClient client = MinioClient.builder().endpoint(ENDPOINT)
                .credentials(System.getenv("HM_TEST_MINIO_USER"), System.getenv("HM_TEST_MINIO_PASSWORD")).build();
        if (!client.bucketExists(BucketExistsArgs.builder().bucket(BUCKET).build())) {
            client.makeBucket(MakeBucketArgs.builder().bucket(BUCKET).build());
        }
        return new MinioDocumentObjectStorage(client, BUCKET);
    }

    @Test
    @DisplayName("실제 MinIO 는 같은 자리에 덮어쓰지 않고 로그인 없이는 파일을 내주지 않는다")
    void realStorageRefusesOverwriteAndAnonymousRead() throws Exception {
        // given
        String key = "documents/verify/" + UUID.randomUUID();
        byte[] content = "%PDF-1.7 의뢰서".getBytes(StandardCharsets.UTF_8);
        DocumentObjectStorage storage = storage();
        storage.put(key, content, "application/pdf");

        // when
        Throwable overwritten = catchThrowable(() -> storage.put(key, new byte[]{1}, "application/pdf"));
        HttpResponse<String> anonymous = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create(ENDPOINT + "/" + BUCKET + "/" + key)).GET().build(), HttpResponse.BodyHandlers.ofString());

        // then
        assertThat(overwritten).isInstanceOf(BusinessException.class);
        assertThat(anonymous.statusCode()).isEqualTo(403);
        assertThat(storage.get(key)).isEqualTo(content);
    }
}
