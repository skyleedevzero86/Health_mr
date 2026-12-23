package com.sleekydz86.support;

import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.common.valueobject.Email;
import com.sleekydz86.domain.common.valueobject.LoginId;
import com.sleekydz86.domain.common.valueobject.Password;
import com.sleekydz86.domain.common.valueobject.PhoneNumber;
import com.sleekydz86.domain.department.entity.DepartmentEntity;
import com.sleekydz86.domain.department.repository.DepartmentRepository;
import com.sleekydz86.domain.department.type.DepartmentType;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.domain.user.type.AccountStatus;
import com.sleekydz86.domain.user.type.Gender;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.support.board.dto.request.BoardCreateRequest;
import com.sleekydz86.support.board.dto.request.CommentCreateRequest;
import com.sleekydz86.support.board.dto.response.BoardListResponse;
import com.sleekydz86.support.board.dto.response.BoardResponse;
import com.sleekydz86.support.board.dto.response.BoardStatisticsResponse;
import com.sleekydz86.support.board.entity.BoardEntity;
import com.sleekydz86.support.board.entity.BoardFileEntity;
import com.sleekydz86.support.board.repository.BoardFileRepository;
import com.sleekydz86.support.board.repository.BoardRepository;
import com.sleekydz86.support.board.service.BoardCommentService;
import com.sleekydz86.support.board.service.BoardService;
import com.sleekydz86.support.board.type.BoardType;
import com.sleekydz86.support.board.type.NoticeType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

@SpringBootTest(classes = EmrSupportApplicationTests.TestApp.class, properties = {
        "spring.datasource.mysql.jdbc-url=jdbc:h2:mem:emr_support_board_scope;MODE=MySQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;NON_KEYWORDS=USER,VALUE,KEY,YEAR;INIT=CREATE DOMAIN IF NOT EXISTS \"TEXT\" AS CLOB",
        "spring.datasource.mysql.url=jdbc:h2:mem:emr_support_board_scope;MODE=MySQL;DB_CLOSE_DELAY=-1;DB_CLOSE_ON_EXIT=FALSE;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;NON_KEYWORDS=USER,VALUE,KEY,YEAR;INIT=CREATE DOMAIN IF NOT EXISTS \"TEXT\" AS CLOB"
})
@ActiveProfiles("test")
@Transactional
class BoardInstitutionScopeH2Test {

    private static final AtomicInteger SEQ = new AtomicInteger(500);

    @Autowired BoardService boardService;
    @Autowired com.sleekydz86.support.board.service.BoardStatisticsService boardStatisticsService;
    @Autowired BoardCommentService boardCommentService;
    @Autowired BoardRepository boardRepository;
    @Autowired BoardFileRepository boardFileRepository;
    @Autowired UserRepository userRepository;
    @Autowired DepartmentRepository departmentRepository;

    DepartmentEntity wardA;
    DepartmentEntity wardB;
    UserEntity staffA;
    UserEntity staffB;
    UserEntity otherInstitutionStaff;
    UserEntity admin;
    BoardEntity general1;
    BoardEntity general2;
    BoardEntity sharedNotice;
    BoardEntity otherNotice;
    BoardEntity deptA;
    BoardEntity deptB;
    BoardEntity legacyGeneral;
    BoardEntity percentTitle;
    BoardEntity thousandTitle;

