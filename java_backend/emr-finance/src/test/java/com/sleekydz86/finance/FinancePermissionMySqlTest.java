package com.sleekydz86.finance;

import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.lock.service.DistributedLockService;
import com.sleekydz86.core.lock.service.IdempotencyService;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.institution.entity.InstitutionEntity;
import com.sleekydz86.domain.institution.repository.InstitutionRepository;
import com.sleekydz86.domain.user.entity.UserInstitution;
import com.sleekydz86.domain.user.repository.UserInstitutionRepository;
import com.sleekydz86.finance.permission.grant.FinancePermission;
import com.sleekydz86.finance.permission.grant.FinancePermissionDenialRepository;
import com.sleekydz86.finance.permission.grant.FinancePermissionGrant;
import com.sleekydz86.finance.permission.grant.FinancePermissionGrantRepository;
import com.sleekydz86.finance.permission.grant.FinancePermissionService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.core.io.FileSystemResource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import javax.sql.DataSource;
import java.nio.file.Path;
import java.sql.Connection;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(classes = EmrFinanceApplicationTests.TestApp.class)
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = DirectMySqlTestSupport.ENABLE_VARIABLE, matches = "true")
class FinancePermissionMySqlTest {

    private static long sequence = 700000L;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        DirectMySqlTestSupport.register(registry);
    }

    @MockitoBean
    private DistributedLockService distributedLockService;

    @MockitoBean
    private IdempotencyService idempotencyService;

    @MockitoBean
    private RedisTemplate<String, Object> redisTemplate;

    @Autowired
    private FinancePermissionService permissionService;

    @Autowired
    private FinancePermissionGrantRepository grantRepository;

    @Autowired
    private FinancePermissionDenialRepository denialRepository;

    @Autowired
    private InstitutionRepository institutionRepository;

    @Autowired
    private UserInstitutionRepository userInstitutionRepository;

    @Autowired
    private com.sleekydz86.domain.user.repository.UserRepository userRepository;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private com.sleekydz86.core.audit.repository.AuditRepository auditRepository;

    @AfterEach
    void clear() {
        TenantContext.clear();
    }

    private static void enter(String institution) {
        TenantContext.clear();
        TenantContext.setTenantIds(List.of(institution));
        TenantContext.setTenantId(institution);
    }

    private Long userIn(String institution) {
        long id = sequence++;
        var user = userRepository.saveAndFlush(com.sleekydz86.domain.user.entity.UserEntity.builder()
                .role(com.sleekydz86.domain.user.type.RoleType.STAFF)
                .accountStatus(com.sleekydz86.domain.user.type.AccountStatus.ACTIVE)
                .loginId(com.sleekydz86.domain.common.valueobject.LoginId.of("perm" + id))
                .password(com.sleekydz86.domain.common.valueobject.Password.fromEncrypted("encoded-password"))
                .name("담당직원")
                .gender(com.sleekydz86.domain.user.type.Gender.MALE)
                .email(com.sleekydz86.domain.common.valueobject.Email.of("perm" + id + "@example.com"))
                .telNum(com.sleekydz86.domain.common.valueobject.PhoneNumber.of("010-4444-" + String.format("%04d", id % 10000)))
                .build());
        InstitutionEntity found = institutionRepository.findByInstitutionCode(institution)
                .orElseGet(() -> institutionRepository.saveAndFlush(InstitutionEntity.builder()
                        .institutionCode(institution).institutionName("시험기관" + institution).build()));
        userInstitutionRepository.saveAndFlush(UserInstitution.builder().user(user).institution(found).isPrimary(true).build());
        return user.getId();
    }

    private static void enterAsAdmin(String institution) {
        enter(institution);
        TenantContext.setAdmin(true);
    }

    private Long managerIn(String institution, FinancePermission... held) {
        Long manager = userIn(institution);
        for (FinancePermission permission : held) {
            grantRepository.saveAndFlush(FinancePermissionGrant.grant(institution, manager,
                    permission, manager, "담당 업무", LocalDateTime.now()));
        }
        grantRepository.saveAndFlush(FinancePermissionGrant.grant(institution, manager,
                FinancePermission.PERMISSION_MANAGE, manager, "시험 최초 부여", LocalDateTime.now()));
        return manager;
    }

    @Test
    @DisplayName("부여가 없으면 거부하고 같은 날 반복 거부는 한 줄에 횟수를 모은다")
    void deniedByDefaultAndAggregatesRepeatedDenials() {
        // given
        enter("P001");
        Long staff = userIn("P001");

        // when
        assertThatThrownBy(() -> permissionService.require(staff, FinancePermission.FEE_REFUND))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> permissionService.require(staff, FinancePermission.FEE_REFUND))
                .isInstanceOf(ForbiddenException.class);

        // then
        var denial = denialRepository.findByInstitutionCodeAndUserIdAndPermissionAndDeniedOn(
                "P001", staff, FinancePermission.FEE_REFUND, LocalDate.now()).orElseThrow();
        assertThat(denial.getAttemptCount()).isEqualTo(2L);
        assertThat(denial.getLastDeniedAt()).isAfterOrEqualTo(denial.getFirstDeniedAt());
    }

    @Test
    @DisplayName("권한 관리자가 부여하면 허용되고 회수하면 바로 거부된다")
    void grantThenRevoke() {
        // given
        enter("P002");
        Long manager = managerIn("P002", FinancePermission.FEE_WAIVE);
        Long staff = userIn("P002");

        // when
        var grant = permissionService.grant(manager, staff, FinancePermission.FEE_WAIVE, "면제 담당");
        boolean afterGrant = permissionService.isAllowed(staff, FinancePermission.FEE_WAIVE);
        permissionService.revoke(manager, grant.getGrantId(), null, "시험 회수");

        // then
        assertThat(afterGrant).isTrue();
        assertThat(permissionService.isAllowed(staff, FinancePermission.FEE_WAIVE)).isFalse();
    }

    @Test
    @DisplayName("권한 관리 권한이 없으면 부여할 수 없고 자기 자신에게도 줄 수 없다")
    void onlyManagerCanGrantAndNotToSelf() {
        // given
        enter("P003");
        Long manager = managerIn("P003");
        Long staff = userIn("P003");
        Long other = userIn("P003");

        // when
        // then
        assertThatThrownBy(() -> permissionService.grant(staff, other, FinancePermission.FEE_WAIVE, "사유"))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> permissionService.grant(manager, manager, FinancePermission.FEE_WAIVE, "사유"))
                .isInstanceOf(ForbiddenException.class);
        assertThat(permissionService.isAllowed(other, FinancePermission.FEE_WAIVE)).isFalse();
    }

    @Test
    @DisplayName("다른 기관의 부여와 다른 기관 사용자에게 부여는 허용되지 않는다")
    void institutionIsolation() {
        // given
        enter("P004");
        Long manager = managerIn("P004", FinancePermission.FEE_CANCEL);
        Long staff = userIn("P004");
        permissionService.grant(manager, staff, FinancePermission.FEE_CANCEL, "취소 담당");
        enter("P005");
        Long outsider = userIn("P005");

        // when
        // then
        assertThat(permissionService.isAllowed(staff, FinancePermission.FEE_CANCEL)).isFalse();
        enter("P004");
        assertThatThrownBy(() -> permissionService.grant(manager, outsider, FinancePermission.FEE_CANCEL, "사유"))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    @DisplayName("부여와 회수는 감사 기록을 남기고 두 번째 회수는 거부되며 자기 관리 권한은 내려놓을 수 없다")
    void auditAndDuplicateRevokeProtection() {
        // given
        enter("P007");
        Long manager = managerIn("P007", FinancePermission.FEE_WAIVE);
        Long staff = userIn("P007");
        Long managerGrant = manageGrantOf("P007", manager);

        // when
        var grant = permissionService.grant(manager, staff, FinancePermission.FEE_WAIVE, "면제 담당");
        permissionService.revoke(manager, grant.getGrantId(), null, "시험 회수");

        // then
        assertThatThrownBy(() -> permissionService.revoke(manager, grant.getGrantId(), null, "시험 회수"))
                .isInstanceOf(com.sleekydz86.core.common.exception.custom.BusinessException.class);
        assertThatThrownBy(() -> permissionService.revoke(manager, managerGrant, null, "시험 회수"))
                .isInstanceOf(ForbiddenException.class);
        assertThat(permissionService.isAllowed(manager, FinancePermission.PERMISSION_MANAGE)).isTrue();
        assertThat(revokeAudits(managerGrant)).isZero();
        assertThat(auditRepository.findAll().stream()
                .filter(audit -> "FinancePermissionGrant".equals(audit.getEntityType()))
                .filter(audit -> audit.getUserId().equals(manager))
                .count()).isEqualTo(2L);
    }

    @Test
    @DisplayName("기관에서 빠진 관리자가 함께 있어도 스스로 내려놓을 수 없다")
    void cannotStepDownBesideDepartedManager() {
        // given
        enter("P010");
        Long manager = managerIn("P010");
        Long departed = managerIn("P010");
        userInstitutionRepository.deleteByUserId(departed);
        var managerGrant = grantRepository.findByInstitutionCodeAndUserIdAndActiveMarker("P010", manager, 1).get(0);

        // when
        // then
        assertThatThrownBy(() -> permissionService.revoke(manager, managerGrant.getGrantId(), null, "시험 회수"))
                .isInstanceOf(ForbiddenException.class);
        assertThat(permissionService.isAllowed(manager, FinancePermission.PERMISSION_MANAGE)).isTrue();
        assertThat(revokeAudits(managerGrant.getGrantId())).isZero();
    }

    @Test
    @DisplayName("시스템 관리자 둘이 같은 권한 관리자를 동시에 회수하면 한 건만 성공하고 나머지 관리자는 남는다")
    void concurrentAdminRevokeOfSameGrantSucceedsOnce() throws Exception {
        // given
        enter("P011");
        Long first = managerIn("P011");
        Long second = managerIn("P011");
        Long third = managerIn("P011");
        Long firstGrant = manageGrantOf("P011", first);

        // when
        List<Throwable> failures = runTogetherAs(() -> enterAsAdmin("P011"), List.of(
                () -> permissionService.revoke(9001L, firstGrant, null, "담당 변경"),
                () -> permissionService.revoke(9002L, firstGrant, null, "담당 변경")));

        // then
        assertThat(failures).hasSize(1);
        assertThat(failures.get(0)).isInstanceOf(com.sleekydz86.core.common.exception.custom.BusinessException.class);
        assertThat(activeManagers("P011", List.of(first, second, third))).isEqualTo(2L);
        assertThat(permissionService.isAllowed(first, FinancePermission.PERMISSION_MANAGE)).isFalse();
    }

    private List<Throwable> runTogether(String institution, List<Runnable> actions) throws Exception {
        return runTogetherAs(() -> enter(institution), actions);
    }

    private List<Throwable> runTogetherAs(Runnable context, List<Runnable> actions) throws Exception {
        var start = new java.util.concurrent.CountDownLatch(1);
        var pool = java.util.concurrent.Executors.newFixedThreadPool(actions.size());
        try {
            var results = new java.util.ArrayList<java.util.concurrent.Future<Throwable>>();
            for (Runnable action : actions) {
                results.add(pool.submit(() -> {
                    context.run();
                    try {
                        start.await();
                        action.run();
                        return null;
                    } catch (Throwable error) {
                        return error;
                    } finally {
                        TenantContext.clear();
                    }
                }));
            }
            start.countDown();
            var failures = new java.util.ArrayList<Throwable>();
            for (var result : results) {
                Throwable error = result.get(60, java.util.concurrent.TimeUnit.SECONDS);
                if (error != null) {
                    failures.add(error);
                }
            }
            return failures;
        } finally {
            pool.shutdown();
        }
    }

    private Long manageGrantOf(String institution, Long userId) {
        return grantRepository.findByInstitutionCodeAndUserIdAndActiveMarker(institution, userId, 1).stream()
                .filter(grant -> grant.getPermission() == FinancePermission.PERMISSION_MANAGE)
                .findFirst().orElseThrow().getGrantId();
    }

    private long activeManagers(String institution, List<Long> users) {
        enter(institution);
        return users.stream()
                .filter(user -> permissionService.isAllowed(user, FinancePermission.PERMISSION_MANAGE))
                .count();
    }

    @Test
    @DisplayName("시스템 관리자가 서로 다른 권한 관리자를 동시에 회수하는 일을 서른 번 반복해도 잠금 오류 없이 지정한 두 명만 빠진다")
    void repeatedAdminRevokeNeverDeadlocks() throws Exception {
        // given
        List<String> lockErrors = new java.util.ArrayList<>();

        for (int round = 0; round < 30; round++) {
            String institution = "R" + (100 + round);
            enter(institution);
            Long first = managerIn(institution);
            Long second = managerIn(institution);
            Long third = managerIn(institution);
            Long firstGrant = manageGrantOf(institution, first);
            Long secondGrant = manageGrantOf(institution, second);

            // when
            List<Throwable> failures = runTogetherAs(() -> enterAsAdmin(institution), List.of(
                    () -> permissionService.revoke(9001L, secondGrant, null, "시험 회수"),
                    () -> permissionService.revoke(9002L, firstGrant, null, "시험 회수")));

            // then
            failures.stream().forEach(error -> lockErrors.add(institution + " " + error.getClass().getSimpleName()));
            assertThat(failures).isEmpty();
            assertThat(activeManagers(institution, List.of(first, second, third))).isEqualTo(1L);
        }
        assertThat(lockErrors).isEmpty();
    }

    @Test
    @DisplayName("권한 관리자끼리 서로를 동시에 회수하려 하면 둘 다 거부되고 둘 다 남는다")
    void managersCannotRevokeEachOther() throws Exception {
        // given
        List<String> lockErrors = new java.util.ArrayList<>();

        for (int round = 0; round < 30; round++) {
            String institution = "S" + (100 + round);
            enter(institution);
            Long first = managerIn(institution);
            Long second = managerIn(institution);
            Long firstGrant = manageGrantOf(institution, first);
            Long secondGrant = manageGrantOf(institution, second);

            // when
            List<Throwable> failures = runTogether(institution, List.of(
                    () -> permissionService.revoke(first, secondGrant, null, "시험 회수"),
                    () -> permissionService.revoke(second, firstGrant, null, "시험 회수")));

            // then
            failures.stream().filter(error -> !(error instanceof ForbiddenException))
                    .forEach(error -> lockErrors.add(institution + " " + error.getClass().getSimpleName()));
            assertThat(failures).hasSize(2);
            assertThat(activeManagers(institution, List.of(first, second))).isEqualTo(2L);
        }
        assertThat(lockErrors).isEmpty();
    }

    @Test
    @DisplayName("권한 관리자들이 동시에 스스로 내려놓으려 해도 모두 거부되고 모두 남는다")
    void concurrentSelfRevokeIsAlwaysRefused() throws Exception {
        // given
        List<String> unexpected = new java.util.ArrayList<>();

        for (int round = 0; round < 30; round++) {
            String institution = "T" + (100 + round);
            enter(institution);
            Long first = managerIn(institution);
            Long second = managerIn(institution);
            Long firstGrant = manageGrantOf(institution, first);
            Long secondGrant = manageGrantOf(institution, second);

            // when
            List<Throwable> failures = runTogether(institution, List.of(
                    () -> permissionService.revoke(first, firstGrant, null, "시험 회수"),
                    () -> permissionService.revoke(second, secondGrant, null, "시험 회수")));

            // then
            failures.stream()
                    .filter(error -> !(error instanceof ForbiddenException))
                    .forEach(error -> unexpected.add(institution + " " + error.getClass().getSimpleName()));
            assertThat(failures).hasSize(2);
            assertThat(activeManagers(institution, List.of(first, second))).isEqualTo(2L);
            assertThat(revokeAudits(firstGrant) + revokeAudits(secondGrant)).isZero();
        }
        assertThat(unexpected).isEmpty();
    }

    @Test
    @DisplayName("퇴직한 관리자가 함께 있어도 스스로 내려놓을 수 없다")
    void cannotStepDownBesideRetiredManager() {
        // given
        enter("P020");
        Long working = managerIn("P020");
        Long retired = managerIn("P020");
        new org.springframework.jdbc.core.JdbcTemplate(dataSource).update(
                "UPDATE user SET account_status = 'RETIRED' WHERE id = ?", retired);
        Long grantId = manageGrantOf("P020", working);

        // when
        Throwable thrown = org.assertj.core.api.Assertions.catchThrowable(
                () -> permissionService.revoke(working, grantId, null, "시험 회수"));

        // then
        assertThat(thrown).isInstanceOf(ForbiddenException.class);
        assertThat(permissionService.isAllowed(working, FinancePermission.PERMISSION_MANAGE)).isTrue();
        assertThat(revokeAudits(grantId)).isZero();
    }

    @Test
    @DisplayName("부여와 관리자 회수와 일반 권한 회수가 겹쳐도 잠금 오류가 없다")
    void grantAndRevokeTogetherNeverDeadlock() throws Exception {
        // given
        List<String> lockErrors = new java.util.ArrayList<>();

        for (int round = 0; round < 30; round++) {
            String institution = "U" + (100 + round);
            enter(institution);
            Long earlyStaff = userIn(institution);
            Long first = managerIn(institution);
            Long second = managerIn(institution);
            Long third = managerIn(institution, FinancePermission.FEE_WAIVE);
            Long lateStaff = userIn(institution);
            Long firstGrant = manageGrantOf(institution, first);
            Long feeGrant = permissionService.grant(third, lateStaff, FinancePermission.FEE_WAIVE, "시험 부여").getGrantId();

            // when
            List<Throwable> failures = runTogether(institution, List.of(
                    () -> {
                        enterAsAdmin(institution);
                        permissionService.revoke(9001L, firstGrant, null, "시험 회수");
                    },
                    () -> permissionService.grant(third, earlyStaff, FinancePermission.FEE_WAIVE, "시험 부여"),
                    () -> permissionService.revoke(third, feeGrant, null, "시험 회수")));

            // then
            failures.forEach(error -> lockErrors.add(institution + " " + error.getClass().getSimpleName()));
            assertThat(activeManagers(institution, List.of(first, second, third))).isGreaterThanOrEqualTo(2L);
        }
        assertThat(lockErrors).isEmpty();
    }

    private long revokeAudits(Long grantId) {
        return auditRepository.findAll().stream()
                .filter(audit -> "FinancePermissionGrant".equals(audit.getEntityType()))
                .filter(audit -> "UPDATE".equals(audit.getActionType()))
                .filter(audit -> String.valueOf(grantId).equals(audit.getEntityId()))
                .count();
    }

    @Test
    @DisplayName("시스템 관리자는 마지막 권한 관리자도 회수하고 다시 지정할 수 있으며 새 관리자는 권한을 줄 수 있다")
    void adminRestoresManagementAfterLastRevoke() {
        // given
        enter("P021");
        Long last = managerIn("P021");
        Long next = userIn("P021");
        Long staff = userIn("P021");
        Long lastGrant = manageGrantOf("P021", last);

        // when
        enterAsAdmin("P021");
        permissionService.revoke(9001L, lastGrant, null, "담당 변경");
        long remaining = activeManagers("P021", List.of(last, next, staff));
        enterAsAdmin("P021");
        permissionService.grant(9001L, next, FinancePermission.PERMISSION_MANAGE, "담당 지정");
        permissionService.grant(9001L, next, FinancePermission.FEE_WAIVE, "담당 지정");
        enter("P021");
        permissionService.grant(next, staff, FinancePermission.FEE_WAIVE, "업무 분담");

        // then
        assertThat(remaining).isZero();
        assertThat(revokeAudits(lastGrant)).isEqualTo(1L);
        assertThat(permissionService.isAllowed(staff, FinancePermission.FEE_WAIVE)).isTrue();
        assertThatThrownBy(() -> permissionService.grant(last, staff, FinancePermission.FEE_REFUND, "업무 분담"))
                .isInstanceOf(ForbiddenException.class);
    }

    @Test
    @DisplayName("시스템 관리자의 회수와 본인의 회수가 서른 번 겹쳐도 관리자 회수만 한 번 기록되고 잠금 오류가 없다")
    void adminRevokeRacesWithSelfRevoke() throws Exception {
        // given
        List<String> unexpected = new java.util.ArrayList<>();

        for (int round = 0; round < 30; round++) {
            String institution = "V" + (100 + round);
            enter(institution);
            Long first = managerIn(institution);
            Long second = managerIn(institution);
            Long firstGrant = manageGrantOf(institution, first);

            // when
            List<Throwable> failures = runTogether(institution, List.of(
                    () -> {
                        enterAsAdmin(institution);
                        permissionService.revoke(9001L, firstGrant, null, "담당 변경");
                    },
                    () -> permissionService.revoke(first, firstGrant, null, "시험 회수")));

            // then
            failures.stream()
                    .filter(error -> !(error instanceof ForbiddenException
                            || error instanceof com.sleekydz86.core.common.exception.custom.BusinessException))
                    .forEach(error -> unexpected.add(institution + " " + error.getClass().getSimpleName()));
            assertThat(failures).hasSize(1);
            assertThat(activeManagers(institution, List.of(first, second))).isEqualTo(1L);
            assertThat(revokeAudits(firstGrant)).isEqualTo(1L);
            assertThat(grantRepository.findById(firstGrant).orElseThrow().getRevokedBy()).isEqualTo(9001L);
        }
        assertThat(unexpected).isEmpty();
    }

    @Test
    @DisplayName("자기 부여와 다른 기관 사용자 지정 시도도 거부 기록이 남는다")
    void selfAndForeignAttemptsAreRecorded() {
        // given
        enter("P008");
        Long manager = managerIn("P008");
        enter("P009");
        Long outsider = userIn("P009");
        enter("P008");

        // when
        assertThatThrownBy(() -> permissionService.grant(manager, manager, FinancePermission.FEE_WAIVE, "사유"))
                .isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> permissionService.grant(manager, outsider, FinancePermission.FEE_WAIVE, "사유"))
                .isInstanceOf(NotFoundException.class);

        // then
        assertThat(denialRepository.findByInstitutionCodeAndUserIdAndPermissionAndDeniedOn(
                "P008", manager, FinancePermission.PERMISSION_MANAGE, LocalDate.now()).orElseThrow().getAttemptCount())
                .isEqualTo(2L);
    }

    @Test
    @DisplayName("표를 지우고 마이그레이션 SQL 로 다시 만든 표에서도 부여와 거부 집계가 동작하고 재실행이 안전하다")
    void migrationScriptsBuildUsableTables() throws Exception {
        // given
        try (Connection connection = dataSource.getConnection()) {
            DirectMySqlTestSupport.requireAllowedConnection(connection);
            try (var statement = connection.createStatement()) {
                statement.execute("DROP TABLE finance_permission_grant");
                statement.execute("DROP TABLE finance_permission_denial");
            }

            // when
            for (int round = 0; round < 2; round++) {
                for (String file : List.of("V42__Create_finance_permission_grant_table.sql",
                        "V43__Create_finance_permission_denial_table.sql")) {
                    ScriptUtils.executeSqlScript(connection, new FileSystemResource(Path.of("..", "db", "mysql", "migration", file)));
                }
            }
        }
        enter("P006");
        Long manager = managerIn("P006", FinancePermission.FEE_REFUND);
        Long staff = userIn("P006");

        // then
        permissionService.grant(manager, staff, FinancePermission.FEE_REFUND, "환불 담당");
        assertThat(permissionService.isAllowed(staff, FinancePermission.FEE_REFUND)).isTrue();
        assertThatThrownBy(() -> permissionService.require(staff, FinancePermission.FEE_CANCEL))
                .isInstanceOf(ForbiddenException.class);
        assertThat(denialRepository.findByInstitutionCodeAndUserIdAndPermissionAndDeniedOn(
                "P006", staff, FinancePermission.FEE_CANCEL, LocalDate.now())).isPresent();
    }
}
