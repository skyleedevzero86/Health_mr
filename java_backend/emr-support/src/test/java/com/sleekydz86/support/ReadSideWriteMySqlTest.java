package com.sleekydz86.support;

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
import com.sleekydz86.support.board.entity.BoardEntity;
import com.sleekydz86.support.board.repository.BoardRepository;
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
    private BoardRepository boardRepository;
    @Autowired
    private UserRepository userRepository;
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
        return userRepository.saveAndFlush(UserEntity.builder()
                .role(RoleType.STAFF)
                .accountStatus(AccountStatus.ACTIVE)
                .loginId(LoginId.of("read" + id))
                .password(Password.fromEncrypted("encoded-password"))
                .name("담당직원")
                .gender(Gender.FEMALE)
                .email(Email.of("read" + id + "@example.com"))
                .telNum(PhoneNumber.of("010-7300-" + id))
                .build());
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
}
