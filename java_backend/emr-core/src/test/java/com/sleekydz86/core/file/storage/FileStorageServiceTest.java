package com.sleekydz86.core.file.storage;

import com.sleekydz86.core.common.exception.custom.BusinessException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.util.FileSystemUtils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

class FileStorageServiceTest {

    private static final byte[] CONTENT = "%PDF-1.7 당직표".getBytes(StandardCharsets.UTF_8);

    private final Map<String, byte[]> objects = new HashMap<>();
    private boolean broken;
    private final Path relative = Path.of("build", "attachment-" + UUID.randomUUID());

    @TempDir
    Path disk;

    @AfterEach
    void removeRelative() throws IOException {
        FileSystemUtils.deleteRecursively(relative);
    }

    private FileStorageService service(boolean shared, String path) {
        return service(shared, shared ? "object" : "disk", path);
    }

    private FileStorageService service(boolean shared, String type, String path) {
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        if (shared) {
            beans.addBean("documentObjectStorage", new MemoryStorage());
        }
        FileStorageService service = new FileStorageService(beans.getBeanProvider(DocumentObjectStorage.class));
        ReflectionTestUtils.setField(service, "storagePath", path);
        ReflectionTestUtils.setField(service, "storageType", type);
        ReflectionTestUtils.setField(service, "maxFileSize", 1024L);
        return service;
    }

    private static MockMultipartFile file() {
        return new MockMultipartFile("file", "당직표.pdf", "application/pdf", CONTENT);
    }

