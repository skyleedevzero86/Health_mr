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
import com.sleekydz86.domain.user.service.AccountSuspensionService;
import com.sleekydz86.domain.user.service.UserService;
import com.sleekydz86.domain.user.type.SuspensionReason;
import com.sleekydz86.domain.user.type.SuspensionScope;
import com.sleekydz86.finance.permission.grant.FinancePermission;
import com.sleekydz86.finance.permission.grant.FinancePermissionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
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
    @DisplayName("정지 중에 퇴직 처리하면 정지 기록도 퇴직으로 끝난다")
    void retirementEndsSuspension() {
        // given
        suspensionService.suspend(admin, nurse, SuspensionReason.LEAVE, null);

        // when
        userService.retireUser(admin, nurse);

        // then
        assertThat(status()).isEqualTo("RETIRED");
        assertThat(jdbc.queryForObject("SELECT end_kind FROM account_suspension", String.class)).isEqualTo("RETIRED");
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
}
