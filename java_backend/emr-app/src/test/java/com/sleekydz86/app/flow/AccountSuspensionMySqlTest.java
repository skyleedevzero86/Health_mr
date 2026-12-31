package com.sleekydz86.app.flow;

import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.DuplicateException;
import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.common.exception.custom.UnauthorizedException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.core.testsupport.EnabledOnMySqlTarget;
import com.sleekydz86.core.testsupport.MigrationSql;
import com.sleekydz86.domain.auth.dto.LoginRequest;
import com.sleekydz86.domain.auth.service.AuthService;
import com.sleekydz86.domain.user.dto.AccountSuspensionResponse;
import com.sleekydz86.domain.user.dto.UserCreateRequest;
import com.sleekydz86.domain.user.dto.UserRehireRequest;
import com.sleekydz86.domain.user.dto.WaitApprovedRequest;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.user.service.AccountSuspensionService;
import com.sleekydz86.domain.user.service.UserService;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.domain.user.type.SuspensionReason;
import com.sleekydz86.domain.user.type.SuspensionScope;
import com.sleekydz86.finance.permission.grant.FinancePermission;
import com.sleekydz86.finance.permission.grant.FinancePermissionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.Connection;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@EnabledOnMySqlTarget
class AccountSuspensionMySqlTest extends ConsistencyMySqlTestSupport {

    private static final String PASSWORD = "Leave!2345";
    private static final String THIRD = "T003";

    @Autowired
    private AccountSuspensionService suspensionService;
    @Autowired
    private UserService userService;
    @Autowired
    private AuthService authService;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private StringRedisTemplate loginAttempts;

    @Autowired
    private FinancePermissionService permissionService;

    private Long admin;
    private Long nurse;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void prepare() {
        when(loginAttempts.opsForValue()).thenReturn(mock(ValueOperations.class));
        jdbc.update("DELETE FROM account_suspension");
        jdbc.update("DELETE FROM finance_permission_grant");
        jdbc.update("DELETE FROM employment_history");
        jdbc.update("DELETE FROM user_institution WHERE user_id IN (SELECT id FROM `user` WHERE login_id IN ('chief', 'nurse-han', 'nurse-new', 'chief-two', 'chief-three'))");
        jdbc.update("DELETE FROM `user` WHERE login_id IN ('chief', 'nurse-han', 'nurse-new', 'chief-two', 'chief-three')");
        jdbc.update("INSERT INTO institution (institution_code, institution_name, is_active, intt_cd) SELECT ?, '새봄병원', true, ? "
                + "WHERE NOT EXISTS (SELECT 1 FROM institution WHERE institution_code = ?)", THIRD, THIRD, THIRD);
        jdbc.update("UPDATE institution SET is_active = true WHERE institution_code IN (?, ?, ?)", HOME, OTHER, THIRD);
        admin = user("chief", "ADMIN", null);
        nurse = user("nurse-han", "NURSE", "H-100");
        join(nurse, HOME, true);
        jdbc.update("INSERT INTO employment_history (user_id, tenure_sequence, employee_no, intt_cd, role, employment_status) "
                + "VALUES (?, 1, 'H-100', ?, 'NURSE', 'ACTIVE')", nurse, HOME);
        asAdmin(HOME);
    }

    @Test
    @DisplayName("탈퇴하면 계정은 지워지지 않고 정지되며 로그인하면 시스템 운영자에게 연락하라고 안내한다")
    void withdrawalSuspendsInsteadOfDeleting() {
        // given
        grant(nurse, HOME);
        enter(HOME);

        // when
        suspensionService.withdraw(nurse, PASSWORD);

        // then
        assertThat(status()).isEqualTo("SUSPENDED");
        assertThat(jdbc.queryForObject("SELECT name FROM `user` WHERE id = ?", String.class, nurse)).isEqualTo("한서윤");
        assertThat(activeGrants()).isZero();
        assertThatThrownBy(this::login).isInstanceOf(UnauthorizedException.class)
                .hasMessage("정지된 계정입니다. 시스템 운영자에게 연락해 주세요.");
        asAdmin(HOME);
        AccountSuspensionResponse row = list(true).get(0);
        assertThat(row.reason()).isEqualTo(SuspensionReason.WITHDRAWAL);
        assertThat(row.suspendedByName()).isEqualTo("한서윤");
        assertThat(row.suspendedAt()).isNotNull();
        assertThat(row.newEmployeeNoRequired()).isTrue();
    }

    @Test
    @DisplayName("비밀번호가 틀리거나 시스템 관리자이면 탈퇴되지 않는다")
    void withdrawalIsRefused() {
        // given
        asAdmin(HOME);

        // when then
        assertThatThrownBy(() -> suspensionService.withdraw(admin, PASSWORD)).isInstanceOf(ForbiddenException.class);
        enter(HOME);
        assertThatThrownBy(() -> suspensionService.withdraw(nurse, "Wrong!2345")).isInstanceOf(BusinessException.class);
        assertThat(status()).isEqualTo("ACTIVE");
        assertThat(suspensions()).isZero();
    }

    @Test
    @DisplayName("휴직한 직원은 쓰던 사원번호와 업무 권한을 그대로 두고 복귀한다")
    void leaveKeepsEmployeeNo() {
        // given
        grant(nurse, HOME);
        suspensionService.suspend(admin, nurse, SuspensionReason.LEAVE, "내년 봄 복귀 예정");

        // when
        assertThatThrownBy(() -> suspensionService.restore(admin, nurse, "H-200")).isInstanceOf(BusinessException.class);
        suspensionService.restore(admin, nurse, null);

        // then
        assertThat(status()).isEqualTo("ACTIVE");
        assertThat(employeeNo()).isEqualTo("H-100");
        assertThat(activeGrants()).isEqualTo(1);
        assertThat(list(true)).isEmpty();
        assertThat(list(false)).singleElement().satisfies(row -> {
            assertThat(row.note()).isEqualTo("내년 봄 복귀 예정");
            assertThat(row.endedByName()).isEqualTo("한서윤");
        });
        assertThat(jdbc.queryForObject("SELECT employment_status FROM employment_history", String.class)).isEqualTo("ACTIVE");
    }

    @Test
    @DisplayName("이직한 직원은 새 사원번호를 받아야 복귀하고 예전 번호는 이력에 남아 아무도 다시 못 쓴다")
    void transferNeedsNewEmployeeNo() {
        // given
        suspensionService.suspend(admin, nurse, SuspensionReason.TRANSFER, null);

        // when
        assertThatThrownBy(() -> suspensionService.restore(admin, nurse, " ")).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> suspensionService.restore(admin, nurse, "H-100")).isInstanceOf(DuplicateException.class);
        assertThat(status()).isEqualTo("SUSPENDED");
        suspensionService.restore(admin, nurse, "H-200");

        // then
        assertThat(status()).isEqualTo("ACTIVE");
        assertThat(employeeNo()).isEqualTo("H-200");
        assertThat(jdbc.queryForList("SELECT CONCAT_WS('|', tenure_sequence, employee_no, employment_status) "
                + "FROM employment_history ORDER BY tenure_sequence", String.class))
                .containsExactly("1|H-100|RETIRED", "2|H-200|ACTIVE");
        assertThat(list(false).get(0).newEmployeeNo()).isEqualTo("H-200");
        login();