    @Test
    @DisplayName("공용 저장소가 있으면 거기에만 저장하고 읽기와 지우기도 거기에서 한다")
    void usesSharedStorage() throws IOException {
        // given
        FileStorageService service = service(true, disk.resolve("storage").toString());

        // when
        String saved = service.saveFile(file());
        byte[] read = service.readFile(saved);
        boolean before = service.exists(saved);
        service.deleteFile(saved);

        // then
        assertThat(saved).startsWith("object:attachments/").endsWith(".pdf");
        assertThat(read).isEqualTo(CONTENT);
        assertThat(before).isTrue();
        assertThat(service.exists(saved)).isFalse();
        assertThat(objects).isEmpty();
        assertThat(disk).isEmptyDirectory();
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    @DisplayName("예전 방식으로 디스크에 저장한 첨부는 공용 저장소를 켠 뒤에도 같은 경로로 읽고 지운다")
    void earlierDiskPathsKeepWorking(boolean absolute) throws IOException {
        // given
        String path = absolute ? disk.resolve("storage").toString() : "./" + relative.toString().replace('\\', '/');
        String earlier = service(false, path).saveFile(file());
        FileStorageService service = service(true, path);

        // when
        byte[] read = service.readFile(earlier);
        boolean before = service.exists(earlier);
        service.deleteFile(earlier);

        // then
        assertThat(Path.of(earlier).isAbsolute()).isEqualTo(absolute);
        assertThat(read).isEqualTo(CONTENT);
        assertThat(before).isTrue();
        assertThat(Files.exists(Path.of(earlier))).isFalse();
        assertThat(objects).isEmpty();
    }

    @Test
    @DisplayName("디스크가 사라진 예전 첨부는 공용 저장소로 옮겨 두었으면 기록을 바꾸지 않아도 읽고 지우며 옮기지 않았으면 없다고 답한다")
    void movedDiskAttachmentIsFoundInSharedStorage() throws IOException {
        // given
        String path = disk.resolve("storage").toString();
        String moved = service(false, path).saveFile(file());
        String lost = service(false, path).saveFile(file());
        String onWindows = "storage\\0f0e.pdf";
        objects.put("attachments/" + Path.of(moved).getFileName(), CONTENT);
        objects.put("attachments/0f0e.pdf", CONTENT);
        FileSystemUtils.deleteRecursively(disk.resolve("storage"));
        FileStorageService service = service(true, path);

        // when
        byte[] read = service.readFile(moved);
        boolean kept = service.exists(moved);
        Throwable gone = catchThrowable(() -> service.readFile(lost));
        service.deleteFile(moved);

        // then
        assertThat(read).isEqualTo(CONTENT);
        assertThat(kept).isTrue();
        assertThat(gone).isInstanceOf(IOException.class);
        assertThat(service.exists(lost)).isFalse();
        assertThat(service.exists(moved)).isFalse();
        assertThat(service.readFile(onWindows)).isEqualTo(CONTENT);
    }

    @Test
    @DisplayName("디스크에도 있고 공용 저장소에도 복사해 둔 첨부를 지우면 두 곳에서 모두 사라진다")
    void deletingMovedAttachmentRemovesBothCopies() throws IOException {
        // given
        String path = disk.resolve("storage").toString();
        String saved = service(false, path).saveFile(file());
        objects.put("attachments/" + Path.of(saved).getFileName(), CONTENT);

        // when
        service(true, path).deleteFile(saved);

        // then
        assertThat(Path.of(saved)).doesNotExist();
        assertThat(objects).isEmpty();
    }

    @Test
    @DisplayName("공용 저장소가 답하지 않을 때 첨부를 지우려 하면 실패로 알리고 디스크의 파일도 그대로 남는다")
    void failedDeletionKeepsDiskFile() throws IOException {
        // given
        String path = disk.resolve("storage").toString();
        String saved = service(false, path).saveFile(file());
        broken = true;

        // when
        Throwable refused = org.assertj.core.api.Assertions.catchThrowable(() -> service(true, path).deleteFile(saved));

        // then
        assertThat(refused).isInstanceOf(IllegalStateException.class);
        assertThat(Path.of(saved)).hasBinaryContent(CONTENT);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    @DisplayName("첨부 저장 위치를 바꾸지 않으면 문서 저장소 설정이 있든 없든 예전처럼 디스크에 저장한다")
    void keepsDiskUnlessTold(boolean documentStorage) throws IOException {
        // given
        FileStorageService service = service(documentStorage, "disk", disk.resolve("storage").toString());

        // when
        String saved = service.saveFile(file());

        // then
        assertThat(Path.of(saved)).hasBinaryContent(CONTENT);
        assertThat(service.readFile(saved)).isEqualTo(CONTENT);
        assertThat(objects).isEmpty();
    }

    @Test
    @DisplayName("공용 저장소를 쓰라고 했는데 연결이 없으면 디스크에 몰래 저장하지 않고 알리며 모르는 저장 위치로는 켜지지 않는다")
    void neverFallsBackToDisk() {
        // given
        FileStorageService missing = service(false, "object", disk.toString());
        FileStorageService mistyped = service(true, "minio", disk.toString());

        // when
        Throwable refused = catchThrowable(() -> missing.saveFile(file()));
        Throwable starting = catchThrowable(mistyped::requireKnownType);

        // then
        assertThat(refused).isInstanceOf(BusinessException.class).hasMessageContaining("저장소가 연결되어 있지 않습니다");
        assertThat(disk).isEmptyDirectory();
        assertThat(starting).hasMessageContaining("disk 나 object");
    }

    @Test
    @DisplayName("공용 저장소에 올린 첨부가 있는데 설정이 빠지면 없는 파일이라고 하지 않고 연결이 안 됐다고 알린다")
    void tellsWhenSharedStorageIsMissing() throws IOException {
        // given
        String saved = service(true, disk.toString()).saveFile(file());
        FileStorageService service = service(false, disk.toString());

        // when
        Throwable read = catchThrowable(() -> service.readFile(saved));
        Throwable deleted = catchThrowable(() -> service.deleteFile(saved));

        // then
        assertThat(read).isInstanceOf(BusinessException.class).hasMessageContaining("저장소가 연결되어 있지 않습니다");
        assertThat(deleted).isInstanceOf(BusinessException.class);
        assertThat(objects).hasSize(1);
    }

    private final class MemoryStorage implements DocumentObjectStorage {

        @Override
        public void put(String objectKey, byte[] content, String contentType) {
            objects.put(objectKey, content);
        }

        @Override
        public byte[] get(String objectKey) {
            return objects.get(objectKey);
        }

        @Override
        public boolean exists(String objectKey) {
            if (broken) {
                throw new IllegalStateException("저장소가 답하지 않음");
            }
            return objects.containsKey(objectKey);
        }

        @Override
        public void delete(String objectKey) {
            objects.remove(objectKey);
        }
    }
}
