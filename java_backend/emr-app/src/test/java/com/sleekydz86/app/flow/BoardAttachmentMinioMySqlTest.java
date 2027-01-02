package com.sleekydz86.app.flow;

import com.sleekydz86.core.file.storage.DocumentObjectStorage;
import com.sleekydz86.core.file.storage.MinioDocumentObjectStorage;
import com.sleekydz86.core.testsupport.EnabledOnMySqlTarget;
import io.minio.BucketExistsArgs;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;

@EnabledOnMySqlTarget
@EnabledIfEnvironmentVariable(named = "HM_TEST_MINIO_DIRECT", matches = "true")
class BoardAttachmentMinioMySqlTest extends BoardAttachmentMySqlTest {

    private static final String BUCKET = "health-mr-integration-test";

    @BeforeEach
    @Override
    void sharedStorage() throws Exception {
        MinioClient client = MinioClient.builder().endpoint(System.getenv("HM_TEST_MINIO_ENDPOINT"))
                .credentials(System.getenv("HM_TEST_MINIO_USER"), System.getenv("HM_TEST_MINIO_PASSWORD")).build();
        if (!client.bucketExists(BucketExistsArgs.builder().bucket(BUCKET).build())) {
            client.makeBucket(MakeBucketArgs.builder().bucket(BUCKET).build());
        }
        DocumentObjectStorage real = new MinioDocumentObjectStorage(client, BUCKET);
        doAnswer(call -> {
            real.put(call.getArgument(0), call.getArgument(1), call.getArgument(2));
            return objects.put(call.getArgument(0), call.getArgument(1));
        }).when(documentObjectStorage).put(anyString(), any(), anyString());
        when(documentObjectStorage.get(anyString())).thenAnswer(call -> real.get(call.getArgument(0)));
        when(documentObjectStorage.exists(anyString())).thenAnswer(call -> real.exists(call.getArgument(0)));
        doAnswer(call -> {
            real.delete(call.getArgument(0));
            return objects.remove(call.<String>getArgument(0));
        }).when(documentObjectStorage).delete(anyString());
    }
}