        Long doctor = doctor();
        jdbc.update("UPDATE `user` SET employee_no = 'D-1' WHERE id = ?", doctor);
        suspensionService.suspend(admin, doctor, SuspensionReason.TRANSFER, null);
        assertThatThrownBy(() -> suspensionService.restore(admin, doctor, "H-100")).isInstanceOf(DuplicateException.class);
        suspensionService.restore(admin, doctor, "D-2");
        assertThat(jdbc.queryForList("SELECT employee_no FROM employment_history WHERE user_id = ? ORDER BY tenure_sequence",
                String.class, doctor)).as("이력이 없던 직원도 예전 번호를 남긴다").containsExactly("D-1", "D-2");
    }

    @Test
    @DisplayName("두 병원에서 일하면 정지한 병원만 막히고 다른 병원 로그인과 권한은 남는다")
    void sharedStaffStopsInOneInstitution() {
        // given
        join(nurse, OTHER, false);
        grant(nurse, HOME);
        grant(nurse, OTHER);

        // when
        suspensionService.suspend(admin, nurse, SuspensionReason.TRANSFER, null);

        // then
        assertThat(status()).isEqualTo("ACTIVE");
        assertThat(institutions()).containsExactly(OTHER);
        assertThat(jdbc.queryForList("SELECT intt_cd FROM finance_permission_grant WHERE active_marker = 1", String.class))
                .containsExactly(OTHER);
        assertThat(list(true).get(0).scope()).isEqualTo(SuspensionScope.INSTITUTION);
        login();

        suspensionService.restore(admin, nurse, "H-300");
        assertThat(institutions()).containsExactly(HOME, OTHER);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM user_institution WHERE user_id = ? AND is_primary = 1",
                Integer.class, nurse)).as("대표 병원도 되돌아온다").isEqualTo(1);
    }

    @Test
    @DisplayName("두 병원에서 차례로 정지한 뒤 한 병원만 복귀시키면 다른 병원은 계속 막혀 있다")
    void restoringOneInstitutionKeepsOtherBlocked() {
        // given
        join(nurse, OTHER, false);
        suspensionService.suspend(admin, nurse, SuspensionReason.LEAVE, null);
        asAdmin(OTHER);
        suspensionService.suspend(admin, nurse, SuspensionReason.LEAVE, null);
        assertThat(status()).isEqualTo("SUSPENDED");

        // when
        asAdmin(HOME);
        suspensionService.restore(admin, nurse, null);

        // then
        assertThat(status()).isEqualTo("ACTIVE");
        assertThat(institutions()).containsExactly(HOME);
        asAdmin(OTHER);
        assertThat(list(true)).singleElement().extracting(AccountSuspensionResponse::scope).isEqualTo(SuspensionScope.INSTITUTION);
        suspensionService.restore(admin, nurse, null);
        assertThat(institutions()).containsExactly(HOME, OTHER);
    }

    @Test
    @DisplayName("두 병원이 동시에 정지해도 계정이 열린 채로 남지 않는다")
    void concurrentStopsCloseAccount() throws Exception {
        // given
        join(nurse, OTHER, false);

        // when
        Throwable second = whileOpen(() -> {
            asAdmin(HOME);
            suspensionService.suspend(admin, nurse, SuspensionReason.LEAVE, null);
        }, () -> {
            asAdmin(OTHER);
            suspensionService.suspend(admin, nurse, SuspensionReason.LEAVE, null);
        });

        // then
        assertThat(second).isNull();
        assertThat(status()).isEqualTo("SUSPENDED");
        assertThat(jdbc.queryForList("SELECT scope FROM account_suspension ORDER BY suspension_id", String.class))
                .containsExactly("INSTITUTION", "ACCOUNT");
    }

    @Test
    @DisplayName("같은 직원을 동시에 두 번 정지하면 기록은 하나만 생긴다")
    void doubleStopLeavesOneRecord() throws Exception {
        // given
        Runnable stop = () -> {
            asAdmin(HOME);
            suspensionService.suspend(admin, nurse, SuspensionReason.LEAVE, null);
        };

        // when
        Throwable second = whileOpen(stop, stop);

        // then
        assertThat(second).isInstanceOf(BusinessException.class).hasMessageContaining("이미 정지된 직원");
        assertThat(suspensions()).isEqualTo(1);
    }

    @Test
    @DisplayName("관리자는 정지 사유를 고칠 수 있고 이직으로 바꾸면 업무 권한을 회수한다")
    void reasonCanBeCorrected() {
        // given
        grant(nurse, HOME);
        suspensionService.suspend(admin, nurse, SuspensionReason.LEAVE, null);
        Long id = list(true).get(0).suspensionId();

        // when
        assertThatThrownBy(() -> suspensionService.explain(admin, id, SuspensionReason.WITHDRAWAL, null))
                .isInstanceOf(BusinessException.class);
        suspensionService.explain(admin, id, SuspensionReason.TRANSFER, "이직 확인");

        // then
        assertThat(list(true).get(0).reason()).isEqualTo(SuspensionReason.TRANSFER);
        assertThat(list(true).get(0).newEmployeeNoRequired()).isTrue();
        assertThat(activeGrants()).isZero();
        asAdmin(OTHER);
        assertThat(list(false)).isEmpty();
        assertThatThrownBy(() -> suspensionService.explain(admin, id, SuspensionReason.LEAVE, null))
                .isInstanceOf(NotFoundException.class);
        asAdmin(HOME);
        suspensionService.restore(admin, nurse, "H-400");
        assertThatThrownBy(() -> suspensionService.explain(admin, id, SuspensionReason.LEAVE, null))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("권한 없는 직원은 정지 기록을 보거나 정지하거나 복귀시킬 수 없다")
    void staffWithoutPermissionIsRefused() {
        // given
        suspensionService.suspend(admin, nurse, SuspensionReason.LEAVE, null);
        enter(HOME);
        Long doctor = doctor();

        // when then
        assertThatThrownBy(() -> suspensionService.list(doctor, true, PageRequest.of(0, 20))).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> suspensionService.suspend(doctor, nurse, SuspensionReason.LEAVE, null)).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> suspensionService.restore(doctor, nurse, null)).isInstanceOf(ForbiddenException.class);
        assertThat(status()).isEqualTo("SUSPENDED");
    }

    @Test
    @DisplayName("정지 중에 퇴직 처리해도 정지는 끝나지 않고 관리자가 풀어야 끝나며 풀어도 퇴직 상태는 그대로다")
    void retirementKeepsSuspension() {
        // given
        suspensionService.suspend(admin, nurse, SuspensionReason.LEAVE, null);

        String kept = suspensionRow(HOME);

        // when
        suspensionService.retire(admin, nurse);
        suspensionService.retire(admin, nurse);

        // then
        assertThat(status()).isEqualTo("RETIRED");
        assertThat(suspensionRow(HOME)).isEqualTo(kept);
        assertThat(list(true).get(0).accountStatus()).isEqualTo(com.sleekydz86.domain.user.type.AccountStatus.RETIRED);
        suspensionService.restore(admin, nurse, null);
        assertThat(status()).isEqualTo("RETIRED");
        assertThat(activeSuspensionsAt(HOME)).isZero();
        assertThat(jdbc.queryForObject("SELECT end_kind FROM account_suspension", String.class)).isEqualTo("RETURNED");
        assertThatThrownBy(() -> suspensionService.suspend(admin, nurse, SuspensionReason.LEAVE, null)).isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("내 정보를 저장하는 사이에 정지되어도 정지가 풀리지 않는다")
    void profileSaveDoesNotReopenAccount() throws Exception {
        // given
        var change = new com.sleekydz86.domain.user.dto.UserUpdateRequest();
        ReflectionTestUtils.setField(change, "address", "서울시 중구");

        // when
        Throwable saved = whileOpen(() -> {
            asAdmin(HOME);
            suspensionService.suspend(admin, nurse, SuspensionReason.LEAVE, null);
        }, () -> userService.updateUser(nurse, nurse, change));

        // then
        assertThat(saved).isNull();
        assertThat(status()).isEqualTo("SUSPENDED");
    }

    @Test
    @DisplayName("시스템 관리자도 자기 계정을 정지하거나 삭제할 수 없다")
    void adminCannotStopSelf() {
        // given
        String statusOfAdmin = "SELECT account_status FROM `user` WHERE id = ?";

        // when then
        assertThatThrownBy(() -> suspensionService.suspend(admin, admin, SuspensionReason.OTHER, null)).isInstanceOf(BusinessException.class);
        assertThat(jdbc.queryForObject(statusOfAdmin, String.class, admin)).isEqualTo("ACTIVE");
    }

    @Test
    @DisplayName("시스템 관리자도 자기 계정을 퇴직 처리할 수 없다")
    void adminCannotRetireSelf() {
        // given
        user("chief-two", "ADMIN", null);

        // when then
        assertThatThrownBy(() -> userService.retireUser(admin, admin)).isInstanceOf(BusinessException.class);
        assertThat(activeAdmins()).containsExactly("chief", "chief-two");
    }

    @Test
    @DisplayName("다른 시스템 관리자가 남아 있으면 관리자를 정지하거나 퇴직 처리할 수 있다")
    void adminIsStoppedWhileAnotherRemains() {
        // given
        Long second = user("chief-two", "ADMIN", null);
        Long third = user("chief-three", "ADMIN", null);

        // when
        suspensionService.suspend(admin, second, SuspensionReason.OTHER, null);
        userService.retireUser(admin, third);

        // then
        assertThat(activeAdmins()).containsExactly("chief");
    }

    @ParameterizedTest
    @ValueSource(strings = {"정지", "퇴직"})
    @DisplayName("두 관리자가 서로를 동시에 정지하거나 퇴직 처리해도 활성 관리자가 한 명 남는다")
    void adminsStoppingEachOtherLeaveOne(String action) throws Exception {
        // given
        Long second = user("chief-two", "ADMIN", null);

        // when
        Throwable refused = whileOpen(() -> stopAdmin(action, admin, second), () -> stopAdmin(action, second, admin));

        // then
        assertThat(refused).isInstanceOf(BusinessException.class);
        assertThat(activeAdmins()).containsExactly("chief");
    }

    @Test
    @DisplayName("먼저 정지된 관리자가 이미 보낸 요청으로는 다른 관리자를 정지할 수 없다")
    void stoppedAdminCannotStopOthers() throws Exception {
        // given
        Long second = user("chief-two", "ADMIN", null);
        Long third = user("chief-three", "ADMIN", null);

        // when
        Throwable refused = whileOpen(() -> stopAdmin("정지", admin, second), () -> stopAdmin("정지", second, third));

        // then
        assertThat(refused).isInstanceOf(ForbiddenException.class);
        assertThat(activeAdmins()).containsExactly("chief", "chief-three");
    }

    @Test
    @DisplayName("정지되는 순간에 보낸 복귀 요청으로 자기나 다른 관리자의 정지를 풀 수 없다")
    void stoppedAdminCannotRestore() throws Exception {
        // given
        Long second = user("chief-two", "ADMIN", null);
        Long third = user("chief-three", "ADMIN", null);
        suspensionService.suspend(admin, third, SuspensionReason.OTHER, null);

        // when
        Throwable other = whileOpen(() -> stopAdmin("정지", admin, second), () -> restoreAdmin(second, third));
        jdbc.update("UPDATE `user` SET account_status = 'ACTIVE' WHERE id = ?", second);
        jdbc.update("DELETE FROM account_suspension WHERE user_id = ?", second);
        Throwable self = whileOpen(() -> stopAdmin("정지", admin, second), () -> restoreAdmin(second, second));

        // then
        assertThat(activeAdmins()).containsExactly("chief");
        assertThat(other).isInstanceOf(ForbiddenException.class);
        assertThat(self).isInstanceOf(BusinessException.class);
        asAdmin(HOME);
        suspensionService.restore(admin, second, null);
        assertThat(activeAdmins()).containsExactly("chief", "chief-two");
    }

    @Test
    @DisplayName("예전에 쓴 사원번호로는 새 직원을 등록할 수 없다")
    void newStaffCannotTakeOldEmployeeNo() {
        // given
        suspensionService.suspend(admin, nurse, SuspensionReason.TRANSFER, null);
        suspensionService.restore(admin, nurse, "H-200");
        UserCreateRequest request = new UserCreateRequest();
        ReflectionTestUtils.setField(request, "loginId", "nurse-new");
        ReflectionTestUtils.setField(request, "employeeNo", "H-100");

        // when then
        assertThatThrownBy(() -> userService.createUser(admin, request)).isInstanceOf(DuplicateException.class)
                .hasMessageContaining("사원번호");
    }

    @Test
    @DisplayName("직원 관리 권한을 받은 원무는 자기 병원 직원만 정지하고 자신과 겸직 직원과 운영 담당자와 관리자는 정지하지 못한다")
    void staffManagerStopsOnlyOwnStaff() {
        // given
        Long manager = doctor();
        grant(manager, HOME, "STAFF_MANAGE");
        Long shared = user("nurse-new", "NURSE", "H-500");
        join(shared, HOME, true);
        join(shared, OTHER, false);
        enter(HOME);

        // when then
        assertThatThrownBy(() -> suspensionService.suspend(manager, manager, SuspensionReason.LEAVE, null)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> suspensionService.suspend(manager, shared, SuspensionReason.LEAVE, null)).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> suspensionService.suspend(manager, admin, SuspensionReason.LEAVE, null)).isInstanceOf(NotFoundException.class);
        grant(nurse, HOME, "PERMISSION_MANAGE");
        assertThatThrownBy(() -> suspensionService.suspend(manager, nurse, SuspensionReason.LEAVE, null)).isInstanceOf(ForbiddenException.class);
        jdbc.update("DELETE FROM finance_permission_grant WHERE user_id = ?", nurse);
        suspensionService.suspend(manager, nurse, SuspensionReason.TRANSFER, null);
        assertThat(status()).isEqualTo("SUSPENDED");
        Long id = suspensionService.list(manager, true, PageRequest.of(0, 20)).getContent().get(0).suspensionId();
        assertThatThrownBy(() -> suspensionService.explain(manager, id, SuspensionReason.LEAVE, null)).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> suspensionService.restore(manager, nurse, "H-600")).isInstanceOf(ForbiddenException.class);
    }

    @Test
    @DisplayName("탈퇴한 기록을 휴직으로 바꾸거나 퇴직 뒤 재입사하는 길로도 예전 사원번호를 다시 쓸 수 없다")
    void oldEmployeeNoHasNoWayBack() {
        // given
        enter(HOME);
        suspensionService.withdraw(nurse, PASSWORD);
        asAdmin(HOME);
        Long id = list(true).get(0).suspensionId();
        jdbc.update("UPDATE `user` SET department_id = (SELECT id FROM department WHERE department_code = 'INTERNAL') WHERE id = ?", nurse);
        UserRehireRequest rehire = new UserRehireRequest();
        ReflectionTestUtils.setField(rehire, "employeeNo", "H-100");
        ReflectionTestUtils.setField(rehire, "inttCd", HOME);
        ReflectionTestUtils.setField(rehire, "departmentId",
                jdbc.queryForObject("SELECT id FROM department WHERE department_code = 'INTERNAL'", Long.class));
        ReflectionTestUtils.setField(rehire, "hireDate", LocalDate.of(2027, 1, 4));

        // when then
        assertThatThrownBy(() -> suspensionService.explain(admin, id, SuspensionReason.LEAVE, null)).isInstanceOf(BusinessException.class);
        suspensionService.explain(admin, id, SuspensionReason.TRANSFER, null);
        userService.retireUser(admin, nurse);
        jdbc.update("DELETE FROM employment_history");
        assertThatThrownBy(() -> userService.requestRehire(admin, nurse, rehire)).isInstanceOf(DuplicateException.class);
        ReflectionTestUtils.setField(rehire, "employeeNo", "H-700");
        assertThat(userService.requestRehire(admin, nurse, rehire).getEmployeeNo()).isEqualTo("H-700");
        assertThat(jdbc.queryForList("SELECT CONCAT_WS('|', tenure_sequence, employee_no) FROM employment_history ORDER BY tenure_sequence", String.class))
                .as("이력이 없던 예전 번호도 남긴다").containsExactly("1|H-100", "2|H-700");
    }

    @Test
    @DisplayName("승인 대기 중에 정지한 사람을 되돌리면 다시 승인 대기가 된다")
    void waitingAccountReturnsToApproval() {
        // given
        jdbc.update("UPDATE `user` SET role = 'WAIT', account_status = 'WAITING_APPROVAL' WHERE id = ?", nurse);
        suspensionService.suspend(admin, nurse, SuspensionReason.OTHER, null);

        // when
        suspensionService.restore(admin, nurse, null);

        // then
        assertThat(status()).isEqualTo("WAITING_APPROVAL");
    }

    @Test
    @DisplayName("역할이 적혀 있어도 승인 대기 중에 정지된 사람은 정지를 풀면 승인 대기로 남고 승인해야 쓸 수 있다")
    void waitingAccountWithRoleStillNeedsApproval() {
        // given
        jdbc.update("UPDATE `user` SET account_status = 'WAITING_APPROVAL' WHERE id = ?", nurse);
        jdbc.update("UPDATE employment_history SET employment_status = 'WAITING_APPROVAL' WHERE user_id = ?", nurse);

        for (SuspensionReason reason : List.of(SuspensionReason.LEAVE, SuspensionReason.TRANSFER)) {
            // when
            suspensionService.suspend(admin, nurse, reason, null);
            suspensionService.restore(admin, nurse, reason == SuspensionReason.TRANSFER ? "H-300" : null);

            // then
            assertThat(status()).as(reason.name()).isEqualTo("WAITING_APPROVAL");
            assertThat(lastHistoryStatus()).as(reason.name()).isEqualTo("WAITING_APPROVAL");
            assertThatThrownBy(this::login).isInstanceOf(UnauthorizedException.class);
            assertThat(list(true)).isEmpty();
        }
    }

    @Test
    @DisplayName("소속 병원이 하나도 없는 직원은 정지를 풀어도 사용할 수 없고 승인 대기로 간다")
    void staffWithoutInstitutionIsNotActivated() {
        // given
        jdbc.update("DELETE FROM user_institution WHERE user_id = ?", nurse);
        suspensionService.suspend(admin, nurse, SuspensionReason.LEAVE, null);

        // when
        suspensionService.restore(admin, nurse, null);

        // then
        assertThat(status()).isEqualTo("WAITING_APPROVAL");
        assertThat(institutions()).isEmpty();
        assertThat(userService.getUsersToBeApproved(admin)).extracting(UserEntity::getId).contains(nurse);
        assertThatThrownBy(this::login).isInstanceOf(UnauthorizedException.class);
    }

    @Test
    @DisplayName("승인 기록과 근무 이력이 없어도 소속이 있는 정상 직원과 소속이 없는 시스템 관리자는 전처럼 복귀한다")
    void approvedAccountsReturnWithoutApprovalRecord() {
        // given
        jdbc.update("DELETE FROM employment_history WHERE user_id = ?", nurse);
        Long second = user("chief-two", "ADMIN", null);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE entity_type = 'User' AND action_type = 'APPROVE' "
                + "AND entity_id IN (?, ?)", Integer.class, String.valueOf(nurse), String.valueOf(second))).isZero();

        // when
        for (Long target : List.of(nurse, second)) {
            suspensionService.suspend(admin, target, SuspensionReason.LEAVE, null);
            suspensionService.restore(admin, target, null);
        }

        // then
        assertThat(status()).isEqualTo("ACTIVE");
        assertThat(jdbc.queryForObject("SELECT role FROM `user` WHERE id = ?", String.class, nurse)).isEqualTo("NURSE");
        assertThat(institutions()).containsExactly(HOME);
        assertThat(activeAdmins()).containsExactly("chief", "chief-two");
        login();
    }

    @Test
    @DisplayName("다른 병원에서 정지를 풀어 승인 대기가 된 직원을 승인해도 정지 중인 병원은 되살아나지 않는다")
    void approvalDoesNotBringBackSuspendedInstitution() {
        // given
        waitingWhileOtherSuspended();

        // when then
        for (List<String> codes : List.of(List.of(OTHER), List.of(HOME, OTHER), List.of(OTHER.toLowerCase()), List.of(OTHER + " "))) {
            assertThatThrownBy(() -> userService.approveUserWithInstitutions(admin, approval(RoleType.NURSE, codes)))
                    .as(codes.toString()).isInstanceOf(BusinessException.class).hasMessageContaining("정지");
            assertThat(status()).isEqualTo("WAITING_APPROVAL");
            assertThat(institutions()).doesNotContain(OTHER);
        }
        userService.approveUserWithInstitutions(admin, approval(RoleType.NURSE, List.of(HOME)));
        assertThat(status()).isEqualTo("ACTIVE");
        assertThat(institutions()).containsExactly(HOME);
        assertThat(activeSuspensionsAt(OTHER)).isEqualTo(1);
    }

    @Test
    @DisplayName("병원 정지가 남은 직원은 모든 병원을 보는 시스템 관리자로 승인할 수 없다")
    void suspendedStaffIsNotApprovedAsAdministrator() {
        // given
        waitingWhileOtherSuspended();

        // when then
        for (List<String> codes : List.of(List.<String>of(), List.of(HOME))) {
            assertThatThrownBy(() -> userService.approveUserWithInstitutions(admin, approval(RoleType.ADMIN, codes)))
                    .isInstanceOf(BusinessException.class).hasMessageContaining("정지");
        }
        assertThat(status()).isEqualTo("WAITING_APPROVAL");
        assertThat(activeSuspensionsAt(OTHER)).isEqualTo(1);
    }

    @Test
    @DisplayName("승인 대기 중이어도 정지한 병원에서 정지를 풀 수 있고 그 뒤 승인해야 그 병원을 쓴다")
    void waitingStaffIsReleasedThenApproved() {
        // given
        waitingWhileOtherSuspended();
        asAdmin(OTHER);

        // when
        suspensionService.restore(admin, nurse, null);

        // then
        assertThat(status()).isEqualTo("WAITING_APPROVAL");
        assertThat(institutions()).doesNotContain(OTHER);
        assertThat(activeSuspensionsAt(OTHER)).isZero();
        assertThatThrownBy(this::login).isInstanceOf(UnauthorizedException.class);
        assertThatThrownBy(() -> suspensionService.restore(admin, nurse, null)).isInstanceOf(RuntimeException.class);
        asAdmin(HOME);
        userService.approveUserWithInstitutions(admin, approval(RoleType.NURSE, List.of(HOME, OTHER)));
        assertThat(institutions()).containsExactly(HOME, OTHER);
        login();
    }

    @Test
    @DisplayName("이직으로 정지한 승인 대기 직원은 새 사원번호를 받아 정지를 풀고 이력도 승인 대기로 남는다")
    void waitingTransferNeedsNewEmployeeNo() {
        // given
        join(nurse, OTHER, false);
        suspensionService.suspend(admin, nurse, SuspensionReason.TRANSFER, null);
        jdbc.update("UPDATE `user` SET role = 'WAIT', account_status = 'WAITING_APPROVAL' WHERE id = ?", nurse);

        // when
        assertThatThrownBy(() -> suspensionService.restore(admin, nurse, null)).isInstanceOf(BusinessException.class);
        suspensionService.restore(admin, nurse, "H-900");

        // then
        assertThat(status()).isEqualTo("WAITING_APPROVAL");
        assertThat(employeeNo()).isEqualTo("H-900");
        assertThat(lastHistoryStatus()).isEqualTo("WAITING_APPROVAL");
        assertThat(institutions()).doesNotContain(HOME);
        assertThat(activeSuspensionsAt(HOME)).isZero();
    }

    @Test
    @DisplayName("한 병원으로 승인해도 정지 중인 다른 병원의 근무 이력은 사용 중으로 바뀌지 않는다")
    void approvalKeepsSuspendedHistory() {
        // given
        waitingWhileOtherSuspended();
        jdbc.update("INSERT INTO employment_history (user_id, tenure_sequence, employee_no, intt_cd, role, employment_status) "
                + "VALUES (?, 2, 'H-200', ?, 'NURSE', 'SUSPENDED')", nurse, OTHER);

        // when
        userService.approveUserWithInstitutions(admin, approval(RoleType.NURSE, List.of(HOME)));

        // then
        assertThat(status()).isEqualTo("ACTIVE");
        assertThat(lastHistoryStatus()).isEqualTo("SUSPENDED");
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    @DisplayName("승인과 정지가 동시에 와도 어느 쪽이 먼저든 정지는 살아 있다")
    void approvalAndSuspensionAtTheSameTime(boolean approvalFirst) throws Exception {
        // given
        useInternalDepartment();
        jdbc.update("DELETE FROM user_institution WHERE user_id = ?", nurse);
        jdbc.update("UPDATE `user` SET role = 'WAIT', account_status = 'WAITING_APPROVAL' WHERE id = ?", nurse);
        Runnable approve = () -> {
            asAdmin(HOME);
            userService.approveUserWithInstitutions(admin, approval(RoleType.NURSE, List.of(HOME)));
        };
        Runnable suspend = () -> {
            asAdmin(HOME);
            suspensionService.suspend(admin, nurse, SuspensionReason.LEAVE, null);
        };

        // when
        Throwable second = approvalFirst ? whileOpen(approve::run, suspend::run) : whileOpen(suspend::run, approve::run);

        // then
        assertThat(secondWaited).isTrue();
        if (approvalFirst) {
            assertThat(second).isNull();
        } else {
            assertThat(second).isInstanceOf(BusinessException.class);
        }
        assertThat(status()).isEqualTo("SUSPENDED");
        assertThat(activeSuspensionsAt(HOME)).isEqualTo(1);
    }

    @Test
    @DisplayName("정지한 병원의 사용을 멈췄다가 다시 켜도 그 병원 정지는 그대로다")
    void suspensionSurvivesInstitutionPause() {
        // given
        join(nurse, OTHER, false);
        asAdmin(OTHER);
        suspensionService.suspend(admin, nurse, SuspensionReason.LEAVE, null);

        // when
        use(OTHER, false);
        asAdmin(HOME);
        suspensionService.suspend(admin, nurse, SuspensionReason.LEAVE, null);
        suspensionService.restore(admin, nurse, null);
        use(OTHER, true);

        // then
        assertThat(status()).isEqualTo("ACTIVE");
        assertThat(institutions()).containsExactly(HOME);
        assertThat(activeSuspensionsAt(OTHER)).isEqualTo(1);
    }

    @Test
    @DisplayName("다른 병원에서 퇴직 처리해도 휴직으로 정지한 병원의 기록은 끝나지 않고 재입사도 되지 않는다")
    void retiringElsewhereKeepsLeave() {
        // given
        join(nurse, OTHER, false);
        asAdmin(OTHER);
        suspensionService.suspend(admin, nurse, SuspensionReason.LEAVE, null);
        asAdmin(HOME);

        // when
        suspensionService.retire(admin, nurse);

        // then
        assertThat(status()).isEqualTo("SUSPENDED");
        assertThat(activeSuspensionsAt(OTHER)).isEqualTo(1);
        assertThatThrownBy(() -> userService.requestRehire(admin, nurse, rehire("H-800"))).isInstanceOf(IllegalStateException.class);
        assertThat(institutions()).doesNotContain(OTHER);
    }

    @Test
    @DisplayName("모든 병원에서 퇴직한 뒤 재입사하면 승인한 병원만 쓴다")
    void rehiredStaffGetsOnlyApprovedInstitution() {
        // given
        join(nurse, OTHER, false);
        userService.retireUser(admin, nurse);
        assertThat(suspensions()).isZero();

        // when
        userService.requestRehire(admin, nurse, rehire("H-800"));
        assertThat(status()).isEqualTo("WAITING_APPROVAL");
        assertThat(institutions()).isEmpty();
        userService.approveUserWithInstitutions(admin, approval(RoleType.NURSE, List.of(HOME)));

        // then
        assertThat(status()).isEqualTo("ACTIVE");
        assertThat(institutions()).containsExactly(HOME);
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(value = SuspensionReason.class, names = {"TRANSFER", "WITHDRAWAL"})
    @DisplayName("다른 병원에서 퇴직해도 이직과 탈퇴로 정지한 병원의 기록은 끝나지 않고 재입사와 승인으로 우회할 수 없다")
    void retiringElsewhereKeepsLeftInstitution(SuspensionReason reason) {
        // given
        join(nurse, OTHER, false);
        stopAt(OTHER, reason);
        String kept = suspensionRow(OTHER);
        asAdmin(HOME);

        // when
        suspensionService.retire(admin, nurse);
        String afterRetire = suspensionRow(OTHER);
        String retired = status();
        userService.requestRehire(admin, nurse, rehire("H-800"));

        // then
        assertThat(retired).isEqualTo("RETIRED");
        assertThat(afterRetire).as("사유와 정지한 사람과 시각과 진행 중 표시가 그대로").isEqualTo(kept);
        for (WaitApprovedRequest bypass : List.of(approval(RoleType.NURSE, List.of(HOME, OTHER)),
                approval(RoleType.NURSE, List.of(OTHER)), approval(RoleType.ADMIN, List.of()))) {
            assertThatThrownBy(() -> userService.approveUserWithInstitutions(admin, bypass))
                    .isInstanceOf(BusinessException.class).hasMessageContaining("정지");
        }
        userService.approveUserWithInstitutions(admin, approval(RoleType.NURSE, List.of(HOME)));
        assertThat(status()).isEqualTo("ACTIVE");
        assertThat(institutions()).containsExactly(HOME);
        assertThatThrownBy(() -> userService.changeUserRole(admin, nurse, RoleType.ADMIN))
                .isInstanceOf(BusinessException.class).hasMessageContaining("정지");
        assertThat(suspensionRow(OTHER)).isEqualTo(kept);
        asAdmin(OTHER);
        suspensionService.restore(admin, nurse, null);
        assertThat(activeSuspensionsAt(OTHER)).isZero();
        assertThat(institutions()).containsExactly(HOME, OTHER);
    }

    @ParameterizedTest(name = "재입사 신청 뒤에 해제 {0}")
    @ValueSource(booleans = {false, true})
    @DisplayName("퇴직했거나 재입사를 기다리는 동안 정지를 풀면 정지만 끝나고 승인받아야 그 병원을 쓴다")
    void releaseAfterRetirementDoesNotActivate(boolean afterRehire) {
        // given
        join(nurse, OTHER, false);
        stopAt(OTHER, SuspensionReason.TRANSFER);
        asAdmin(HOME);
        suspensionService.retire(admin, nurse);
        if (afterRehire) {
            userService.requestRehire(admin, nurse, rehire("H-800"));
        }
        String before = status();

        // when
        asAdmin(OTHER);
        suspensionService.restore(admin, nurse, null);
        String released = status();
        List<String> joined = institutions();
        asAdmin(HOME);
        if (!afterRehire) {
            userService.requestRehire(admin, nurse, rehire("H-800"));
        }
        userService.approveUserWithInstitutions(admin, approval(RoleType.NURSE, List.of(HOME, OTHER)));

        // then
        assertThat(released).isEqualTo(before).isIn("RETIRED", "WAITING_APPROVAL");
        assertThat(joined).doesNotContain(OTHER);
        assertThat(jdbc.queryForObject("SELECT end_kind FROM account_suspension WHERE intt_cd = ?", String.class, OTHER)).isEqualTo("RETURNED");
        assertThat(institutions()).containsExactly(HOME, OTHER);
        assertThat(status()).isEqualTo("ACTIVE");
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(value = SuspensionReason.class, names = {"OTHER", "TRANSFER"})
    @DisplayName("정지를 풀 권한이 없는 원무가 퇴직 처리하면 자기 병원 정지도 남고 관리자가 풀면 새 번호를 또 받지 않고 재입사한다")
    void staffRetirementDoesNotEndSuspension(SuspensionReason reason) {
        // given
        Long manager = doctor();
        grant(manager, HOME, "STAFF_MANAGE");
        suspensionService.suspend(admin, nurse, reason, null);
        enter(HOME);

        // when
        suspensionService.retire(manager, nurse);
        int kept = activeSuspensionsAt(HOME);
        asAdmin(HOME);
        userService.requestRehire(admin, nurse, rehire("H-800"));

        // then
        assertThat(kept).isEqualTo(1);
        assertThatThrownBy(() -> userService.approveUserWithInstitutions(admin, approval(RoleType.NURSE, List.of(HOME))))
                .isInstanceOf(BusinessException.class).hasMessageContaining("정지");
        suspensionService.restore(admin, nurse, null);
        userService.approveUserWithInstitutions(admin, approval(RoleType.NURSE, List.of(HOME)));
        assertThat(status()).isEqualTo("ACTIVE");
        assertThat(employeeNo()).isEqualTo("H-800");
    }

    @Test
    @DisplayName("한 병원만 다니다 정지된 채 퇴직한 직원이 다른 병원에 재입사하면 앞 병원의 정지는 그 병원 것으로 남는다")
    void accountSuspensionBecomesInstitutionScoped() {
        // given
        Long manager = doctor();
        grant(manager, HOME, "STAFF_MANAGE");
        suspensionService.suspend(admin, nurse, SuspensionReason.OTHER, null);
        enter(HOME);
        suspensionService.retire(manager, nurse);
        UserRehireRequest elsewhere = rehire("S-100");
        ReflectionTestUtils.setField(elsewhere, "inttCd", OTHER);

        // when
        asAdmin(OTHER);
        userService.requestRehire(admin, nurse, elsewhere);
        userService.approveUserWithInstitutions(admin, approval(RoleType.NURSE, List.of(OTHER)));

        // then
        assertThat(status()).isEqualTo("ACTIVE");
        assertThat(institutions()).containsExactly(OTHER);
        assertThat(activeSuspensionsAt(HOME)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT scope FROM account_suspension WHERE intt_cd = ?", String.class, HOME)).isEqualTo("INSTITUTION");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE action_type = 'SUSPENSION_SCOPE' AND entity_id = ?",
                Integer.class, String.valueOf(nurse))).as("범위가 바뀐 것도 감사 기록에 남는다").isEqualTo(1);
    }

    @Test
    @DisplayName("다른 병원에서 정지된 시스템 관리자가 퇴직하고 재입사해도 정지를 풀기 전에는 시스템 관리자가 될 수 없다")
    void retiredAdministratorKeepsSuspension() {
        // given
        jdbc.update("UPDATE `user` SET role = 'ADMIN' WHERE id = ?", nurse);
        stopAt(OTHER, SuspensionReason.OTHER);
        asAdmin(HOME);

        // when
        suspensionService.retire(admin, nurse);
        userService.requestRehire(admin, nurse, rehire("H-800"));

        // then
        assertThat(activeSuspensionsAt(OTHER)).isEqualTo(1);
        assertThatThrownBy(() -> userService.approveUserWithInstitutions(admin, approval(RoleType.ADMIN, List.of())))
                .isInstanceOf(BusinessException.class).hasMessageContaining("정지");
        asAdmin(OTHER);
        suspensionService.restore(admin, nurse, null);
        asAdmin(HOME);
        userService.approveUserWithInstitutions(admin, approval(RoleType.ADMIN, List.of()));
        assertThat(status()).isEqualTo("ACTIVE");
    }

    @Test
    @DisplayName("이미 병원 세 곳에 소속된 직원은 네 번째 병원으로 복귀시킬 수 없고 정지는 그대로 남는다")
    void releaseDoesNotExceedInstitutionLimit() {
        // given
        join(nurse, OTHER, false);
        stopAt(OTHER, SuspensionReason.LEAVE);
        join(nurse, THIRD, false);
        jdbc.update("INSERT INTO institution (institution_code, institution_name, is_active, intt_cd) SELECT 'T004', '늘봄병원', true, 'T004' "
                + "WHERE NOT EXISTS (SELECT 1 FROM institution WHERE institution_code = 'T004')");
        join(nurse, "T004", false);

        // when then
        assertThatThrownBy(() -> suspensionService.restore(admin, nurse, null))
                .isInstanceOf(BusinessException.class).hasMessageContaining("세 곳");
        assertThat(activeSuspensionsAt(OTHER)).isEqualTo(1);
        assertThat(institutions()).doesNotContain(OTHER).hasSize(3);
    }

    @ParameterizedTest(name = "해제가 먼저 {0}")
    @ValueSource(booleans = {true, false})
    @DisplayName("재입사한 직원의 승인과 정지 해제가 겹치면 해제가 먼저일 때만 그 병원으로 승인된다")
    void approvalAndReleaseAtTheSameTime(boolean releaseFirst) throws Exception {
        // given
        join(nurse, OTHER, false);
        stopAt(OTHER, SuspensionReason.TRANSFER);
        asAdmin(HOME);
        suspensionService.retire(admin, nurse);
        userService.requestRehire(admin, nurse, rehire("H-800"));
        Runnable release = () -> {
            asAdmin(OTHER);
            suspensionService.restore(admin, nurse, null);
        };
        Runnable approve = () -> {
            asAdmin(HOME);
            userService.approveUserWithInstitutions(admin, approval(RoleType.NURSE, releaseFirst ? List.of(HOME, OTHER) : List.of(HOME)));
        };

        // when
        Throwable refused = releaseFirst ? whileOpen(release, approve) : whileOpen(approve, release);

        // then
        assertThat(secondWaited).isTrue();
        assertThat(refused).isNull();
        assertThat(status()).isEqualTo("ACTIVE");
        assertThat(activeSuspensionsAt(OTHER)).isZero();
        assertThat(institutions()).containsExactly(HOME, OTHER);
    }

    @ParameterizedTest(name = "퇴직이 먼저 {0}")
    @ValueSource(booleans = {true, false})
    @DisplayName("한 병원의 퇴직과 다른 병원의 정지가 동시에 와도 어느 쪽이 먼저든 정지는 살아 있다")
    void retirementAndSuspensionAtTheSameTime(boolean retireFirst) throws Exception {
        // given
        join(nurse, OTHER, false);
        Runnable retire = () -> {
            asAdmin(HOME);
            suspensionService.retire(admin, nurse);
        };
        Runnable stop = () -> stopAt(OTHER, SuspensionReason.TRANSFER);

        // when
        Throwable refused = retireFirst ? whileOpen(retire, stop) : whileOpen(stop, retire);

        // then
        assertThat(secondWaited).isTrue();
        assertThat(refused).isNull();
        assertThat(activeSuspensionsAt(OTHER)).isEqualTo(1);
        assertThat(status()).isNotEqualTo("ACTIVE");
    }

    @Test
    @DisplayName("정지하는 사이에 온 권한 부여는 거절되어 복귀해도 권한이 살아나지 않는다")
    void grantDuringStopIsRefused() throws Exception {
        // given
        Runnable stop = () -> {
            asAdmin(HOME);
            suspensionService.suspend(admin, nurse, SuspensionReason.TRANSFER, null);
        };

        // when
        Throwable refused = whileOpen(stop, () -> {
            asAdmin(HOME);
            permissionService.grant(admin, nurse, FinancePermission.PAYMENT_VIEW, "업무 분담");
        });

        // then
        assertThat(refused).isInstanceOf(BusinessException.class);
        assertThat(activeGrants()).isZero();
    }

    @Test
    @DisplayName("사유를 고치는 사이에 다른 병원에서 복귀시켜도 정지 범위가 되돌아가지 않는다")
    void reasonChangeKeepsNewScope() throws Exception {
        // given
        suspensionService.suspend(admin, nurse, SuspensionReason.LEAVE, null);
        Long id = list(true).get(0).suspensionId();
        join(nurse, OTHER, false);

        // when
        Throwable changed = whileOpen(() -> {
            asAdmin(OTHER);
            suspensionService.restore(admin, nurse, null);
        }, () -> {
            asAdmin(HOME);
            suspensionService.explain(admin, id, SuspensionReason.LEAVE, "간병");
        });

        // then
        assertThat(changed).isNull();
        assertThat(jdbc.queryForObject("SELECT CONCAT(scope, note) FROM account_suspension", String.class)).isEqualTo("INSTITUTION간병");
        assertThat(institutions()).containsExactly(OTHER);
        asAdmin(HOME);
        suspensionService.restore(admin, nurse, null);
        assertThat(institutions()).containsExactly(HOME, OTHER);
    }

    @Test
    @DisplayName("감사 기록에 사유는 남고 참고 내용과 비밀번호는 남지 않는다")
    void auditHasNoNote() {
        // given
        String latest = "SELECT CONCAT_WS('|', action_type, before_data, after_data) FROM audit_log WHERE entity_type = 'User' ORDER BY id DESC LIMIT 1";

        // when
        suspensionService.suspend(admin, nurse, SuspensionReason.LEAVE, "가족 간병");

        // then
        assertThat(jdbc.queryForObject(latest, String.class)).startsWith("DEACTIVATE").contains("LEAVE").doesNotContain("가족 간병", PASSWORD);
    }

    @Test
    @DisplayName("기존 데이터베이스용 SQL 을 두 번 실행해도 새 데이터베이스와 구조가 같고 자료가 남는다")
    void upgradeSectionMatchesNewDatabase() throws Exception {
        // given
        List<String> expected = shape();
        Path section = MigrationSql.upgrade("create_account_suspension_table");
        jdbc.execute("DROP TABLE account_suspension");

        // when
        run(section);
        suspensionService.suspend(admin, nurse, SuspensionReason.LEAVE, null);
        run(section);

        // then
        assertThat(shape()).isEqualTo(expected);
        assertThat(suspensions()).isEqualTo(1);
    }

    private static void run(Path section) throws Exception {
        try (Connection connection = MYSQL.adminConnection()) {
            ScriptUtils.executeSqlScript(connection, new EncodedResource(new FileSystemResource(section), StandardCharsets.UTF_8));
        }
    }

    private List<String> shape() {
        return jdbc.queryForList("SELECT CONCAT_WS('|', 'column', column_name, column_type, is_nullable, column_default, collation_name, column_comment) AS line "
                + "FROM information_schema.columns WHERE table_schema = DATABASE() AND table_name = 'account_suspension' "
                + "UNION ALL SELECT CONCAT_WS('|', 'index', index_name, non_unique, seq_in_index, column_name) "
                + "FROM information_schema.statistics WHERE table_schema = DATABASE() AND table_name = 'account_suspension' "
                + "UNION ALL SELECT CONCAT_WS('|', 'foreign', constraint_name, referenced_table_name, update_rule, delete_rule) "
                + "FROM information_schema.referential_constraints WHERE constraint_schema = DATABASE() AND table_name = 'account_suspension' "
                + "ORDER BY line", String.class);
    }

    private void asAdmin(String institution) {
        enter(institution);
        TenantContext.setAdmin(true);
    }

    private void stopAdmin(String action, Long actor, Long target) {
        asAdmin(HOME);
        if (action.equals("퇴직")) {
            userService.retireUser(actor, target);
        } else {
            suspensionService.suspend(actor, target, SuspensionReason.OTHER, null);
        }
    }

    private void stopAt(String institution, SuspensionReason reason) {
        asAdmin(institution);
        boolean withdrawn = reason == SuspensionReason.WITHDRAWAL;
        suspensionService.suspend(admin, nurse, withdrawn ? SuspensionReason.TRANSFER : reason, "다른 병원으로 옮김");
        if (withdrawn) {
            jdbc.update("UPDATE account_suspension SET reason = 'WITHDRAWAL' WHERE user_id = ? AND intt_cd = ?", nurse, institution);
        }
    }

    private String suspensionRow(String institution) {
        return jdbc.queryForObject("SELECT CONCAT_WS('|', suspension_id, reason, note, scope, was_primary + 0, employee_no, active_owner, "
                + "suspended_at, suspended_by, ended_at, ended_by, end_kind) FROM account_suspension WHERE user_id = ? AND intt_cd = ?",
                String.class, nurse, institution);
    }

    private void restoreAdmin(Long actor, Long target) {
        asAdmin(HOME);
        suspensionService.restore(actor, target, null);
    }

    private List<String> activeAdmins() {
        return jdbc.queryForList("SELECT login_id FROM `user` WHERE role = 'ADMIN' AND account_status = 'ACTIVE' ORDER BY id", String.class);
    }

    private void login() {
        LoginRequest request = new LoginRequest();
        ReflectionTestUtils.setField(request, "loginId", "nurse-han");
        ReflectionTestUtils.setField(request, "password", PASSWORD);
        authService.login(request);
    }

    private Long user(String loginId, String role, String employeeNo) {
        jdbc.update("INSERT INTO `user` (login_id, name, password, role, account_status, intt_cd, employee_no) "
                + "VALUES (?, '한서윤', ?, ?, 'ACTIVE', ?, ?)", loginId, passwordEncoder.encode(PASSWORD), role, HOME, employeeNo);
        return jdbc.queryForObject("SELECT id FROM `user` WHERE login_id = ?", Long.class, loginId);
    }

    private void join(Long userId, String institution, boolean primary) {
        jdbc.update("INSERT INTO user_institution (user_id, institution_id, is_primary) "
                + "SELECT ?, institution_id, ? FROM institution WHERE institution_code = ?", userId, primary, institution);
    }

    private void grant(Long userId, String institution) {
        grant(userId, institution, "PAYMENT_VIEW");
    }

    private void grant(Long userId, String institution, String permission) {
        jdbc.update("INSERT INTO finance_permission_grant (intt_cd, user_id, permission, active_marker, granted_by, granted_at, grant_reason) "
                + "VALUES (?, ?, ?, 1, ?, NOW(6), '업무 분담')", institution, userId, permission, admin);
    }

    private List<AccountSuspensionResponse> list(boolean activeOnly) {
        return suspensionService.list(admin, activeOnly, PageRequest.of(0, 20)).getContent();
    }

    private String status() {
        return jdbc.queryForObject("SELECT account_status FROM `user` WHERE id = ?", String.class, nurse);
    }

    private String lastHistoryStatus() {
        return jdbc.queryForObject("SELECT employment_status FROM employment_history WHERE user_id = ? "
                + "ORDER BY tenure_sequence DESC LIMIT 1", String.class, nurse);
    }

    private String employeeNo() {
        return jdbc.queryForObject("SELECT employee_no FROM `user` WHERE id = ?", String.class, nurse);
    }

    private List<String> institutions() {
        return jdbc.queryForList("SELECT i.institution_code FROM user_institution ui JOIN institution i ON i.institution_id = ui.institution_id "
                + "WHERE ui.user_id = ? ORDER BY i.institution_code", String.class, nurse);
    }

    private int activeGrants() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM finance_permission_grant WHERE user_id = ? AND active_marker = 1", Integer.class, nurse);
    }

    private int suspensions() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM account_suspension", Integer.class);
    }

    private void waitingWhileOtherSuspended() {
        useInternalDepartment();
        jdbc.update("DELETE FROM user_institution WHERE user_id = ?", nurse);
        join(nurse, OTHER, true);
        join(nurse, THIRD, false);
        asAdmin(OTHER);
        suspensionService.suspend(admin, nurse, SuspensionReason.LEAVE, null);
        use(THIRD, false);
        asAdmin(HOME);
        suspensionService.suspend(admin, nurse, SuspensionReason.LEAVE, null);
        suspensionService.restore(admin, nurse, null);
        assertThat(status()).isEqualTo("WAITING_APPROVAL");
        assertThat(activeSuspensionsAt(OTHER)).isEqualTo(1);
    }

    private WaitApprovedRequest approval(RoleType role, List<String> codes) {
        WaitApprovedRequest request = new WaitApprovedRequest();
        ReflectionTestUtils.setField(request, "userId", nurse);
        ReflectionTestUtils.setField(request, "role", role);
        ReflectionTestUtils.setField(request, "institutionCodes", codes);
        ReflectionTestUtils.setField(request, "primaryInstitutionCode", codes.isEmpty() ? null : codes.get(0));
        return request;
    }

    private UserRehireRequest rehire(String employeeNo) {
        useInternalDepartment();
        UserRehireRequest request = new UserRehireRequest();
        ReflectionTestUtils.setField(request, "employeeNo", employeeNo);
        ReflectionTestUtils.setField(request, "inttCd", HOME);
        ReflectionTestUtils.setField(request, "departmentId",
                jdbc.queryForObject("SELECT id FROM department WHERE department_code = 'INTERNAL'", Long.class));
        ReflectionTestUtils.setField(request, "hireDate", LocalDate.of(2027, 1, 4));
        return request;
    }

    private void useInternalDepartment() {
        jdbc.update("UPDATE `user` SET department_id = (SELECT id FROM department WHERE department_code = 'INTERNAL') WHERE id = ?", nurse);
    }

    private void use(String institution, boolean active) {
        jdbc.update("UPDATE institution SET is_active = ? WHERE institution_code = ?", active, institution);
    }

    private int activeSuspensionsAt(String institution) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM account_suspension WHERE user_id = ? AND intt_cd = ? AND active_owner IS NOT NULL",
                Integer.class, nurse, institution);
    }
}
