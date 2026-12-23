package com.sleekydz86.support;

import com.sleekydz86.domain.user.repository.UserInstitutionRepository;
import com.sleekydz86.domain.user.entity.UserInstitution;
import com.sleekydz86.domain.institution.repository.InstitutionRepository;
import com.sleekydz86.domain.institution.entity.InstitutionEntity;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.core.testsupport.EnabledOnMySqlTarget;
import com.sleekydz86.core.testsupport.MySqlTarget;
import com.sleekydz86.domain.common.valueobject.Email;
import com.sleekydz86.domain.common.valueobject.LoginId;
import com.sleekydz86.domain.common.valueobject.Password;
import com.sleekydz86.domain.common.valueobject.PhoneNumber;
import com.sleekydz86.domain.message.dto.MessageSendRequest;
import com.sleekydz86.domain.message.service.MessageService;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.domain.user.type.AccountStatus;
import com.sleekydz86.domain.user.type.Gender;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.support.board.dto.request.BoardUpdateRequest;
import com.sleekydz86.support.board.dto.request.CommentCreateRequest;
import com.sleekydz86.support.board.entity.BoardEntity;
import com.sleekydz86.support.board.repository.BoardRepository;
import com.sleekydz86.support.board.service.BoardCommentService;
import com.sleekydz86.support.board.service.BoardService;
import com.sleekydz86.support.board.type.BoardType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import javax.sql.DataSource;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(classes = EmrSupportApplicationTests.TestApp.class)
@ActiveProfiles("test")
@EnabledOnMySqlTarget
class ReadSideWriteMySqlTest {

    private static final String HOME = "T001";
    private static int sequence = 7000;

