package com.sleekydz86.core.file.storage;

public interface DocumentObjectStorage {

    void put(String objectKey, byte[] content, String contentType);

    byte[] get(String objectKey);

    boolean exists(String objectKey);

    void delete(String objectKey);
}
