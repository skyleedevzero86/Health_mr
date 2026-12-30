package com.sleekydz86.care.document.storage;

import com.sleekydz86.core.common.exception.custom.BusinessException;
import io.minio.GetObjectArgs;
import io.minio.GetObjectResponse;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.RemoveObjectArgs;
import io.minio.StatObjectArgs;
import io.minio.errors.ErrorResponseException;

import java.io.ByteArrayInputStream;

public class MinioDocumentObjectStorage implements DocumentObjectStorage {

    private final MinioClient client;
    private final String bucket;

    public MinioDocumentObjectStorage(MinioClient client, String bucket) {
        this.client = client;
        this.bucket = bucket;
    }

    @Override
    public void put(String objectKey, byte[] content, String contentType) {
        if (exists(objectKey)) {
            throw new BusinessException("이미 저장된 문서 파일은 덮어쓸 수 없습니다.");
        }
        try (ByteArrayInputStream input = new ByteArrayInputStream(content)) {
            client.putObject(PutObjectArgs.builder()
                    .bucket(bucket)
                    .object(objectKey)
                    .stream(input, content.length, -1)
                    .contentType(contentType)
                    .build());
        } catch (Exception e) {
            throw new BusinessException("문서 파일을 저장하지 못했습니다.", e);
        }
    }

    @Override
    public byte[] get(String objectKey) {
        try (GetObjectResponse response = client.getObject(GetObjectArgs.builder()
                .bucket(bucket)
                .object(objectKey)
                .build())) {
            return response.readAllBytes();
        } catch (Exception e) {
            throw new BusinessException("문서 파일을 읽지 못했습니다.", e);
        }
    }

    @Override
    public boolean exists(String objectKey) {
        try {
            client.statObject(StatObjectArgs.builder().bucket(bucket).object(objectKey).build());
            return true;
        } catch (ErrorResponseException e) {
            if ("NoSuchKey".equals(e.errorResponse().code())) {
                return false;
            }
            throw new BusinessException("문서 파일 위치를 확인하지 못했습니다.", e);
        } catch (Exception e) {
            throw new BusinessException("문서 파일 위치를 확인하지 못했습니다.", e);
        }
    }

    @Override
    public void delete(String objectKey) {
        try {
            client.removeObject(RemoveObjectArgs.builder().bucket(bucket).object(objectKey).build());
        } catch (Exception e) {
            throw new BusinessException("문서 파일을 지우지 못했습니다.", e);
        }
    }
}