    @BeforeEach
    void setUp() {
        TenantContext.clear();
        wardA = departmentRepository.saveAndFlush(department("WA"));
        wardB = departmentRepository.saveAndFlush(department("WB"));
        staffA = user(RoleType.STAFF, wardA);
        staffB = user(RoleType.STAFF, wardB);
        otherInstitutionStaff = user(RoleType.STAFF, wardA);
        admin = user(RoleType.ADMIN, null);

        general1 = board(staffA, null, BoardType.GENERAL, "병동 운영 안내", "T001");
        general2 = board(otherInstitutionStaff, null, BoardType.GENERAL, "병동 운영 공유", "T002");
        sharedNotice = board(admin, null, BoardType.NOTICE, "연말 진료 일정", null);
        otherNotice = board(admin, null, BoardType.NOTICE, "기관 행사 일정", "T002");
        deptA = board(staffA, wardA, BoardType.DEPARTMENT, "부서 근무표", "T001");
        deptB = board(staffB, wardB, BoardType.DEPARTMENT, "부서 근무표 변경", "T001");
        legacyGeneral = board(staffA, null, BoardType.GENERAL, "이전 운영 기록", null);
        percentTitle = board(staffA, null, BoardType.GENERAL, "주차 100% 할인 안내", "T001");
        thousandTitle = board(staffA, null, BoardType.GENERAL, "주차 1000원 할인 안내", "T001");
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    private void actAs(String institution) {
        TenantContext.clear();
        if (institution != null) {
            TenantContext.setTenantIds(List.of(institution));
            TenantContext.setTenantId(institution);
        }
    }

    private void actAsAdmin() {
        TenantContext.clear();
        TenantContext.setAdmin(true);
    }

    private List<Long> ids(BoardListResponse response) {
        return response.getBoards().stream().map(BoardResponse::getBoardId).toList();
    }

    private BoardListResponse list(BoardType type, Long departmentId, String keyword, UserEntity user) {
        return boardService.getBoards(type, departmentId, keyword, PageRequest.of(0, 50), user.getId());
    }

    @Test
    @DisplayName("저장소 전체 조회에는 다른 기관 글이 실제로 있어 범위 조건이 걸러야 하는 상황이다")
    void dataContainsOtherInstitutionRows() {
        // when
        List<Long> all = boardRepository.findAll().stream().map(BoardEntity::getBoardId).toList();

        // then
        assertThat(all).contains(general2.getBoardId(), otherNotice.getBoardId(), legacyGeneral.getBoardId());
    }

    @Test
    @DisplayName("게시판 통계는 보이는 글만 세고 다른 기관 글 제목이 나오지 않는다")
    void statisticsAreScoped() {
        // given
        general1.increaseViewCount();
        boardRepository.flush();
        actAs("T002");

        // when
        BoardStatisticsResponse stats = boardStatisticsService.getMonthlyStatistics(
                java.time.LocalDate.now().getYear(), java.time.LocalDate.now().getMonthValue(), otherInstitutionStaff.getId());

        // then
        assertThat(stats.getTotalBoards()).isEqualTo(3L);
        assertThat(stats.getMostViewedBoardId()).isNotEqualTo(general1.getBoardId());
    }

    @Test
    @DisplayName("관리자 통계는 고른 병원 글과 공통 공지만 센다")
    void adminStatisticsDoNotBypass() {
        // given
        actAsAdmin();
        TenantContext.setTenantIds(List.of("T002"));
        TenantContext.setTenantId("T002");

        // when
        BoardStatisticsResponse stats = boardStatisticsService.getAdminStatistics(null, null, admin.getId());

        // then
        assertThat(stats.getTotalBoards()).isEqualTo(3L);
    }

    @Test
    @DisplayName("알림 공지는 공통 공지와 자기 기관 공지만 나온다")
    void alertNoticesAreScoped() {
        // given
        BoardEntity alertOther = BoardEntity.builder().author(admin).boardType(BoardType.NOTICE)
                .noticeType(NoticeType.ALERT).title("기관 긴급 안내").content("본문").build();
        alertOther.setInttCd("T002");
        alertOther = boardRepository.saveAndFlush(alertOther);
        BoardEntity alertShared = BoardEntity.builder().author(admin).boardType(BoardType.NOTICE)
                .noticeType(NoticeType.ALERT).title("전체 긴급 안내").content("본문").build();
        alertShared = boardRepository.saveAndFlush(alertShared);
        actAs("T001");

        // when
        List<Long> alerts = boardService.getAlertNotices().stream().map(BoardResponse::getBoardId).toList();

        // then
        assertThat(alerts).contains(alertShared.getBoardId()).doesNotContain(alertOther.getBoardId());
    }

    @Test
    @DisplayName("느낌표와 밑줄도 글자로 찾는다")
    void escapeCharacterIsLiteral() {
        // given
        BoardEntity bang = board(staffA, null, BoardType.GENERAL, "점검 완료! 확인", "T001");
        board(staffA, null, BoardType.GENERAL, "점검 완료 확인", "T001");
        BoardEntity underscore = board(staffA, null, BoardType.GENERAL, "코드 A_B 안내", "T001");
        board(staffA, null, BoardType.GENERAL, "코드 AXB 안내", "T001");
        actAs("T001");

        // when
        List<Long> bangIds = ids(list(null, null, "완료!", staffA));
        List<Long> underscoreIds = ids(list(null, null, "A_B", staffA));

        // then
        assertThat(bangIds).containsExactly(bang.getBoardId());
        assertThat(underscoreIds).containsExactly(underscore.getBoardId());
    }

    @Test
    @DisplayName("부서가 없는 직원은 부서 게시판을 못 보고 관리자는 부서 번호로 거를 수 있다")
    void departmentlessStaffAndAdminFilter() {
        // given
        UserEntity noDept = user(RoleType.STAFF, null);
        actAs("T001");

        // when
        List<Long> noDeptIds = ids(list(BoardType.DEPARTMENT, null, null, noDept));
        Throwable forbidden = catchThrowable(() -> list(BoardType.DEPARTMENT, wardA.getId(), null, noDept));
        List<Long> adminIds = ids(list(BoardType.DEPARTMENT, wardB.getId(), null, admin));

        // then
        assertThat(noDeptIds).isEmpty();
        assertThat(forbidden).isInstanceOf(ForbiddenException.class);
        assertThat(adminIds).containsExactly(deptB.getBoardId());
    }

    @Test
    @DisplayName("기관 직원 목록에는 자기 기관 글과 공통 공지와 자기 부서 글만 있고 전체 건수도 같다")
    void staffSeesOwnInstitutionAndOwnDepartment() {
        // given
        actAs("T001");

        // when
        BoardListResponse response = list(null, null, null, staffA);

        // then
        assertThat(ids(response)).containsExactlyInAnyOrder(
                general1.getBoardId(), sharedNotice.getBoardId(), deptA.getBoardId(),
                percentTitle.getBoardId(), thousandTitle.getBoardId());
        assertThat(response.getTotalCount()).isEqualTo(5L);
    }

    @Test
    @DisplayName("다른 기관 직원의 검색 결과와 건수에 이 기관 글이 들어가지 않는다")
    void searchIsScopedToInstitution() {
        // given
        actAs("T002");

        // when
        BoardListResponse response = list(null, null, "운영", otherInstitutionStaff);

        // then
        assertThat(ids(response)).containsExactly(general2.getBoardId());
        assertThat(response.getTotalCount()).isEqualTo(1L);
    }

    @Test
    @DisplayName("부서 게시판 목록은 자기 부서만 보이고 다른 부서를 요청하면 403 이다")
    void departmentListMatchesDetailPermission() {
        // given
        actAs("T001");

        // when
        List<Long> ownIds = ids(list(BoardType.DEPARTMENT, null, null, staffB));
        List<Long> filteredIds = ids(list(BoardType.DEPARTMENT, wardB.getId(), null, staffB));
        Throwable listForbidden = catchThrowable(() -> list(BoardType.DEPARTMENT, wardA.getId(), null, staffB));
        Throwable detailForbidden = catchThrowable(() -> boardService.getBoard(deptA.getBoardId(), staffB.getId()));

        // then
        assertThat(ownIds).containsExactly(deptB.getBoardId());
        assertThat(filteredIds).containsExactly(deptB.getBoardId());
        assertThat(listForbidden).isInstanceOf(ForbiddenException.class);
        assertThat(detailForbidden).isInstanceOf(ForbiddenException.class);
    }

    @Test
    @DisplayName("퍼센트 문자는 와일드카드가 아니라 글자로 찾는다")
    void percentIsLiteral() {
        // given
        actAs("T001");

        // when
        List<Long> result = ids(list(null, null, "100%", staffA));

        // then
        assertThat(result).containsExactly(percentTitle.getBoardId());
    }

    @Test
    @DisplayName("현재 기관이 없는 관리자는 공통 공지만 보고 기관 글 상세는 404 이다")
    void adminDoesNotBypassInstitution() {
        // given
        actAsAdmin();

        // when
        List<Long> adminIds = ids(list(null, null, null, admin));
        Throwable boardNotFound = catchThrowable(() -> boardService.getBoard(general1.getBoardId(), admin.getId()));
        var sharedViewers = boardService.getBoardViewers(sharedNotice.getBoardId(), admin.getId());
        Throwable viewersNotFound = catchThrowable(() -> boardService.getBoardViewers(otherNotice.getBoardId(), admin.getId()));

        // then
        assertThat(adminIds).containsExactly(sharedNotice.getBoardId());
        assertThat(boardNotFound).isInstanceOf(NotFoundException.class);
        assertThat(sharedViewers).isEmpty();
        assertThat(viewersNotFound).isInstanceOf(NotFoundException.class);
    }

    @Test
    @DisplayName("다른 기관 글의 상세 댓글 좋아요 첨부는 모두 404 이다")
    void crossInstitutionSingleAccessIsHidden() {
        // given
        actAs("T002");
        Long target = general1.getBoardId();
        Long user = otherInstitutionStaff.getId();
        BoardFileEntity file = boardFileRepository.saveAndFlush(BoardFileEntity.builder()
                .board(general1).originalFilename("schedule.pdf").savedFilename("s1.pdf")
                .filePath("board/s1.pdf").fileSize(10L).contentType("application/pdf").build());

        // when
        Throwable detail = catchThrowable(() -> boardService.getBoard(target, user));
        Throwable comments = catchThrowable(() -> boardCommentService.getComments(target, user));
        Throwable createComment = catchThrowable(() -> boardCommentService.createComment(target, user, new CommentCreateRequest("확인", null)));
        Throwable like = catchThrowable(() -> boardService.toggleLike(target, user));
        Throwable attachment = catchThrowable(() -> boardService.getReadableBoardFile(file.getFileId(), user));
        Throwable update = catchThrowable(() -> boardService.updateBoard(target, user, null));
        Throwable delete = catchThrowable(() -> boardService.deleteBoard(target, user));

        // then
        assertThat(detail).isInstanceOf(NotFoundException.class);
        assertThat(comments).isInstanceOf(NotFoundException.class);
        assertThat(createComment).isInstanceOf(NotFoundException.class);
        assertThat(like).isInstanceOf(NotFoundException.class);
        assertThat(attachment).isInstanceOf(NotFoundException.class);
        assertThat(update).isInstanceOf(NotFoundException.class);
        assertThat(delete).isInstanceOf(NotFoundException.class);
    }

    @Test
    @DisplayName("다른 기관 글에 달린 댓글은 작성자라도 수정 삭제할 수 없다")
    void commentOnOtherInstitutionBoardIsHidden() {
        // given
        actAs("T001");
        Long commentId = boardCommentService.createComment(general1.getBoardId(), staffA.getId(),
                new CommentCreateRequest("확인했습니다", null)).getCommentId();
        boardRepository.flush();
        actAs("T002");

        // when
        Throwable update = catchThrowable(() -> boardCommentService.updateComment(commentId, staffA.getId(), "변경"));
        Throwable delete = catchThrowable(() -> boardCommentService.deleteComment(commentId, staffA.getId()));

        // then
        assertThat(update).isInstanceOf(NotFoundException.class);
        assertThat(delete).isInstanceOf(NotFoundException.class);
    }

    @Test
    @DisplayName("같은 기관 직원은 상세와 댓글과 첨부를 그대로 쓴다")
    void sameInstitutionStillWorks() {
        // given
        actAs("T001");
        BoardFileEntity file = boardFileRepository.saveAndFlush(BoardFileEntity.builder()
                .board(general1).originalFilename("schedule.pdf").savedFilename("s2.pdf")
                .filePath("board/s2.pdf").fileSize(10L).contentType("application/pdf").build());

        // when
        var detail = boardService.getBoard(general1.getBoardId(), staffB.getId());
        var comments = boardCommentService.getComments(general1.getBoardId(), staffB.getId());
        var readableFile = boardService.getReadableBoardFile(file.getFileId(), staffB.getId());
        var notice = boardService.getBoard(sharedNotice.getBoardId(), staffB.getId());

        // then
        assertThat(detail).isNotNull();
        assertThat(comments).isEmpty();
        assertThat(readableFile.getFileId()).isEqualTo(file.getFileId());
        assertThat(notice).isNotNull();
    }

    @Test
    @DisplayName("현재 기관이 없는 직원은 공통 공지만 보고 일반 글을 쓸 수 없다")
    void staffWithoutInstitutionSeesOnlySharedNoticeAndCannotCreate() {
        // given
        actAs(null);

        // when
        List<Long> visibleIds = ids(list(null, null, null, staffA));
        Throwable forbidden = catchThrowable(() -> boardService.createBoard(staffA.getId(),
                new BoardCreateRequest(BoardType.GENERAL, null, null, "근무 교대 안내", "내용", null)));

        // then
        assertThat(visibleIds).containsExactly(sharedNotice.getBoardId());
        assertThat(forbidden).isInstanceOf(ForbiddenException.class);
    }

    @Test
    @DisplayName("직원이 쓴 일반 글에는 요청값이 아닌 현재 기관이 저장된다")
    void createStoresVerifiedInstitution() {
        // given
        actAs("T001");

        // when
        Long id = boardService.createBoard(staffA.getId(),
                new BoardCreateRequest(BoardType.GENERAL, null, null, "근무 교대 안내", "내용", null)).getBoardId();

        // then
        assertThat(boardRepository.findByBoardId(id).orElseThrow().getInttCd()).isEqualTo("T001");
    }

    @Test
    @DisplayName("공통 공지의 확인자 목록과 조회수는 현재 기관 직원만 센다")
    void sharedNoticeViewersAreLimitedToInstitution() {
        // given
        actAs("T001");
        boardService.getBoard(sharedNotice.getBoardId(), staffA.getId());
        actAs("T002");
        boardService.getBoard(sharedNotice.getBoardId(), otherInstitutionStaff.getId());

        // when
        actAs("T001");
        var firstViewers = boardService.getBoardViewers(sharedNotice.getBoardId(), admin.getId());
        Long firstViewCount = boardService.getBoard(sharedNotice.getBoardId(), staffA.getId()).getViewCount();
        actAs("T002");
        var secondViewers = boardService.getBoardViewers(sharedNotice.getBoardId(), admin.getId());

        // then
        assertThat(firstViewers).hasSize(1);
        assertThat(firstViewCount).isEqualTo(1L);
        assertThat(secondViewers).hasSize(1);
    }

    @Test
    @DisplayName("공통 공지의 댓글과 댓글 수는 현재 기관 직원 것만 나온다")
    void sharedNoticeCommentsAreLimitedToInstitution() {
        // given
        actAs("T001");
        boardCommentService.createComment(sharedNotice.getBoardId(), staffA.getId(), new CommentCreateRequest("우리 기관 의견", null));
        actAs("T002");
        boardCommentService.createComment(sharedNotice.getBoardId(), otherInstitutionStaff.getId(), new CommentCreateRequest("타 기관 의견", null));
        boardRepository.flush();

        // when
        actAs("T001");
        var firstComments = boardCommentService.getComments(sharedNotice.getBoardId(), staffA.getId());
        Long firstCommentCount = boardService.getBoard(sharedNotice.getBoardId(), staffA.getId()).getCommentCount();
        actAs("T002");
        var secondComments = boardCommentService.getComments(sharedNotice.getBoardId(), otherInstitutionStaff.getId());

        // then
        assertThat(firstComments).hasSize(1);
        assertThat(firstCommentCount).isEqualTo(1L);
        assertThat(secondComments).hasSize(1);
    }

    @Test
    @DisplayName("현재 기관이 없는 관리자는 공통 공지의 댓글과 확인자를 보지 못한다")
    void adminWithoutInstitutionSeesNoSharedDetails() {
        // given
        actAs("T001");
        boardCommentService.createComment(sharedNotice.getBoardId(), staffA.getId(), new CommentCreateRequest("의견", null));
        boardService.getBoard(sharedNotice.getBoardId(), staffA.getId());
        boardRepository.flush();
        actAsAdmin();

        // when
        var comments = boardCommentService.getComments(sharedNotice.getBoardId(), admin.getId());
        var viewers = boardService.getBoardViewers(sharedNotice.getBoardId(), admin.getId());

        // then
        assertThat(comments).isEmpty();
        assertThat(viewers).isEmpty();
    }

    @Test
    @DisplayName("같은 기관의 작성자가 아닌 직원이 수정 삭제하면 403 이다")
    void nonAuthorStaffIsForbiddenToUpdateAndDelete() {
        // given
        actAs("T001");

        // when
        Throwable update = catchThrowable(() -> boardService.updateBoard(general1.getBoardId(), staffB.getId(),
                new com.sleekydz86.support.board.dto.request.BoardUpdateRequest("변경", "변경", null)));
        Throwable delete = catchThrowable(() -> boardService.deleteBoard(general1.getBoardId(), staffB.getId()));

        // then
        assertThat(update).isInstanceOf(ForbiddenException.class);
        assertThat(delete).isInstanceOf(ForbiddenException.class);
    }

    @Test
    @DisplayName("댓글을 두 번 삭제해도 댓글 수는 한 번만 줄고 두 번째는 404 이다")
    void commentDoubleDeleteIsBlocked() {
        // given
        actAs("T001");
        boardCommentService.createComment(general1.getBoardId(), staffA.getId(), new CommentCreateRequest("첫 댓글", null));
        Long second = boardCommentService.createComment(general1.getBoardId(), staffA.getId(), new CommentCreateRequest("둘째 댓글", null)).getCommentId();
        boardRepository.flush();

        // when
        boardCommentService.deleteComment(second, staffA.getId());
        Throwable secondDelete = catchThrowable(() -> boardCommentService.deleteComment(second, staffA.getId()));

        // then
        assertThat(secondDelete).isInstanceOf(NotFoundException.class);
        assertThat(boardRepository.findByBoardId(general1.getBoardId()).orElseThrow().getCommentCount()).isEqualTo(1L);
    }

    private DepartmentEntity department(String prefix) {
        int n = SEQ.incrementAndGet();
        return DepartmentEntity.builder()
                .code(prefix + n)
                .name("병동" + prefix + n)
                .type(DepartmentType.CLINICAL)
                .build();
    }

    private UserEntity user(RoleType role, DepartmentEntity department) {
        int n = SEQ.incrementAndGet();
        return userRepository.saveAndFlush(UserEntity.builder()
                .role(role)
                .accountStatus(AccountStatus.ACTIVE)
                .loginId(LoginId.of("brd" + n))
                .password(Password.fromEncrypted("encoded-password"))
                .name("직원" + n)
                .gender(Gender.FEMALE)
                .department(department)
                .email(Email.of("brd" + n + "@example.com"))
                .telNum(PhoneNumber.of("010-7200-" + String.format("%04d", n % 10000)))
                .build());
    }

    private BoardEntity board(UserEntity author, DepartmentEntity department, BoardType type, String title, String institution) {
        BoardEntity entity = BoardEntity.builder()
                .author(author)
                .department(department)
                .boardType(type)
                .noticeType(type == BoardType.NOTICE ? NoticeType.GENERAL : null)
                .title(title)
                .content("본문")
                .build();
        entity.setInttCd(institution);
        return boardRepository.saveAndFlush(entity);
    }

    private BoardEntity noticeEndingOn(java.time.LocalDate endDate, String title) {
        BoardEntity entity = board(admin, null, BoardType.NOTICE, title, null);
        entity.changeEndDate(endDate);
        return boardRepository.saveAndFlush(entity);
    }

    @Test
    @DisplayName("종료일이 지난 공지는 일반 직원 목록에서 사라지고 종료일 당일과 이후는 보인다")
    void expiredNoticeHiddenFromStaffList() {
        // given
        BoardEntity expired = noticeEndingOn(java.time.LocalDate.now().minusDays(1), "지난 공지");
        BoardEntity today = noticeEndingOn(java.time.LocalDate.now(), "오늘까지 공지");
        BoardEntity future = noticeEndingOn(java.time.LocalDate.now().plusDays(3), "앞으로 공지");
        actAs("T001");

        // when
        List<Long> visible = ids(list(BoardType.NOTICE, null, null, staffA));
        long totalCount = list(BoardType.NOTICE, null, null, staffA).getTotalCount();

        // then
        assertThat(visible).doesNotContain(expired.getBoardId());
        assertThat(visible).contains(today.getBoardId(), future.getBoardId(), sharedNotice.getBoardId());
        assertThat(totalCount).isEqualTo((long) visible.size());
    }

    @Test
    @DisplayName("관리자는 종료일이 지난 공지 이력도 목록에서 본다")
    void adminSeesExpiredNoticeHistory() {
        // given
        BoardEntity expired = noticeEndingOn(java.time.LocalDate.now().minusDays(1), "지난 공지");
        actAsAdmin();

        // when
        List<Long> result = ids(list(BoardType.NOTICE, null, null, admin));

        // then
        assertThat(result).contains(expired.getBoardId());
    }

    @Test
    @DisplayName("종료일이 지난 공지는 번호로 직접 열어도 일반 직원은 404 이고 관리자는 열린다")
    void expiredNoticeDirectAccess() {
        // given
        BoardEntity expired = noticeEndingOn(java.time.LocalDate.now().minusDays(1), "지난 공지");
        actAs("T001");

        // when
        Throwable staffAccess = catchThrowable(() -> boardService.getBoard(expired.getBoardId(), staffA.getId()));
        actAsAdmin();
        var adminAccess = boardService.getBoard(expired.getBoardId(), admin.getId());

        // then
        assertThat(staffAccess).isInstanceOf(NotFoundException.class);
        assertThat(adminAccess.getBoardId()).isEqualTo(expired.getBoardId());
    }

    @Test
    @DisplayName("종료일은 공지에만 지정하고 과거 날짜는 거부한다")
    void endDateValidationOnCreate() {
        // given
        actAs("T001");
        com.sleekydz86.support.board.dto.request.BoardCreateRequest onGeneral =
                new com.sleekydz86.support.board.dto.request.BoardCreateRequest(
                        BoardType.GENERAL, null, null, "일반 글", "내용", null, java.time.LocalDate.now().plusDays(1));

        // when
        Throwable thrown = catchThrowable(() -> boardService.createBoard(staffA.getId(), onGeneral));

        // then
        assertThat(thrown).isInstanceOf(com.sleekydz86.core.common.exception.custom.ValidationException.class);
    }

    @Test
    @DisplayName("업무 매뉴얼은 원무가 현재 기관에 작성하고 의사는 작성할 수 없다")
    void manualWriteRoles() {
        // given
        UserEntity doctor = user(RoleType.DOCTOR, wardA);
        actAs("T001");

        // when
        BoardResponse created = boardService.createBoard(staffA.getId(),
                new com.sleekydz86.support.board.dto.request.BoardCreateRequest(BoardType.MANUAL, null, null, "수납 마감 절차", "마감 순서 안내", null));
        Throwable doctorWrite = catchThrowable(() -> boardService.createBoard(doctor.getId(),
                new com.sleekydz86.support.board.dto.request.BoardCreateRequest(BoardType.MANUAL, null, null, "임의 매뉴얼", "내용", null)));

        // then
        assertThat(boardRepository.findByBoardId(created.getBoardId()).orElseThrow().getInttCd()).isEqualTo("T001");
        assertThat(doctorWrite).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("다른 기관의 업무 매뉴얼은 목록과 직접 조회에서 보이지 않는다")
    void manualIsInstitutionScoped() {
        // given
        actAs("T001");
        Long manualId = boardService.createBoard(staffA.getId(),
                new com.sleekydz86.support.board.dto.request.BoardCreateRequest(BoardType.MANUAL, null, null, "수납 마감 절차", "마감 순서 안내", null)).getBoardId();
        actAs("T002");

        // when
        List<Long> otherIds = ids(list(BoardType.MANUAL, null, null, otherInstitutionStaff));
        Throwable direct = catchThrowable(() -> boardService.getBoard(manualId, otherInstitutionStaff.getId()));

        // then
        assertThat(otherIds).doesNotContain(manualId);
        assertThat(direct).isInstanceOf(NotFoundException.class);
    }

    @Test
    @DisplayName("통합 검색은 본문 단어도 찾고 다른 기관 글과 다른 부서 글은 결과와 전체 건수에서 빠진다")
    void integratedSearchByBodyKeepsScope() {
        // given
        BoardEntity inBody = board(staffA, null, BoardType.GENERAL, "공지 아님", "T001");
        inBody.update("공지 아님", "감염관리 지침 본문");
        BoardEntity otherBody = board(otherInstitutionStaff, null, BoardType.GENERAL, "타기관", "T002");
        otherBody.update("타기관", "감염관리 지침 타기관 본문");
        BoardEntity deptBBody = board(staffB, wardB, BoardType.DEPARTMENT, "부서B", "T001");
        deptBBody.update("부서B", "감염관리 부서 본문");
        boardRepository.flush();
        actAs("T001");

        // when
        BoardListResponse result = list(null, null, "감염관리", staffA);

        // then
        assertThat(ids(result)).contains(inBody.getBoardId());
        assertThat(ids(result)).doesNotContain(otherBody.getBoardId(), deptBBody.getBoardId());
        assertThat(result.getTotalCount()).isEqualTo((long) ids(result).size());
    }
}
