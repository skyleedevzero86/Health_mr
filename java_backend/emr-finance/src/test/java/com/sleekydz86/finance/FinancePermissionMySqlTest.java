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

    private Long managerIn(String institution) {
        Long manager = userIn(institution);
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
        Long manager = managerIn("P002");
        Long staff = userIn("P002");

        // when
        var grant = permissionService.grant(manager, staff, FinancePermission.FEE_WAIVE, "면제 담당");
        boolean afterGrant = permissionService.isAllowed(staff, FinancePermission.FEE_WAIVE);
        permissionService.revoke(manager, grant.getGrantId(), "시험 회수");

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
        Long manager = managerIn("P004");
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
    @DisplayName("부여와 회수는 감사 기록을 남기고 마지막 권한 관리자는 회수할 수 없으며 두 번째 회수는 거부된다")
    void auditAndLastManagerProtection() {
        // given
        enter("P007");
        Long manager = managerIn("P007");
        Long staff = userIn("P007");
        var managerGrant = grantRepository.findByInstitutionCodeAndUserIdAndActiveMarker("P007", manager, 1).get(0);

        // when
        var grant = permissionService.grant(manager, staff, FinancePermission.FEE_WAIVE, "면제 담당");
        permissionService.revoke(manager, grant.getGrantId(), "시험 회수");

        // then
        assertThatThrownBy(() -> permissionService.revoke(manager, grant.getGrantId(), "시험 회수"))
                .isInstanceOf(com.sleekydz86.core.common.exception.custom.BusinessException.class);
        assertThatThrownBy(() -> permissionService.revoke(manager, managerGrant.getGrantId(), "시험 회수"))
                .isInstanceOf(com.sleekydz86.core.common.exception.custom.BusinessException.class);
        assertThat(permissionService.isAllowed(manager, FinancePermission.PERMISSION_MANAGE)).isTrue();
        assertThat(auditRepository.findAll().stream()
                .filter(audit -> "FinancePermissionGrant".equals(audit.getEntityType()))
                .filter(audit -> audit.getUserId().equals(manager))
                .count()).isEqualTo(2L);
    }

    @Test
    @DisplayName("기관에서 빠진 관리자는 남은 관리자로 세지 않는다")
    void departedManagerDoesNotCount() {
        // given
        enter("P010");
        Long manager = managerIn("P010");
        Long departed = managerIn("P010");
        userInstitutionRepository.deleteByUserId(departed);
        var managerGrant = grantRepository.findByInstitutionCodeAndUserIdAndActiveMarker("P010", manager, 1).get(0);

        // when
        // then
        assertThatThrownBy(() -> permissionService.revoke(manager, managerGrant.getGrantId(), "시험 회수"))
                .isInstanceOf(com.sleekydz86.core.common.exception.custom.BusinessException.class);
        assertThat(permissionService.isAllowed(manager, FinancePermission.PERMISSION_MANAGE)).isTrue();
    }

    @Test
    @DisplayName("관리자 셋에서 두 명이 서로를 동시에 회수하면 한 건만 성공하고 두 명이 남는다")
    void concurrentMutualRevokeKeepsOneManager() throws Exception {
        // given
        enter("P011");
        Long first = managerIn("P011");
        Long second = managerIn("P011");
        Long third = managerIn("P011");
        var firstGrant = grantRepository.findByInstitutionCodeAndUserIdAndActiveMarker("P011", first, 1).get(0);
        var secondGrant = grantRepository.findByInstitutionCodeAndUserIdAndActiveMarker("P011", second, 1).get(0);
        var start = new java.util.concurrent.CountDownLatch(1);
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);

        // when
        var results = new java.util.ArrayList<java.util.concurrent.Future<Boolean>>();
        for (var attempt : List.of(List.of(first, secondGrant.getGrantId()), List.of(second, firstGrant.getGrantId()))) {
            results.add(pool.submit(() -> {
                enter("P011");
                try {
                    start.await();
                    permissionService.revoke(attempt.get(0), attempt.get(1), "시험 회수");
                    return true;
                } catch (ForbiddenException | com.sleekydz86.core.common.exception.custom.BusinessException rejected) {
                    return false;
                } finally {
                    TenantContext.clear();
                }
            }));
        }
        start.countDown();
        int succeeded = 0;
        for (var result : results) {
            if (result.get(60, java.util.concurrent.TimeUnit.SECONDS)) {
                succeeded++;
            }
        }
        pool.shutdown();

        // then
        assertThat(succeeded).isEqualTo(1);
        assertThat(java.util.stream.Stream.of(first, second, third)
                .filter(manager -> permissionService.isAllowed(manager, FinancePermission.PERMISSION_MANAGE))
                .count()).isEqualTo(2L);
    }

    private List<Throwable> runTogether(String institution, List<Runnable> actions) throws Exception {
        var start = new java.util.concurrent.CountDownLatch(1);
        var pool = java.util.concurrent.Executors.newFixedThreadPool(actions.size());
        try {
            var results = new java.util.ArrayList<java.util.concurrent.Future<Throwable>>();
            for (Runnable action : actions) {
                results.add(pool.submit(() -> {
                    enter(institution);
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
    @DisplayName("관리자 셋에서 서로를 동시에 회수하는 일을 서른 번 반복해도 잠금 오류 없이 매번 한 건만 성공한다")
    void repeatedMutualRevokeNeverDeadlocks() throws Exception {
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
            List<Throwable> failures = runTogether(institution, List.of(
                    () -> permissionService.revoke(first, secondGrant, "시험 회수"),
                    () -> permissionService.revoke(second, firstGrant, "시험 회수")));

            // then
            failures.stream().filter(error -> !(error instanceof ForbiddenException))
                    .forEach(error -> lockErrors.add(institution + " " + error.getClass().getSimpleName()));
            assertThat(failures).hasSize(1);
            assertThat(activeManagers(institution, List.of(first, second, third))).isEqualTo(2L);
        }
        assertThat(lockErrors).isEmpty();
    }

    @Test
    @DisplayName("관리자가 둘뿐일 때 서로를 동시에 회수해도 한 명은 반드시 남는다")
    void lastManagerSurvivesConcurrentMutualRevoke() throws Exception {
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
                    () -> permissionService.revoke(first, secondGrant, "시험 회수"),
                    () -> permissionService.revoke(second, firstGrant, "시험 회수")));

            // then
            failures.stream().filter(error -> !(error instanceof ForbiddenException))
                    .forEach(error -> lockErrors.add(institution + " " + error.getClass().getSimpleName()));
            assertThat(activeManagers(institution, List.of(first, second))).isEqualTo(1L);
        }
        assertThat(lockErrors).isEmpty();
    }

    @Test
    @DisplayName("관리자가 스스로 물러나는 일이 동시에 일어나도 마지막 한 명은 남는다")
    void lastManagerSurvivesConcurrentSelfRevoke() throws Exception {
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
                    () -> permissionService.revoke(first, firstGrant, "시험 회수"),
                    () -> permissionService.revoke(second, secondGrant, "시험 회수")));

            // then
            failures.stream()
                    .filter(error -> !(error instanceof com.sleekydz86.core.common.exception.custom.BusinessException))
                    .forEach(error -> unexpected.add(institution + " " + error.getClass().getSimpleName()));
            assertThat(activeManagers(institution, List.of(first, second))).isEqualTo(1L);
        }
        assertThat(unexpected).isEmpty();
    }

    @Test
    @DisplayName("퇴직한 관리자만 남게 되는 회수는 거절된다")
    void retiredManagerDoesNotCountAsRemaining() {
        // given
        enter("P020");
        Long working = managerIn("P020");
        Long retired = managerIn("P020");
        new org.springframework.jdbc.core.JdbcTemplate(dataSource).update(
                "UPDATE user SET account_status = 'RETIRED' WHERE id = ?", retired);
        Long grantId = manageGrantOf("P020", working);

        // when
        Throwable thrown = org.assertj.core.api.Assertions.catchThrowable(
                () -> permissionService.revoke(working, grantId, "시험 회수"));

        // then
        assertThat(thrown).isInstanceOf(com.sleekydz86.core.common.exception.custom.BusinessException.class)
                .hasMessageContaining("마지막 권한 관리자");
        assertThat(permissionService.isAllowed(working, FinancePermission.PERMISSION_MANAGE)).isTrue();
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
            Long third = managerIn(institution);
            Long lateStaff = userIn(institution);
            Long firstGrant = manageGrantOf(institution, first);
            Long feeGrant = permissionService.grant(third, lateStaff, FinancePermission.FEE_WAIVE, "시험 부여").getGrantId();

            // when
            List<Throwable> failures = runTogether(institution, List.of(
                    () -> permissionService.revoke(second, firstGrant, "시험 회수"),
                    () -> permissionService.grant(third, earlyStaff, FinancePermission.FEE_WAIVE, "시험 부여"),
                    () -> permissionService.revoke(third, feeGrant, "시험 회수")));

            // then
            failures.forEach(error -> lockErrors.add(institution + " " + error.getClass().getSimpleName()));
            assertThat(activeManagers(institution, List.of(first, second, third))).isGreaterThanOrEqualTo(2L);
        }
        assertThat(lockErrors).isEmpty();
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
        Long manager = managerIn("P006");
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
