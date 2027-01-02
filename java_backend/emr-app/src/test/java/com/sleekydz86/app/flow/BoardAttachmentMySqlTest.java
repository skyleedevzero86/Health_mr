package com.sleekydz86.app.flow;

import com.sleekydz86.core.testsupport.EnabledOnMySqlTarget;
import com.sleekydz86.support.board.dto.request.BoardCreateRequest;
import com.sleekydz86.support.board.service.BoardService;
import com.sleekydz86.support.board.type.BoardType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.util.FileSystemUtils;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;

@EnabledOnMySqlTarget
class BoardAttachmentMySqlTest extends ConsistencyMySqlTestSupport {

    private static final byte[] PDF = "%PDF-1.7 당직표".getBytes(StandardCharsets.UTF_8);

    @TempDir
    static Path containerDisk;

    final Map<String, byte[]> objects = new ConcurrentHashMap<>();

    @Autowired
    private BoardService boards;

    @DynamicPropertySource
    static void disk(DynamicPropertyRegistry registry) {
        registry.add("file.storage.path", () -> containerDisk.resolve("storage").toString());
        registry.add("file.storage.type", () -> "object");
    }

    @BeforeEach
    void sharedStorage() throws Exception {
        doAnswer(call -> objects.put(call.getArgument(0), call.getArgument(1))).when(documentObjectStorage).put(anyString(), any(), anyString());
        when(documentObjectStorage.get(anyString())).thenAnswer(call -> objects.get(call.<String>getArgument(0)));
        when(documentObjectStorage.exists(anyString())).thenAnswer(call -> objects.containsKey(call.<String>getArgument(0)));
        doAnswer(call -> objects.remove(call.<String>getArgument(0))).when(documentObjectStorage).delete(anyString());
    }

    private Long post() {
        return boards.createBoard(doctor(), new BoardCreateRequest(BoardType.GENERAL, null, null, "1월 당직표", "붙임 파일을 봐 주세요", null)).getBoardId();
    }

    private Long attach(Long boardId) throws Exception {
        return boards.uploadFile(boardId, doctor(), new MockMultipartFile("file", "당직표.pdf", "application/pdf", PDF)).getFileId();
    }

    private void recreateContainer() throws Exception {
        FileSystemUtils.deleteRecursively(containerDisk.resolve("storage"));
    }

    @Test
    @DisplayName("서버 컨테이너를 다시 만들어 디스크가 비어도 게시글 첨부를 그대로 내려받는다")
    void attachmentSurvivesContainerRecreation() throws Exception {
        // given
        Long fileId = attach(post());

        // when
        recreateContainer();
        byte[][] read = new byte[1][];
        Throwable thrown = catchThrowable(() -> read[0] = boards.readFile(boards.getReadableBoardFile(fileId, doctor())));

        // then
        assertThat(thrown).isNull();
        assertThat(read[0]).isEqualTo(PDF);
        assertThat(objects).hasSize(1);
    }

    @Test
    @DisplayName("전에 디스크에 올려 둔 첨부도 계속 읽히고 지우면 그 파일만 사라진다")
    void earlierDiskAttachmentStillWorks() throws Exception {
        // given
        Long kept = attach(post());
        Long old = attach(post());
        Path onDisk = Files.createDirectories(containerDisk.resolve("storage")).resolve("earlier.pdf");
        Files.write(onDisk, PDF);
        jdbc.update("UPDATE board_file SET file_path = ? WHERE file_id = ?", onDisk.toString(), old);
        int before = objects.size();

        // when
        byte[] read = boards.readFile(boards.getReadableBoardFile(old, doctor()));
        boards.deleteFile(old, doctor());

        // then
        assertThat(read).isEqualTo(PDF);
        assertThat(onDisk).doesNotExist();
        assertThat(objects).hasSize(before);
        assertThat(boards.readFile(boards.getReadableBoardFile(kept, doctor()))).isEqualTo(PDF);
    }

    @Test
    @DisplayName("디스크에만 있던 옛 첨부는 공용 저장소로 옮겨 두면 컨테이너를 다시 만든 뒤에도 내려받고 옮기지 않은 첨부는 사라진다")
    void onlyMovedDiskAttachmentSurvivesRecreation() throws Exception {
        // given
        Long moved = attach(post());
        Long forgotten = attach(post());
        Files.createDirectories(containerDisk.resolve("storage"));
        String earlier = java.util.UUID.randomUUID() + "-";
        for (Long file : java.util.List.of(moved, forgotten)) {
            Path onDisk = containerDisk.resolve("storage").resolve(earlier + file + ".pdf");
            Files.write(onDisk, PDF);
            jdbc.update("UPDATE board_file SET file_path = ? WHERE file_id = ?", onDisk.toString(), file);
        }
        documentObjectStorage.put("attachments/" + earlier + moved + ".pdf", PDF, "application/pdf");

        // when
        recreateContainer();
        byte[] read = boards.readFile(boards.getReadableBoardFile(moved, doctor()));
        Throwable gone = catchThrowable(() -> boards.readFile(boards.getReadableBoardFile(forgotten, doctor())));

        // then
        assertThat(read).isEqualTo(PDF);
        assertThat(gone).isNotNull();
    }

    @Test
    @DisplayName("저장소에 올리지 못하면 첨부가 됐다고 답하지 않고 첨부 기록도 디스크 파일도 남지 않는다")
    void failedUploadLeavesNothing() throws Exception {
        // given
        Long boardId = post();
        doAnswer(call -> {
            throw new com.sleekydz86.core.common.exception.custom.BusinessException("문서 파일을 저장하지 못했습니다.");
        }).when(documentObjectStorage).put(anyString(), any(), anyString());

        // when
        Throwable thrown = catchThrowable(() -> attach(boardId));

        // then
        assertThat(thrown).hasMessageContaining("저장하지 못했습니다");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM board_file WHERE board_id = ?", Long.class, boardId)).isZero();
        try (Stream<Path> files = Files.walk(containerDisk)) {
            assertThat(files.filter(Files::isRegularFile)).isEmpty();
        }
    }
}
