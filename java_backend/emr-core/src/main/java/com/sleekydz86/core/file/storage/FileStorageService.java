package com.sleekydz86.core.file.storage;

import com.sleekydz86.core.common.exception.custom.BusinessException;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class FileStorageService {

    private static final String SHARED = "object:";
    private static final String ATTACHMENTS = "attachments/";
    private static final String DISK = "disk";
    private static final String OBJECT = "object";

    private final ObjectProvider<DocumentObjectStorage> sharedStorage;

    @Value("${file.storage.path:./storage}")
    private String storagePath;

    @Value("${file.storage.type:disk}")
    private String storageType = DISK;

    @Value("${file.storage.max-size:10485760}")
    private long maxFileSize;

    @PostConstruct
    void requireKnownType() {
        if (!DISK.equals(storageType) && !OBJECT.equals(storageType)) {
            throw new IllegalStateException("file.storage.type 은 disk 나 object 여야 합니다.");
        }
    }

    public String saveFile(MultipartFile file) throws IOException {
        validateFile(file);

        String originalFilename = file.getOriginalFilename();
        String extension = getFileExtension(originalFilename);
        String savedFilename = UUID.randomUUID().toString() + extension;

        if (OBJECT.equals(storageType)) {
            String objectKey = ATTACHMENTS + savedFilename;
            shared().put(objectKey, file.getBytes(), file.getContentType());
            return SHARED + objectKey;
        }

        Path storageDir = Paths.get(storagePath);
        if (!Files.exists(storageDir)) {
            Files.createDirectories(storageDir);
        }

        Path filePath = storageDir.resolve(savedFilename);
        Files.copy(file.getInputStream(), filePath);

        return filePath.toString();
    }

    public void deleteFile(String filePath) throws IOException {
        if (isShared(filePath)) {
            shared().delete(objectKey(filePath));
            return;
        }
        if (OBJECT.equals(storageType) && shared().exists(movedKey(filePath))) {
            shared().delete(movedKey(filePath));
        }
        Files.deleteIfExists(Paths.get(filePath));
    }

    public boolean exists(String filePath) {
        String location = locate(filePath);
        return isShared(location) ? shared().exists(objectKey(location)) : Files.exists(Paths.get(location));
    }

    public byte[] readFile(String filePath) throws IOException {
        String location = locate(filePath);
        return isShared(location) ? shared().get(objectKey(location)) : Files.readAllBytes(Paths.get(location));
    }

    private String locate(String filePath) {
        if (isShared(filePath) || !OBJECT.equals(storageType) || Files.exists(Paths.get(filePath))) {
            return filePath;
        }
        String moved = movedKey(filePath);
        return shared().exists(moved) ? SHARED + moved : filePath;
    }

    private static String movedKey(String filePath) {
        return ATTACHMENTS + filePath.substring(Math.max(filePath.lastIndexOf('/'), filePath.lastIndexOf('\\')) + 1);
    }

    private static boolean isShared(String filePath) {
        return filePath.startsWith(SHARED);
    }

    private static String objectKey(String filePath) {
        return filePath.substring(SHARED.length());
    }

    private DocumentObjectStorage shared() {
        DocumentObjectStorage shared = sharedStorage.getIfAvailable();
        if (shared == null) {
            throw new BusinessException("첨부 파일 저장소가 연결되어 있지 않습니다. 시스템 관리자에게 알려 주세요.");
        }
        return shared;
    }

    private void validateFile(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("파일이 비어있습니다.");
        }

        if (file.getSize() > maxFileSize) {
            throw new IllegalArgumentException("파일 크기가 제한을 초과했습니다. 최대 크기: " + maxFileSize + " bytes");
        }
    }

    private String getFileExtension(String filename) {
        if (filename == null || !filename.contains(".")) {
            return "";
        }
        return filename.substring(filename.lastIndexOf("."));
    }
}