    static final MySqlTarget MYSQL = MySqlTarget.of("mysql:8.4");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.mysql.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.mysql.jdbc-url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.mysql.username", MYSQL::getUsername);
        registry.add("spring.datasource.mysql.password", MYSQL::getPassword);
        registry.add("spring.datasource.mysql.driver-class-name", MYSQL::getDriverClassName);
        registry.add("spring.jpa.properties.hibernate.dialect", () -> "org.hibernate.dialect.MySQLDialect");
        registry.add("spring.jpa.properties.hibernate.globally_quoted_identifiers", () -> "false");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "create-drop");
    }

    @Autowired
    private MessageService messageService;
    @Autowired
    private BoardService boardService;
    @Autowired
    private BoardCommentService boardCommentService;
    @Autowired
    private BoardRepository boardRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private InstitutionRepository institutionRepository;
    @Autowired
    private UserInstitutionRepository userInstitutionRepository;
    @Autowired
    @Qualifier("mysqlDataSource")
    private DataSource dataSource;

    @BeforeEach
    void enter() {
        TenantContext.clear();
        TenantContext.setTenantIds(List.of(HOME));
        TenantContext.setTenantId(HOME);
    }

    @AfterEach
    void leave() {
        TenantContext.clear();
    }

    private UserEntity staff() {
        int id = sequence++;
        UserEntity user = userRepository.saveAndFlush(UserEntity.builder()
                .role(RoleType.STAFF)
                .accountStatus(AccountStatus.ACTIVE)
                .loginId(LoginId.of("read" + id))
                .password(Password.fromEncrypted("encoded-password"))
                .name("담당직원")
                .gender(Gender.FEMALE)
                .email(Email.of("read" + id + "@example.com"))
                .telNum(PhoneNumber.of("010-7300-" + id))
                .build());
        InstitutionEntity home = institutionRepository.findByInstitutionCode(HOME)
                .orElseGet(() -> institutionRepository.saveAndFlush(InstitutionEntity.builder()
                        .institutionCode(HOME).institutionName("새봄병원").build()));
        userInstitutionRepository.saveAndFlush(UserInstitution.builder()
                .user(user).institution(home).isPrimary(true).build());
        return user;
    }

    private long count(String sql, Object... args) {
        Long found = new JdbcTemplate(dataSource).queryForObject(sql, Long.class, args);
        return found == null ? 0 : found;
    }

    @Test
    @DisplayName("받은 사람이 안 읽은 메시지를 열면 실제 MySQL에 읽음 기록이 한 줄 남고 다시 열어도 늘지 않는다")
    void openingUnreadMessagePersistsReadMark() {
        // given
        Long sender = staff().getId();
        Long receiver = staff().getId();
        Long messageId = messageService.sendMessage(sender, new MessageSendRequest(receiver, "근무 안내", "본문"))
                .getMessageId();

        // when
        messageService.getMessage(messageId, receiver);
        messageService.getMessage(messageId, receiver);

        // then
        assertThat(count("SELECT COUNT(*) FROM message_read WHERE message_id = ?", messageId)).isEqualTo(1L);
    }

    @Test
    @DisplayName("게시글을 두 번 열면 실제 MySQL에 조회수는 2가 되고 본 사람 기록은 한 줄만 남는다")
    void openingBoardPersistsViewCount() {
        // given
        UserEntity author = staff();
        Long reader = staff().getId();
        BoardEntity board = BoardEntity.builder().author(author).boardType(BoardType.GENERAL)
                .title("병동 운영 안내").content("본문").build();
        board.setInttCd(HOME);
        Long boardId = boardRepository.saveAndFlush(board).getBoardId();

        // when
        boardService.getBoard(boardId, reader);
        boardService.getBoard(boardId, reader);

        // then
        assertThat(count("SELECT view_count FROM board WHERE board_id = ?", boardId)).isEqualTo(2L);
        assertThat(count("SELECT COUNT(*) FROM board_view WHERE board_id = ?", boardId)).isEqualTo(1L);
    }

    private int runTogether(int threads, Callable<?> action) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> results = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            results.add(pool.submit(() -> {
                enter();
                start.await();
                try {
                    return action.call();
                } finally {
                    TenantContext.clear();
                }
            }));
        }
        start.countDown();
        int success = 0;
        for (Future<?> result : results) {
            result.get(30, TimeUnit.SECONDS);
            success++;
        }
        pool.shutdown();
        return success;
    }

    @Test
    @DisplayName("같은 사람이 게시글을 동시에 여덟 번 열어도 모두 성공하고 조회수는 8이며 본 사람 기록은 한 줄이다")
    void concurrentBoardOpensAreAllCounted() throws Exception {
        // given
        UserEntity author = staff();
        Long reader = staff().getId();
        BoardEntity board = BoardEntity.builder().author(author).boardType(BoardType.GENERAL)
                .title("근무표 공유").content("본문").build();
        board.setInttCd(HOME);
        Long boardId = boardRepository.saveAndFlush(board).getBoardId();

        // when
        int success = runTogether(8, () -> boardService.getBoard(boardId, reader));

        // then
        assertThat(success).isEqualTo(8);
        assertThat(count("SELECT view_count FROM board WHERE board_id = ?", boardId)).isEqualTo(8L);
        assertThat(count("SELECT COUNT(*) FROM board_view WHERE board_id = ?", boardId)).isEqualTo(1L);
    }

    @Test
    @DisplayName("받은 사람이 메시지를 동시에 여덟 번 열어도 모두 성공하고 읽음 기록은 한 줄이다")
    void concurrentMessageOpensLeaveOneReadMark() throws Exception {
        // given
        Long sender = staff().getId();
        Long receiver = staff().getId();
        Long messageId = messageService.sendMessage(sender, new MessageSendRequest(receiver, "근무 안내", "본문"))
                .getMessageId();

        // when
        int success = runTogether(8, () -> messageService.getMessage(messageId, receiver));

        // then
        assertThat(success).isEqualTo(8);
        assertThat(count("SELECT COUNT(*) FROM message_read WHERE message_id = ?", messageId)).isEqualTo(1L);
        assertThat(count("SELECT COUNT(*) FROM message WHERE message_id = ? AND status = 'READ'", messageId)).isEqualTo(1L);
    }

    private Long savedBoard(UserEntity author) {
        BoardEntity board = BoardEntity.builder().author(author).boardType(BoardType.GENERAL)
                .title("근무표 공유").content("본문").build();
        board.setInttCd(HOME);
        return boardRepository.saveAndFlush(board).getBoardId();
    }

    private List<Throwable> failuresTogether(List<Callable<?>> actions) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(actions.size());
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> results = new ArrayList<>();
        for (Callable<?> action : actions) {
            results.add(pool.submit(() -> {
                enter();
                start.await();
                try {
                    return action.call();
                } finally {
                    TenantContext.clear();
                }
            }));
        }
        start.countDown();
        List<Throwable> failures = new ArrayList<>();
        for (Future<?> result : results) {
            try {
                result.get(60, TimeUnit.SECONDS);
            } catch (ExecutionException e) {
                failures.add(e.getCause());
            }
        }
        pool.shutdown();
        return failures;
    }

    @Test
    @DisplayName("새 게시글 여덟 개를 동시에 처음 여는 일을 서른 번 되풀이해도 교착 없이 모두 성공하고 기록이 남는다")
    void firstOpensOfDifferentBoardsDoNotDeadlock() throws Exception {
        // given
        UserEntity author = staff();
        Long reader = staff().getId();
        List<Throwable> failures = new ArrayList<>();
        List<Long> boards = new ArrayList<>();

        // when
        for (int round = 0; round < 30; round++) {
            List<Callable<?>> opens = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                Long boardId = savedBoard(author);
                boards.add(boardId);
                opens.add(() -> boardService.getBoard(boardId, reader));
            }
            failures.addAll(failuresTogether(opens));
        }

        // then
        assertThat(failures).isEmpty();
        assertThat(count("SELECT COUNT(*) FROM board_view WHERE user_id = ?", reader)).isEqualTo(boards.size());
    }

    @Test
    @DisplayName("같은 게시글에 댓글 쓰기와 열기가 겹치는 일을 서른 번 되풀이해도 교착 없이 조회수와 댓글 수가 모두 맞는다")
    void commentsAndOpensOnSameBoardDoNotDeadlock() throws Exception {
        // given
        UserEntity author = staff();
        Long reader = staff().getId();
        Long boardId = savedBoard(author);
        List<Throwable> failures = new ArrayList<>();

        // when
        for (int round = 0; round < 30; round++) {
            List<Callable<?>> actions = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                actions.add(() -> boardService.getBoard(boardId, reader));
                actions.add(() -> boardCommentService.createComment(boardId, reader, new CommentCreateRequest("확인했습니다", null)));
            }
            failures.addAll(failuresTogether(actions));
        }

        // then
        assertThat(failures).isEmpty();
        assertThat(count("SELECT view_count FROM board WHERE board_id = ?", boardId)).isEqualTo(120L);
        assertThat(count("SELECT comment_count FROM board WHERE board_id = ?", boardId)).isEqualTo(120L);
    }

    @Test
    @DisplayName("여덟 명이 같은 게시글에 좋아요를 누르며 동시에 열어도 교착 없이 좋아요 수와 조회수가 모두 맞는다")
    void likesAndOpensOnSameBoardDoNotDeadlock() throws Exception {
        // given
        UserEntity author = staff();
        List<Long> boards = new ArrayList<>();
        List<Long> readers = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            readers.add(staff().getId());
        }
        List<Throwable> failures = new ArrayList<>();

        // when
        for (int round = 0; round < 15; round++) {
            Long boardId = savedBoard(author);
            boards.add(boardId);
            List<Callable<?>> actions = new ArrayList<>();
            for (Long reader : readers) {
                actions.add(() -> boardService.getBoard(boardId, reader));
                actions.add(() -> {
                    boardService.toggleLike(boardId, reader);
                    return null;
                });
            }
            failures.addAll(failuresTogether(actions));
        }

        // then
        assertThat(failures).isEmpty();
        for (Long boardId : boards) {
            assertThat(count("SELECT like_count FROM board WHERE board_id = ?", boardId)).isEqualTo(8L);
            assertThat(count("SELECT view_count FROM board WHERE board_id = ?", boardId)).isEqualTo(8L);
        }
    }

    @Test
    @DisplayName("같은 댓글을 동시에 네 번 지우면 한 번만 성공하고 댓글 수는 하나만 준다")
    void concurrentCommentDeletesCountOnce() throws Exception {
        // given
        UserEntity author = staff();
        Long writer = staff().getId();
        Long boardId = savedBoard(author);
        boardCommentService.createComment(boardId, writer, new CommentCreateRequest("남는 댓글", null));
        Long commentId = boardCommentService.createComment(boardId, writer, new CommentCreateRequest("지울 댓글", null))
                .getCommentId();
        List<Callable<?>> deletes = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            deletes.add(() -> {
                boardCommentService.deleteComment(commentId, writer);
                return null;
            });
        }

        // when
        List<Throwable> failures = failuresTogether(deletes);

        // then
        assertThat(failures).hasSize(3).allMatch(failure -> failure instanceof NotFoundException);
        assertThat(count("SELECT comment_count FROM board WHERE board_id = ?", boardId)).isEqualTo(1L);
    }

    @Test
    @DisplayName("작성자가 해시태그까지 고치는 동안 여럿이 열어도 교착 없이 조회수가 모두 맞는다")
    void updatesAndOpensOnSameBoardDoNotDeadlock() throws Exception {
        // given
        UserEntity author = staff();
        Long reader = staff().getId();
        Long boardId = savedBoard(author);
        List<Throwable> failures = new ArrayList<>();

        // when
        for (int round = 0; round < 30; round++) {
            int turn = round;
            List<Callable<?>> actions = new ArrayList<>();
            for (int i = 0; i < 5; i++) {
                actions.add(() -> boardService.getBoard(boardId, reader));
            }
            actions.add(() -> boardService.updateBoard(boardId, author.getId(),
                    new BoardUpdateRequest("근무표 " + turn, "본문 " + turn, List.of("#근무", "#병동"))));
            failures.addAll(failuresTogether(actions));
        }

        // then
        assertThat(failures).isEmpty();
        assertThat(count("SELECT view_count FROM board WHERE board_id = ?", boardId)).isEqualTo(150L);
        assertThat(count("SELECT COUNT(*) FROM board WHERE board_id = ? AND title = '근무표 29'", boardId)).isEqualTo(1L);
    }

    @Test
    @DisplayName("게시글 삭제와 댓글 쓰기가 겹쳐도 글은 지워진 채로 남고 댓글 수는 실제 댓글과 같다")
    void deleteOverlappingCommentsStaysDeleted() throws Exception {
        // given
        UserEntity author = staff();
        Long writer = staff().getId();
        List<Long> boards = new ArrayList<>();
        List<Throwable> failures = new ArrayList<>();

        // when
        for (int round = 0; round < 20; round++) {
            Long boardId = savedBoard(author);
            boards.add(boardId);
            List<Callable<?>> actions = new ArrayList<>();
            for (int i = 0; i < 5; i++) {
                actions.add(() -> boardCommentService.createComment(boardId, writer, new CommentCreateRequest("확인", null)));
            }
            actions.add(() -> {
                boardService.deleteBoard(boardId, author.getId());
                return null;
            });
            failures.addAll(failuresTogether(actions));
        }

        // then
        assertThat(failures).allMatch(failure -> failure instanceof NotFoundException);
        for (Long boardId : boards) {
            assertThat(count("SELECT COUNT(*) FROM board WHERE board_id = ? AND deleted = 1", boardId)).isEqualTo(1L);
            assertThat(count("SELECT comment_count FROM board WHERE board_id = ?", boardId))
                    .isEqualTo(count("SELECT COUNT(*) FROM board_comment WHERE board_id = ?", boardId));
        }
    }
}
