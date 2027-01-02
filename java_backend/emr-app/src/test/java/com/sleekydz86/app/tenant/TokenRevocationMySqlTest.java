package com.sleekydz86.app.tenant;

import com.sleekydz86.app.testsupport.RejectionReasons;
import org.junit.jupiter.api.extension.ExtendWith;
import com.sleekydz86.core.testsupport.MigrationSql;
import com.sleekydz86.app.EmrApplication;
import com.sleekydz86.core.config.PrefixedStringRedisSerializer;
import com.sleekydz86.core.security.jwt.JwtUtil;
import com.sleekydz86.core.security.jwt.TokenRevocationStore;
import com.sleekydz86.core.security.jwt.valueobject.RefreshToken;
import com.sleekydz86.core.testsupport.EnabledOnMySqlTarget;
import com.sleekydz86.core.testsupport.MySqlTarget;
import com.sleekydz86.core.testsupport.RedisTarget;
import com.sleekydz86.domain.auth.service.RefreshTokenService;
import com.sleekydz86.domain.auth.service.TokenRevocationStoreImpl;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.core.io.FileSystemResource;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import javax.sql.DataSource;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Date;
import java.sql.Connection;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;

@SpringBootTest(classes = {EmrApplication.class, TokenRevocationMySqlTest.RedisWiring.class},
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"management.server.port=0", "management.server.address=127.0.0.1", "app.scheduling.enabled=false",
                "rate-limit.per-user=1000000", "rate-limit.per-institution=1000000"})
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@EnabledOnMySqlTarget
@ExtendWith(RejectionReasons.class)
class TokenRevocationMySqlTest {

    private static final String HOME = "T001";
    private static final String READ = "/api/patient?page=0&size=1";

    static final MySqlTarget MYSQL = MySqlTarget.of("mysql:8.4")
            .withDatabaseName("tenant_repro")
            .withUsername("test")
            .withPassword("test");

    static final RedisTarget REDIS = RedisTarget.of("redis:7-alpine");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.mysql.url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.mysql.jdbc-url", MYSQL::getJdbcUrl);
        registry.add("spring.datasource.mysql.username", MYSQL::getUsername);
        registry.add("spring.datasource.mysql.password", MYSQL::getPassword);
        registry.add("spring.datasource.mysql.driver-class-name", MYSQL::getDriverClassName);
        registry.add("spring.jpa.properties.hibernate.dialect", () -> "org.hibernate.dialect.MySQLDialect");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "create-drop");
    }

    static class BreakableRedis extends LettuceConnectionFactory {
        private volatile boolean down;

        BreakableRedis(RedisStandaloneConfiguration configuration) {
            super(configuration);
        }

        @Override
        public RedisConnection getConnection() {
            if (down) {
                throw new RedisConnectionFailureException("끊긴 상태");
            }
            return super.getConnection();
        }
    }

    @TestConfiguration
    static class RedisWiring {
        @Bean
        BreakableRedis redisConnectionFactory() {
            return new BreakableRedis(REDIS.configuration());
        }

        @Bean
        StringRedisTemplate stringRedisTemplate(RedisConnectionFactory factory) {
            StringRedisTemplate template = new StringRedisTemplate();
            template.setKeySerializer(new PrefixedStringRedisSerializer());
            template.setHashKeySerializer(new PrefixedStringRedisSerializer());
            template.setConnectionFactory(factory);
            template.afterPropertiesSet();
            return template;
        }
    }

    private record Login(String access, String refresh) {
    }

    @Value("${local.server.port}")
    private int serverPort;

    @Autowired
    private JwtUtil jwtUtil;

    @Autowired
    private BreakableRedis redis;

    @MockitoSpyBean
    private com.sleekydz86.core.audit.service.AuditService auditService;

    @Autowired
    private org.springframework.security.crypto.password.PasswordEncoder passwordEncoder;

    @Autowired
    private com.sleekydz86.domain.user.service.EmailOwnershipService emailOwnershipService;

    @Autowired
    private com.sleekydz86.domain.auth.service.EmailVerificationService emailVerificationService;

    @Autowired
    private com.sleekydz86.domain.auth.service.AuthService authService;

    @MockitoSpyBean
    private RefreshTokenService refreshTokenService;

    @MockitoSpyBean
    private com.sleekydz86.domain.auth.service.AccountLockService accountLockService;

    @Autowired
    private com.sleekydz86.domain.user.service.UserService userService;

    @Autowired
    private com.sleekydz86.domain.institution.service.InstitutionService institutionService;

    @Autowired
    private com.sleekydz86.domain.user.repository.UserRepository userRepository;

    @org.springframework.test.context.bean.override.mockito.MockitoBean
    private com.sleekydz86.core.notification.service.NotificationService notificationService;

    @Autowired
    private com.sleekydz86.core.security.jwt.TokenBlacklistService blacklist;

    @Autowired
    private org.springframework.transaction.PlatformTransactionManager transactionManager;

    @MockitoSpyBean
    private TokenRevocationStoreImpl store;

    @Autowired
    @Qualifier("mysqlDataSource")
    private DataSource dataSource;

    private final HttpClient client = HttpClient.newHttpClient();
    private JdbcTemplate jdbc;
    private Long admin;
    private Long staff;

    @BeforeEach
    void seed() {
        jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("DROP TABLE IF EXISTS token_revocation");
        for (int i = 0; i < 2; i++) {
            new ResourceDatabasePopulator(new FileSystemResource(
                    MigrationSql.upgrade("create_token_revocation_table"))).execute(dataSource);
        }
        clear();
        jdbc.update("INSERT INTO institution (institution_code, institution_name, is_active, intt_cd, created_date, last_modified_date) "
                + "VALUES (?, '합성 병원 일', true, ?, NOW(6), NOW(6))", HOME, HOME);
        admin = user("revoke-admin", "ADMIN");
        staff = user("revoke-staff", "STAFF");
        jdbc.update("INSERT INTO user_institution (user_id, institution_id, is_primary, created_date, last_modified_date) "
                + "SELECT ?, institution_id, true, NOW(6), NOW(6) FROM institution", staff);
    }

    @AfterEach
    void clear() {
        ((java.util.Map<?, ?>) org.springframework.test.util.ReflectionTestUtils.getField(blacklist, "unfinishedLogouts")).clear();
        reset(store, refreshTokenService, accountLockService, auditService);
        redis.down = false;
        REDIS.clear(redis);
        for (String table : List.of("token_revocation", "audit_log", "attendance", "employment_history", "finance_permission_grant", "institution_department", "user_institution", "`user`", "institution")) {
            jdbc.update("DELETE FROM " + table);
        }
        jdbc.update("DELETE FROM department");
    }

    @Test
    @DisplayName("로그아웃하면 그 로그인만 막히고 같은 직원의 다른 로그인은 그대로 쓰며 토큰 원문은 표에 없다")
    void logoutRevokesOnlyThatLogin() throws Exception {
        // given
        Login first = login(staff, "STAFF");
        Login second = login(staff, "STAFF");
        int before = read(first).statusCode();

        // when
        int logout = logout(first).statusCode();
        HttpResponse<String> after = read(first);

        // then
        assertThat(before).isEqualTo(200);
        assertThat(logout).isLessThan(300);
        assertThat(after.statusCode()).isEqualTo(401);
        assertThat(after.body()).contains("TOKEN_REVOKED");
        assertThat(refresh(first).statusCode()).isEqualTo(401);
        assertThat(read(second).statusCode()).isEqualTo(200);
        assertThat(jdbc.queryForList("SELECT revocation_key FROM token_revocation", String.class))
                .hasSize(1).allMatch(key -> key.startsWith("S:") && key.length() == 38 && !first.access().contains(key.substring(2)));
    }

    @Test
    @DisplayName("Redis 가 끊긴 동안 로그아웃하면 DB 에 남아 끊긴 동안에도 되살아난 뒤에도 액세스 토큰과 갱신 토큰이 모두 거절된다")
    void logoutDuringRedisOutageSurvivesRecovery() throws Exception {
        // given
        Login target = login(staff, "STAFF");
        Login other = login(staff, "STAFF");
        redis.down = true;

        // when
        int logout = logout(target).statusCode();
        int during = read(target).statusCode();
        int otherDuring = read(other).statusCode();
        HttpResponse<String> refreshDuring = refresh(other);
        redis.down = false;
        boolean stillInRedis = refreshTokenService.validateRefreshToken(target.refresh());
        int afterAccess = read(target).statusCode();
        int afterRefresh = refresh(target).statusCode();
        int otherRefresh = refresh(other).statusCode();

        // then
        assertThat(logout).isLessThan(300);
        assertThat(during).isEqualTo(401);
        assertThat(otherDuring).isEqualTo(200);
        assertThat(refreshDuring.statusCode()).isEqualTo(503);
        assertThat(refreshDuring.body()).contains("TOKEN_CHECK_UNAVAILABLE");
        assertThat(stillInRedis).as("Redis 반영은 실패한 상태").isTrue();
        assertThat(List.of(afterAccess, afterRefresh)).containsOnly(401);
        assertThat(otherRefresh).isEqualTo(200);
    }

    @Test
    @DisplayName("Redis 가 끊긴 동안에도 직원 정지가 저장되고 그 직원의 모든 로그인이 되살아난 뒤까지 거절된다")
    void suspensionDuringRedisOutageRevokesEveryLogin() throws Exception {
        // given
        Login first = login(staff, "STAFF");
        Login second = login(staff, "STAFF");
        Login manager = login(admin, "ADMIN");
        redis.down = true;

        // when
        int suspended = send("POST", "/api/users/" + staff + "/deactivate", manager.access(), "").statusCode();
        List<Integer> during = List.of(read(first).statusCode(), read(second).statusCode());
        redis.down = false;
        List<Integer> after = List.of(read(first).statusCode(), read(second).statusCode(),
                refresh(first).statusCode(), refresh(second).statusCode());

        // then
        assertThat(suspended).isLessThan(300);
        assertThat(status()).isEqualTo("SUSPENDED");
        assertThat(during).containsOnly(401);
        assertThat(after).containsOnly(401);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM token_revocation WHERE revocation_key = ?", Integer.class, "U:" + staff))
                .isEqualTo(1);
    }

    @Test
    @DisplayName("정지했다가 다시 사용하게 해도 정지 전 로그인은 살아나지 않는다")
    void reactivationDoesNotReviveOldLogin() throws Exception {
        // given
        Login old = login(staff, "STAFF");
        send("POST", "/api/users/" + staff + "/deactivate", login(admin, "ADMIN").access(), "");

        // when
        jdbc.update("UPDATE `user` SET account_status = 'ACTIVE' WHERE id = ?", staff);

        // then
        assertThat(read(old).statusCode()).isEqualTo(401);
        assertThat(refresh(old).statusCode()).isEqualTo(401);
    }

    @Test
    @DisplayName("갱신한 뒤 로그아웃하면 갱신 전에 받은 액세스 토큰도 함께 막힌다")
    void logoutAfterRefreshRevokesOlderAccessToken() throws Exception {
        // given
        Login before = login(staff, "STAFF");
        var body = new com.fasterxml.jackson.databind.ObjectMapper().readTree(refresh(before).body());
        Login renewed = new Login(body.path("accessToken").asText(), body.path("refreshToken").asText());
        int usable = read(renewed).statusCode();

        // when
        logout(renewed);

        // then
        assertThat(usable).isEqualTo(200);
        assertThat(read(before).statusCode()).isEqualTo(401);
        assertThat(read(renewed).statusCode()).isEqualTo(401);
    }

    @Test
    @DisplayName("비밀번호 초기화와 역할 변경과 병원 사용 중지도 Redis 가 끊긴 채로 그전 로그인을 모두 막는다")
    void otherAccountChangesRevokeLogins() throws Exception {
        // given
        String manager = login(admin, "ADMIN").access();
        Long institution = jdbc.queryForObject("SELECT institution_id FROM institution", Long.class);
        List<Runnable> changes = List.of(
                () -> resetPassword(manager),
                () -> {
                    com.sleekydz86.core.tenant.TenantContext.setAdmin(true);
                    com.sleekydz86.core.tenant.TenantContext.setTenantIds(List.of(HOME));
                    com.sleekydz86.core.tenant.TenantContext.setTenantId(HOME);
                    try {
                        userService.changeUserRole(admin, staff, com.sleekydz86.domain.user.type.RoleType.NURSE);
                    } finally {
                        com.sleekydz86.core.tenant.TenantContext.clear();
                    }
                },
                () -> institutionService.deactivate(admin, institution));

        // when
        List<Integer> before = new java.util.ArrayList<>();
        List<Integer> after = new java.util.ArrayList<>();
        for (Runnable change : changes) {
            Login login = login(staff, "STAFF");
            before.add(read(login).statusCode());
            redis.down = true;
            change.run();
            HttpResponse<String> refused = read(login);
            after.add(refused.statusCode());
            assertThat(refused.body()).contains("TOKEN_REVOKED");
            redis.down = false;
            after.add(refresh(login).statusCode());
            awaitSecondRecord();
        }

        // then
        assertThat(before).containsOnly(200);
        assertThat(after).hasSize(6).containsOnly(401);
        assertThat(read(new Login(manager, "")).statusCode()).as("관리자 로그인은 끊기지 않고 중지된 병원 선택만 풀림").isEqualTo(403);
    }

    @Test
    @DisplayName("갱신하는 도중에 비밀번호가 바뀌면 그 뒤에 발급된 토큰도 쓸 수 없다")
    void refreshRacingWithPasswordChangeIsRevoked() throws Exception {
        // given
        Login login = login(staff, "STAFF");
        String manager = login(admin, "ADMIN").access();
        org.mockito.Mockito.doAnswer(call -> {
            resetPassword(manager);
            awaitSecondRecord();
            pause(1_500);
            return call.callRealMethod();
        }).when(refreshTokenService).consumeRefreshToken(login.refresh());

        // when
        HttpResponse<String> renewed = refresh(login);
        var body = new com.fasterxml.jackson.databind.ObjectMapper().readTree(renewed.body());

        // then
        assertThat(renewed.statusCode()).as("소비 전에 바뀌어도 갱신 자체는 끝남").isEqualTo(200);
        assertThat(read(new Login(body.path("accessToken").asText(), "")).statusCode()).isEqualTo(401);
        assertThat(refresh(new Login("", body.path("refreshToken").asText())).statusCode()).isEqualTo(401);
    }

    @Test
    @DisplayName("관리자가 병원을 바꾸는 도중에 비밀번호가 바뀌면 바꾼 뒤 받은 토큰도 쓸 수 없다")
    void switchRacingWithPasswordChangeIsRevoked() throws Exception {
        // given
        Login login = login(admin, "ADMIN");
        org.mockito.Mockito.doAnswer(call -> {
            java.util.concurrent.CompletableFuture.runAsync(() -> blacklist.revokeUserTokens(admin)).join();
            pause(20);
            return call.callRealMethod();
        }).when(refreshTokenService).consumeRefreshToken(login.refresh());

        // when
        HttpResponse<String> switched = send("POST", "/api/institution-selection", login.access(),
                "{\"institutionCode\":\"" + HOME + "\",\"refreshToken\":\"" + login.refresh() + "\"}");
        String access = new com.fasterxml.jackson.databind.ObjectMapper().readTree(switched.body()).path("accessToken").asText();

        // then
        assertThat(switched.statusCode()).isEqualTo(200);
        assertThat(read(new Login(access, "")).body()).contains("TOKEN_REVOKED");
    }

    @Test
    @DisplayName("옛 비밀번호를 확인한 뒤 로그인이 끝나기 전에 비밀번호가 바뀌면 그 로그인은 쓸 수 없다")
    void loginRacingWithPasswordChangeIsRevoked() throws Exception {
        // given
        String manager = login(admin, "ADMIN").access();
        resetPassword(manager);
        awaitSecondRecord();
        org.mockito.Mockito.doAnswer(call -> {
            resetPassword(manager);
            awaitSecondRecord();
            pause(20);
            return call.callRealMethod();
        }).when(accountLockService).clearFailedAttempts("revoke-staff");

        // when
        HttpResponse<String> logged = send("POST", "/api/auth/login", null,
                "{\"loginId\":\"revoke-staff\",\"password\":\"Renewedpass9!\"}");
        String access = new com.fasterxml.jackson.databind.ObjectMapper().readTree(logged.body()).path("accessToken").asText();

        // then
        assertThat(logged.statusCode()).isEqualTo(200);
        assertThat(read(new Login(access, "")).body()).contains("TOKEN_REVOKED");
    }

    @Test
    @DisplayName("연결 수보다 많은 직원 폐기가 한꺼번에 와도 서로 기다리다 멈추지 않고 저장 뒤 시각까지 모두 적힌다")
    void manyRevocationsDoNotStarveConnections() throws Exception {
        // given
        var transaction = new org.springframework.transaction.support.TransactionTemplate(transactionManager);
        var ready = new java.util.concurrent.CyclicBarrier(10);
        Login bystander = login(staff, "STAFF");
        List<Long> committing = new java.util.concurrent.CopyOnWriteArrayList<>();
        List<Long> targets = java.util.stream.LongStream.rangeClosed(90_001, 90_010).boxed().toList();
        long started = System.nanoTime();

        // when
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(10)) {
            List<java.util.concurrent.Future<Long>> results = targets.stream().map(id -> pool.submit(() ->
                    transaction.execute(status -> {
                        blacklist.revokeUserTokens(id);
                        try {
                            ready.await(20, java.util.concurrent.TimeUnit.SECONDS);
                        } catch (Exception exception) {
                            throw new IllegalStateException(exception);
                        }
                        pause(200);
                        committing.add(System.currentTimeMillis());
                        return id;
                    }))).toList();
            for (var result : results) {
                result.get(25, java.util.concurrent.TimeUnit.SECONDS);
            }
        }
        int during = read(bystander).statusCode();

        // then
        assertThat(java.time.Duration.ofNanos(System.nanoTime() - started)).isLessThan(java.time.Duration.ofSeconds(20));
        assertThat(during).isEqualTo(200);
        org.mockito.Mockito.verify(store, org.mockito.Mockito.timeout(5_000).times(20)).revokeUsers(any(), any());
        pause(300);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM token_revocation WHERE user_id > 90000", Integer.class)).isEqualTo(10);
        assertThat(jdbc.queryForObject("SELECT MIN(revoked_at_ms) FROM token_revocation WHERE user_id > 90000", Long.class))
                .as("저장을 끝낸 시각까지 올라감").isGreaterThanOrEqualTo(java.util.Collections.min(committing));
    }

    @Test
    @DisplayName("폐기 확인도 되지 않으면 401 이 아니라 503 과 다시 시도할 시간을 주고 환자 정보는 주지 않는다")
    void unknownRevocationIsServiceUnavailable() throws Exception {
        // given
        Login login = login(staff, "STAFF");
        redis.down = true;
        java.util.concurrent.atomic.AtomicBoolean insideTransaction = new java.util.concurrent.atomic.AtomicBoolean();
        org.mockito.Mockito.doAnswer(call -> {
            insideTransaction.compareAndSet(false, !Thread.currentThread().getName().equals("token-check"));
            throw new DataAccessResourceFailureException("연결 실패");
        }).when(store).find(any(), any());

        // when
        HttpResponse<String> response = read(login);
        HttpResponse<String> renewed = refresh(login);

        // then
        assertThat(List.of(response.statusCode(), renewed.statusCode())).containsOnly(503);
        assertThat(response.body()).contains("TOKEN_CHECK_UNAVAILABLE").doesNotContain("patientNo");
        assertThat(response.headers().firstValue("Retry-After")).contains("5");
        assertThat(response.headers().firstValue("WWW-Authenticate")).as("서버가 확인하지 못한 것은 로그인 문제가 아니다").isEmpty();
        assertThat(renewed.headers().firstValue("Retry-After")).contains("5");
        assertThat(insideTransaction).as("DB 연결을 기다리지 않도록 제한 시간이 있는 확인만 씀").isFalse();
        redis.down = false;
        reset(store);
        assertThat(refresh(login).statusCode()).as("확인 장애가 갱신 토큰을 써 버리지 않음").isEqualTo(200);
    }

    @Test
    @DisplayName("DB 에 폐기를 적지 못하면 로그아웃과 직원 정지는 성공으로 답하지 않고 정지도 저장되지 않는다")
    void unrecordedRevocationIsNotSuccess() throws Exception {
        // given
        Login login = login(staff, "STAFF");
        Login manager = login(admin, "ADMIN");
        doThrow(new DataAccessResourceFailureException("연결 실패")).when(store).revokeSession(any(), any());
        doThrow(new DataAccessResourceFailureException("연결 실패")).when(store).revokeUsers(any(), any());

        // when
        int logout = logout(login).statusCode();
        int suspended = send("POST", "/api/users/" + staff + "/deactivate", manager.access(), "").statusCode();

        // then
        assertThat(List.of(logout, suspended)).allMatch(code -> code >= 500);
        assertThat(status()).isEqualTo("ACTIVE");
        assertThat(refreshTokenService.validateRefreshToken(login.refresh())).isTrue();
    }

    @Test
    @DisplayName("로그인 번호가 없는 이전 토큰은 기록이 없어도 통과하지 못하고 갱신도 되지 않는다")
    void legacyTokensAreRefused() throws Exception {
        // given
        Date now = new Date();
        var legacy = Jwts.builder().setSubject(String.valueOf(staff)).claim("role", "STAFF").claim("inttCd", HOME)
                .setIssuedAt(now).setExpiration(new Date(now.getTime() + 600_000L))
                .signWith(jwtUtil.getSigningKey(), SignatureAlgorithm.HS512).compact();
        refreshTokenService.saveRefreshToken(staff, legacy);

        // when
        HttpResponse<String> read = send("GET", READ, legacy, null);
        int refreshed = refresh(new Login(legacy, legacy)).statusCode();

        // then
        assertThat(read.statusCode()).isEqualTo(401);
        assertThat(read.body()).contains("TOKEN_RELOGIN_REQUIRED");
        assertThat(refreshed).isEqualTo(401);
    }

    @Test
    @DisplayName("같은 폐기를 여러 번 적어도 한 줄이고 늦은 시각이 남으며 기한이 지난 줄만 지운다")
    void recordsAreKeptOnceAndCleanedByExpiry() {
        // given
        TokenRevocationStore target = store;
        target.revokeUsers(List.of(staff, admin), java.time.Instant.now());
        long future = System.currentTimeMillis() + 60_000L;
        jdbc.update("UPDATE token_revocation SET revoked_at_ms = ? WHERE revocation_key = ?", future, "U:" + staff);
        jdbc.update("UPDATE token_revocation SET expires_at_ms = 1 WHERE revocation_key = ?", "U:" + admin);

        // when
        target.revokeUsers(List.of(staff), java.time.Instant.now());
        store.deleteExpired();

        // then
        assertThat(jdbc.queryForList("SELECT revocation_key FROM token_revocation", String.class)).containsExactly("U:" + staff);
        assertThat(jdbc.queryForObject("SELECT revoked_at_ms FROM token_revocation", Long.class)).isEqualTo(future);
        assertThat(jdbc.queryForObject("SELECT expires_at_ms FROM token_revocation", Long.class))
                .as("갱신 토큰 수명보다 오래 보관").isGreaterThan(System.currentTimeMillis() + RefreshToken.EXPIRE_TIME_MS);
    }

    @Test
    @DisplayName("로그인하지 않고 메일로 받은 인증 코드로 비밀번호를 바꾸면 옛 로그인은 끊기고 새 비밀번호로 로그인하며 코드는 다시 쓸 수 없다")
    void passwordIsResetByMailWithoutLogin() throws Exception {
        // given
        email(staff, "staff@example.com");
        Login old = login(staff, "STAFF");
        int before = read(old).statusCode();

        // when
        int requested = askReset("revoke-staff", "Staff@example.com").statusCode();
        String code = mailedCode();
        int again = askReset("revoke-staff", "staff@example.com").statusCode();
        HttpResponse<String> changed = confirmReset("revoke-staff", "staff@example.com", code);
        HttpResponse<String> reused = confirmReset("revoke-staff", "staff@example.com", code);

        // then
        assertThat(List.of(before, requested, again, changed.statusCode())).containsOnly(200);
        assertThat(reused.statusCode()).isEqualTo(401);
        assertThat(read(old).statusCode()).isEqualTo(401);
        assertThat(refresh(old).statusCode()).isEqualTo(401);
        assertThat(send("POST", "/api/auth/login", null, "{\"loginId\":\"revoke-staff\",\"password\":\"Renewedpass9!\"}").statusCode()).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE action_type = 'PASSWORD_RESET_BY_EMAIL' AND user_id = ?",
                Integer.class, staff)).isEqualTo(1);
        org.mockito.Mockito.verify(notificationService, org.mockito.Mockito.times(1)).send(any(), any(), any());
    }

    @Test
    @DisplayName("없는 아이디와 다른 이메일과 정지된 계정도 맞는 요청과 같은 응답을 받고 메일은 보내지 않는다")
    void resetRequestDoesNotTellWhoIsRegistered() throws Exception {
        // given
        email(staff, "staff@example.com");
        email(admin, "admin@example.com");
        jdbc.update("UPDATE `user` SET account_status = 'SUSPENDED' WHERE id = ?", admin);

        // when
        List<HttpResponse<String>> refused = List.of(askReset("nobody", "staff@example.com"),
                askReset("revoke-staff", "other@example.com"), askReset("revoke-admin", "admin@example.com"));
        pause(300);
        org.mockito.Mockito.verifyNoInteractions(notificationService);
        HttpResponse<String> accepted = askReset("revoke-staff", "staff@example.com");
        mailedCode();
        List<HttpResponse<String>> unconfirmed = List.of(confirmReset("nobody", "staff@example.com", "000000"),
                confirmReset("revoke-staff", "other@example.com", "000000"), confirmReset("revoke-admin", "admin@example.com", "000000"));

        // then
        assertThat(accepted.statusCode()).isEqualTo(200);
        assertThat(refused).allSatisfy(response -> {
            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(response.body()).isEqualTo(accepted.body());
        });
        assertThat(unconfirmed).extracting(HttpResponse::statusCode).containsOnly(401);
    }

    @Test
    @DisplayName("인증 코드를 다섯 번 틀리면 맞는 코드를 넣어도 비밀번호가 바뀌지 않는다")
    void resetCodeCannotBeGuessed() throws Exception {
        // given
        email(staff, "staff@example.com");
        askReset("revoke-staff", "staff@example.com");
        String code = mailedCode();
        String wrong = code.equals("111111") ? "222222" : "111111";
        String saved = jdbc.queryForObject("SELECT password FROM `user` WHERE id = ?", String.class, staff);

        // when
        for (int i = 0; i < 5; i++) {
            assertThat(confirmReset("revoke-staff", "staff@example.com", wrong).statusCode()).isEqualTo(401);
        }
        HttpResponse<String> late = confirmReset("revoke-staff", "staff@example.com", code);

        // then
        assertThat(late.statusCode()).isEqualTo(401);
        assertThat(jdbc.queryForObject("SELECT password FROM `user` WHERE id = ?", String.class, staff)).isEqualTo(saved);
    }

    @Test
    @DisplayName("맞는 인증 코드라도 이메일이 다르거나 그 사이에 정지된 계정이면 비밀번호가 바뀌지 않는다")
    void rightCodeNeedsRightEmailAndActiveAccount() throws Exception {
        // given
        email(staff, "staff@example.com");
        askReset("revoke-staff", "staff@example.com");
        String code = mailedCode();
        String saved = jdbc.queryForObject("SELECT password FROM `user` WHERE id = ?", String.class, staff);

        // when
        int otherEmail = confirmReset("revoke-staff", "other@example.com", code).statusCode();
        jdbc.update("UPDATE `user` SET account_status = 'SUSPENDED' WHERE id = ?", staff);
        int suspended = confirmReset("revoke-staff", "staff@example.com", code).statusCode();
        String untouched = jdbc.queryForObject("SELECT password FROM `user` WHERE id = ?", String.class, staff);
        jdbc.update("UPDATE `user` SET account_status = 'ACTIVE' WHERE id = ?", staff);
        int accepted = confirmReset("revoke-staff", "staff@example.com", code).statusCode();

        // then
        assertThat(List.of(otherEmail, suspended, accepted)).containsExactly(401, 401, 200);
        assertThat(untouched).isEqualTo(saved);
    }

    @Test
    @DisplayName("같은 인증 코드를 동시에 여러 번 보내도 한 번만 바뀐다")
    void codeIsUsedOnceEvenAtTheSameTime() throws Exception {
        // given
        email(staff, "staff@example.com");
        askReset("revoke-staff", "staff@example.com");
        String code = mailedCode();

        // when
        List<Integer> shown = new java.util.ArrayList<>();
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(4)) {
            List<java.util.concurrent.Callable<Integer>> work = java.util.Collections.nCopies(4,
                    () -> confirmReset("revoke-staff", "staff@example.com", code).statusCode());
            for (var done : pool.invokeAll(work)) {
                shown.add(done.get());
            }
        }

        // then
        assertThat(shown).containsExactlyInAnyOrder(200, 401, 401, 401);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE action_type = 'PASSWORD_RESET_BY_EMAIL'", Integer.class)).isEqualTo(1);
    }

    @Test
    @DisplayName("Redis 가 끊겨도 맞는 요청과 틀린 요청의 응답이 같아 가입 여부가 드러나지 않는다")
    void redisOutageDoesNotTellWhoIsRegistered() throws Exception {
        // given
        email(staff, "staff@example.com");
        redis.down = true;

        // when
        HttpResponse<String> right = askReset("revoke-staff", "staff@example.com");
        HttpResponse<String> wrong = askReset("nobody", "staff@example.com");
        HttpResponse<String> rightCode = confirmReset("revoke-staff", "staff@example.com", "000000");
        HttpResponse<String> wrongCode = confirmReset("nobody", "staff@example.com", "000000");

        // then
        assertThat(right.statusCode()).isEqualTo(200);
        assertThat(wrong.statusCode()).isEqualTo(200);
        assertThat(right.body()).isEqualTo(wrong.body());
        assertThat(rightCode.statusCode()).isEqualTo(401);
        assertThat(wrongCode.statusCode()).isEqualTo(401);
    }

    @org.junit.jupiter.params.ParameterizedTest(name = "{0}")
    @org.junit.jupiter.params.provider.ValueSource(strings = {"RETIRED", "SUSPENDED", "WAITING_APPROVAL"})
    @DisplayName("퇴직했거나 정지됐거나 승인 전인 계정에는 메일을 보내지 않고 전에 받은 코드로도 바꿀 수 없다")
    void closedAccountsCannotReset(String closed) throws Exception {
        // given
        email(staff, "staff@example.com");
        askReset("revoke-staff", "staff@example.com");
        String code = mailedCode();
        String saved = jdbc.queryForObject("SELECT password FROM `user` WHERE id = ?", String.class, staff);
        jdbc.update("UPDATE `user` SET account_status = ? WHERE id = ?", closed, staff);
        ((org.springframework.data.redis.core.RedisTemplate<?, ?>) org.springframework.test.util.ReflectionTestUtils
                .getField(emailVerificationService, "redisTemplate")).delete((java.util.Collection) List.of("email_verification_sent:revoke-staff"));
        org.mockito.Mockito.clearInvocations(notificationService);

        // when
        int asked = askReset("revoke-staff", "staff@example.com").statusCode();
        int changed = confirmReset("revoke-staff", "staff@example.com", code).statusCode();
        pause(300);

        // then
        assertThat(asked).isEqualTo(200);
        assertThat(changed).isEqualTo(401);
        org.mockito.Mockito.verifyNoInteractions(notificationService);
        assertThat(jdbc.queryForObject("SELECT password FROM `user` WHERE id = ?", String.class, staff)).isEqualTo(saved);
        assertThat(status()).isEqualTo(closed);
    }

    @Test
    @DisplayName("유효 시간이 지난 인증 코드로는 비밀번호를 바꿀 수 없다")
    void expiredCodeIsRefused() throws Exception {
        // given
        email(staff, "staff@example.com");
        Object expiry = org.springframework.test.util.ReflectionTestUtils.getField(emailVerificationService, "codeExpiry");
        org.springframework.test.util.ReflectionTestUtils.setField(emailVerificationService, "codeExpiry", 200L);

        // when
        int expired;
        try {
            askReset("revoke-staff", "staff@example.com");
            String code = mailedCode();
            pause(500);
            expired = confirmReset("revoke-staff", "staff@example.com", code).statusCode();
        } finally {
            org.springframework.test.util.ReflectionTestUtils.setField(emailVerificationService, "codeExpiry", expiry);
        }

        // then
        assertThat(expiry).isEqualTo(600_000L);
        assertThat(expired).isEqualTo(401);
    }

    @Test
    @org.junit.jupiter.api.extension.ExtendWith(org.springframework.boot.test.system.OutputCaptureExtension.class)
    @DisplayName("재설정하는 동안 로그와 변경 기록에 이메일과 인증 코드와 비밀번호가 남지 않는다")
    void resetLeavesNoSecretInLogs(org.springframework.boot.test.system.CapturedOutput output) throws Exception {
        // given
        email(staff, "staff@example.com");
        org.mockito.Mockito.doThrow(new IllegalStateException("staff@example.com 거절")).when(notificationService).send(any(), any(), any());

        // when
        askReset("revoke-staff", "staff@example.com");
        String code = mailedCode();
        confirmReset("revoke-staff", "staff@example.com", code.equals("111111") ? "222222" : "111111");
        int changed = confirmReset("revoke-staff", "staff@example.com", code).statusCode();
        send("POST", "/api/auth/password/reset-request", null, "{\"loginId\":\"revoke-staff\",\"email\":\"staff-at-example\"}");
        pause(300);

        // then
        assertThat(changed).isEqualTo(200);
        assertThat(output.getAll()).contains("인증 코드나 안내 메일을 보내지 못했습니다");
        assertThat(output.getAll()).doesNotContainIgnoringCase("staff@example.com").doesNotContain("staff-at-example")
                .doesNotContain("Renewedpass9!").doesNotContainPattern("(?<![0-9])" + code + "(?![0-9])");
        assertThat(jdbc.queryForList("SELECT CONCAT_WS('|', before_data, after_data, reason) FROM audit_log", String.class))
                .allMatch(row -> !row.contains("staff@example.com") && !row.contains(code) && !row.contains("Renewedpass9!"));
    }

    @Test
    @DisplayName("지금 비밀번호와 새 이메일로 받은 코드가 모두 맞아야 내 이메일이 바뀌고 그 뒤에는 새 이메일로만 재설정할 수 있다")
    void ownEmailChangesWithPasswordAndCode() throws Exception {
        // given
        String token = signedInStaff();
        int asked = askEmailCode(token, "next@example.com", PASSWORD).statusCode();
        String code = mailedCode("next@example.com");

        // when
        HttpResponse<String> changed = editMe(token, "\"name\":\"남도현\",\"email\":\"Next@example.com\",\"currentPassword\":\"" + PASSWORD + "\",\"emailCode\":\"" + code + "\"");
        int reused = editMe(token, "\"email\":\"other@example.com\",\"currentPassword\":\"" + PASSWORD + "\",\"emailCode\":\"" + code + "\"").statusCode();
        askReset("revoke-staff", "staff@example.com");
        askReset("revoke-staff", "next@example.com");
        org.mockito.Mockito.verify(notificationService, org.mockito.Mockito.timeout(5_000).times(2))
                .send(org.mockito.ArgumentMatchers.eq("next@example.com"), any(), any());

        // then
        assertThat(asked).isEqualTo(200);
        assertThat(changed.statusCode()).as(changed.body()).isEqualTo(200);
        assertThat(reused).isEqualTo(400);
        assertThat(savedEmail()).isEqualTo("next@example.com");
        assertThat(send("GET", READ, token, null).statusCode()).isEqualTo(200);
        assertThat(emailRecords()).containsExactly("EMAIL_VERIFIED_BY_SELF|" + staff);
        org.mockito.Mockito.verify(notificationService, org.mockito.Mockito.timeout(5_000).times(1))
                .send(org.mockito.ArgumentMatchers.eq("staff@example.com"), org.mockito.ArgumentMatchers.eq("이메일 변경 안내"),
                        org.mockito.ArgumentMatchers.argThat(text -> !text.contains("example.com") && !text.contains(code)));
    }

    @Test
    @DisplayName("비밀번호가 틀리거나 없고 코드가 틀리거나 없거나 다른 이메일로 받은 것이면 이메일도 함께 보낸 이름도 바뀌지 않는다")
    void ownEmailChangeIsRefused() throws Exception {
        // given
        String token = signedInStaff();
        int wrongAsk = askEmailCode(token, "next@example.com", "Wrongpass9!").statusCode();
        int blankAsk = askEmailCode(token, "next@example.com", "").statusCode();
        org.mockito.Mockito.verifyNoInteractions(notificationService);
        askEmailCode(token, "next@example.com", PASSWORD);
        String code = mailedCode("next@example.com");
        String wrongCode = code.equals("111111") ? "222222" : "111111";
        String next = "\"name\":\"남도현\",\"email\":\"next@example.com\"";

        // when
        List<Integer> refused = List.of(
                editMe(token, next).statusCode(),
                editMe(token, next + ",\"emailCode\":\"" + code + "\"").statusCode(),
                editMe(token, next + ",\"currentPassword\":\"Wrongpass9!\",\"emailCode\":\"" + code + "\"").statusCode(),
                editMe(token, next + ",\"currentPassword\":\"" + PASSWORD + "\"").statusCode(),
                editMe(token, next + ",\"currentPassword\":\"" + PASSWORD + "\",\"emailCode\":\"" + wrongCode + "\"").statusCode(),
                editMe(token, "\"email\":\"other@example.com\",\"currentPassword\":\"" + PASSWORD + "\",\"emailCode\":\"" + code + "\"").statusCode());

        // then
        assertThat(List.of(wrongAsk, blankAsk)).containsOnly(400);
        assertThat(refused).hasSize(6).containsOnly(400);
        assertThat(savedEmail()).isEqualTo("staff@example.com");
        assertThat(savedName()).isEqualTo("revoke-staff");
        assertThat(emailRecords()).isEmpty();
    }

    @Test
    @DisplayName("이메일이 그대로이거나 보내지 않으면 비밀번호 없이 다른 정보를 고칠 수 있다")
    void otherFieldsNeedNoPassword() throws Exception {
        // given
        String token = signedInStaff();

        // when
        int same = editMe(token, "\"name\":\"남도현\",\"email\":\"STAFF@example.com\"").statusCode();
        int none = editMe(token, "\"address\":\"서울시 중구\",\"telNum\":\"010-6200-9911\"").statusCode();

        // then
        assertThat(List.of(same, none)).containsOnly(200);
        assertThat(savedName()).isEqualTo("남도현");
        assertThat(savedEmail()).isEqualTo("staff@example.com");
        assertThat(emailRecords()).isEmpty();
        org.mockito.Mockito.verifyNoInteractions(notificationService);
    }

    @Test
    @DisplayName("이메일을 바꾸기 전에 받은 재설정 코드는 Redis 에 남아 있어도 옛 이메일로도 새 이메일로도 쓸 수 없다")
    void earlierResetCodeDiesWithTheEmail() throws Exception {
        // given
        String token = signedInStaff();
        verified(staff);
        askReset("revoke-staff", "staff@example.com");
        String resetCode = mailedCode();
        org.springframework.data.redis.core.RedisTemplate<String, String> codes = codes();
        String kept = codes.opsForValue().get("email_verification:revoke-staff");
        askEmailCode(token, "next@example.com", PASSWORD);
        int changed = editMe(token, "\"email\":\"next@example.com\",\"currentPassword\":\"" + PASSWORD + "\",\"emailCode\":\"" + mailedCode("next@example.com") + "\"").statusCode();
        String afterChange = codes.opsForValue().get("email_verification:revoke-staff");
        codes.opsForValue().set("email_verification:revoke-staff", kept);

        // when
        List<Integer> refused = List.of(confirmReset("revoke-staff", "staff@example.com", resetCode).statusCode(),
                confirmReset("revoke-staff", "next@example.com", resetCode).statusCode());

        // then
        assertThat(changed).isEqualTo(200);
        assertThat(afterChange).isNull();
        assertThat(kept).doesNotContain("staff@example.com");
        assertThat(refused).containsOnly(401);
        assertThat(passwordEncoder.matches(PASSWORD, jdbc.queryForObject("SELECT password FROM `user` WHERE id = ?", String.class, staff))).isTrue();
    }

    @org.junit.jupiter.params.ParameterizedTest(name = "{0}")
    @org.junit.jupiter.params.provider.ValueSource(strings = {"RETIRED", "SUSPENDED"})
    @DisplayName("퇴직했거나 정지된 계정은 남은 로그인으로 코드를 받거나 이메일을 바꿀 수 없다")
    void closedAccountsCannotChangeEmail(String closed) throws Exception {
        // given
        String token = signedInStaff();
        askEmailCode(token, "next@example.com", PASSWORD);
        String code = mailedCode("next@example.com");
        jdbc.update("UPDATE `user` SET account_status = ? WHERE id = ?", closed, staff);

        // when
        List<Integer> refused = List.of(askEmailCode(token, "other@example.com", PASSWORD).statusCode(),
                editMe(token, "\"email\":\"next@example.com\",\"currentPassword\":\"" + PASSWORD + "\",\"emailCode\":\"" + code + "\"").statusCode());

        Throwable direct = org.assertj.core.api.Assertions.catchThrowable(() -> emailOwnershipService.sendCode(staff, "other@example.com", PASSWORD));

        // then
        assertThat(refused).allMatch(status -> status >= 400 && status < 500);
        assertThat(direct).hasMessage("지금 쓸 수 없는 계정입니다.");
        assertThat(savedEmail()).isEqualTo("staff@example.com");
        org.mockito.Mockito.verify(notificationService, org.mockito.Mockito.never())
                .send(org.mockito.ArgumentMatchers.eq("other@example.com"), any(), any());
    }

    @Test
    @DisplayName("변경 기록을 남기지 못하면 이메일과 함께 고친 이름도 되돌아간다")
    void emailChangeIsUndoneWithoutRecord() throws Exception {
        // given
        String token = signedInStaff();
        askEmailCode(token, "next@example.com", PASSWORD);
        String code = mailedCode("next@example.com");
        org.mockito.Mockito.doThrow(new IllegalStateException("기록 실패")).when(rawAudit())
                .logAuditRequired(any(), org.mockito.ArgumentMatchers.eq("EMAIL_VERIFIED_BY_SELF"), any(), any(), any(), any(), any(), any());

        // when
        int failed = editMe(token, "\"name\":\"남도현\",\"email\":\"next@example.com\",\"currentPassword\":\"" + PASSWORD + "\",\"emailCode\":\"" + code + "\"").statusCode();

        // then
        assertThat(failed).isEqualTo(500);
        assertThat(savedEmail()).isEqualTo("staff@example.com");
        assertThat(savedName()).isEqualTo("revoke-staff");
        assertThat(emailRecords()).isEmpty();
    }

    @Test
    @DisplayName("관리자가 바꾼 이메일은 비밀번호 없이 바뀌지만 본인이 확인하기 전에는 그 이메일로 재설정할 수 없다")
    void emailSetByAdminNeedsConfirmation() throws Exception {
        // given
        String token = signedInStaff();
        String manager = login(admin, "ADMIN").access();

        // when
        int byAdmin = send("PUT", "/api/users/" + staff, manager, "{\"email\":\"given@example.com\"}").statusCode();
        askReset("revoke-staff", "given@example.com");
        pause(300);
        org.mockito.Mockito.verify(notificationService, org.mockito.Mockito.never())
                .send(org.mockito.ArgumentMatchers.eq("given@example.com"), any(), any());
        org.mockito.Mockito.verify(notificationService, org.mockito.Mockito.timeout(5_000))
                .send(org.mockito.ArgumentMatchers.eq("staff@example.com"), org.mockito.ArgumentMatchers.eq("이메일 변경 안내"), any());
        String before = send("GET", "/api/users/me", token, null).body();
        askEmailCode(token, "given@example.com", PASSWORD);
        int confirmed = editMe(token, "\"email\":\"given@example.com\",\"currentPassword\":\"" + PASSWORD + "\",\"emailCode\":\"" + mailedCode("given@example.com") + "\"").statusCode();
        String after = send("GET", "/api/users/me", token, null).body();
        askReset("revoke-staff", "given@example.com");

        // then
        assertThat(List.of(byAdmin, confirmed)).containsOnly(200);
        assertThat(before).contains("\"emailConfirmNeeded\":true");
        assertThat(after).contains("\"emailConfirmNeeded\":false");
        assertThat(emailRecords()).containsExactly("EMAIL_CHANGED_BY_ADMIN|" + admin, "EMAIL_VERIFIED_BY_SELF|" + staff);
        org.mockito.Mockito.verify(notificationService, org.mockito.Mockito.timeout(5_000).times(2))
                .send(org.mockito.ArgumentMatchers.eq("given@example.com"), any(), any());
    }

    @Test
    @org.junit.jupiter.api.extension.ExtendWith(org.springframework.boot.test.system.OutputCaptureExtension.class)
    @DisplayName("이메일을 바꾸는 동안 로그와 변경 기록에 비밀번호와 인증 코드와 이메일이 남지 않는다")
    void emailChangeLeavesNoSecretInLogs(org.springframework.boot.test.system.CapturedOutput output) throws Exception {
        // given
        String token = signedInStaff();
        askEmailCode(token, "next@example.com", "Wrongpass9!");
        askEmailCode(token, "next-at-example", PASSWORD);
        askEmailCode(token, "next@example.com", PASSWORD);
        String code = mailedCode("next@example.com");

        // when
        editMe(token, "\"email\":\"next@example.com\",\"currentPassword\":\"Wrongpass9!\",\"emailCode\":\"" + code + "\"");
        int changed = editMe(token, "\"email\":\"next@example.com\",\"currentPassword\":\"" + PASSWORD + "\",\"emailCode\":\"" + code + "\"").statusCode();
        org.slf4j.LoggerFactory.getLogger(TokenRevocationMySqlTest.class).warn("이메일 변경 로그 확인");

        // then
        assertThat(changed).isEqualTo(200);
        assertThat(output.getAll()).contains("이메일 변경 로그 확인").doesNotContainIgnoringCase("next@example.com").doesNotContain("next-at-example")
                .doesNotContainIgnoringCase("staff@example.com").doesNotContain(PASSWORD).doesNotContain("Wrongpass9!")
                .doesNotContainPattern("(?<![0-9])" + code + "(?![0-9])");
        assertThat(jdbc.queryForList("SELECT CONCAT_WS('|', before_data, after_data, reason) FROM audit_log", String.class))
                .allMatch(row -> !row.contains("@example.com") && !row.contains(code) && !row.contains(PASSWORD));
    }

    @Test
    @DisplayName("본인이 지금 이메일을 확인하는 사이에 관리자가 다른 이메일로 바꾸면 바뀐 이메일은 확인된 것으로 남지 않는다")
    void confirmingOldEmailDoesNotVerifyTheNewOne() throws Exception {
        // given
        String token = signedInStaff();
        String manager = login(admin, "ADMIN").access();
        askEmailCode(token, "staff@example.com", PASSWORD);
        String code = mailedCode();
        List<Integer> byAdmin = new java.util.concurrent.CopyOnWriteArrayList<>();
        org.mockito.Mockito.doAnswer(call -> {
            byAdmin.add(send("PUT", "/api/users/" + staff, manager, "{\"email\":\"given@example.com\"}").statusCode());
            return call.callRealMethod();
        }).when(rawAudit()).logAuditRequired(any(), org.mockito.ArgumentMatchers.eq("EMAIL_VERIFIED_BY_SELF"), any(), any(), any(), any(), any(), any());

        // when
        int confirmed = editMe(token, "\"email\":\"staff@example.com\",\"currentPassword\":\"" + PASSWORD + "\",\"emailCode\":\"" + code + "\"").statusCode();
        askReset("revoke-staff", "given@example.com");
        pause(300);

        // then
        assertThat(byAdmin).containsExactly(200);
        assertThat(confirmed).isEqualTo(200);
        assertThat(savedEmail()).isEqualTo("given@example.com");
        assertThat(emailRecords()).containsExactly("EMAIL_CHANGED_BY_ADMIN|" + admin, "EMAIL_VERIFIED_BY_SELF|" + staff);
        org.mockito.Mockito.verify(notificationService, org.mockito.Mockito.never())
                .send(org.mockito.ArgumentMatchers.eq("given@example.com"), any(), any());
    }

    @Test
    @DisplayName("비밀번호를 보내지 않은 이메일 변경은 거절하되 로그인 실패로 세지 않고 관리자도 자기 이메일은 같은 확인을 거친다")
    void missingPasswordIsNotCountedAsFailedLogin() throws Exception {
        // given
        String token = signedInStaff();
        email(admin, "admin@example.com");
        String manager = login(admin, "ADMIN").access();

        // when
        List<Integer> refused = new java.util.ArrayList<>();
        for (int i = 0; i < 6; i++) {
            refused.add(editMe(token, "\"email\":\"next@example.com\"").statusCode());
        }
        int own = send("PUT", "/api/users/" + admin, manager, "{\"email\":\"next@example.com\"}").statusCode();
        int signIn = send("POST", "/api/auth/login", null, "{\"loginId\":\"revoke-staff\",\"password\":\"" + PASSWORD + "\"}").statusCode();

        // then
        assertThat(refused).containsOnly(400);
        assertThat(own).isEqualTo(400);
        assertThat(signIn).isEqualTo(200);
        org.mockito.Mockito.verify(accountLockService, org.mockito.Mockito.never()).recordFailedAttempt(any());
    }

    @Test
    @DisplayName("이메일 변경 코드도 다섯 번 틀리면 맞는 코드를 넣어도 바뀌지 않는다")
    void emailCodeCannotBeGuessed() throws Exception {
        // given
        String token = signedInStaff();
        askEmailCode(token, "next@example.com", PASSWORD);
        String code = mailedCode("next@example.com");
        String wrong = code.equals("111111") ? "222222" : "111111";
        String next = "\"email\":\"next@example.com\",\"currentPassword\":\"" + PASSWORD + "\",\"emailCode\":\"";

        // when
        for (int i = 0; i < 5; i++) {
            assertThat(editMe(token, next + wrong + "\"").statusCode()).isEqualTo(400);
        }
        int late = editMe(token, next + code + "\"").statusCode();

        // then
        assertThat(late).isEqualTo(400);
        assertThat(savedEmail()).isEqualTo("staff@example.com");
    }

    @Test
    @DisplayName("이메일을 확인한 적 없는 기존 직원도 그대로 로그인하고 확인하면 그때부터 메일로 재설정할 수 있다")
    void existingStaffKeepsSigningInUntilConfirmed() throws Exception {
        // given
        String token = signedInStaff();

        // when
        int signIn = send("POST", "/api/auth/login", null, "{\"loginId\":\"revoke-staff\",\"password\":\"" + PASSWORD + "\"}").statusCode();
        int asked = askReset("revoke-staff", "staff@example.com").statusCode();
        pause(300);
        org.mockito.Mockito.verifyNoInteractions(notificationService);
        String before = send("GET", "/api/users/me", token, null).body();
        askEmailCode(token, "staff@example.com", PASSWORD);
        int confirmed = editMe(token, "\"email\":\"staff@example.com\",\"currentPassword\":\"" + PASSWORD + "\",\"emailCode\":\"" + mailedCode() + "\"").statusCode();
        askReset("revoke-staff", "staff@example.com");

        // then
        assertThat(List.of(signIn, asked, confirmed)).containsOnly(200);
        assertThat(before).contains("\"emailConfirmNeeded\":true");
        assertThat(send("GET", "/api/users/me", token, null).body()).contains("\"emailConfirmNeeded\":false");
        org.mockito.Mockito.verify(notificationService, org.mockito.Mockito.timeout(5_000).times(1))
                .send(org.mockito.ArgumentMatchers.eq("staff@example.com"), org.mockito.ArgumentMatchers.eq("비밀번호 재설정 인증 코드"), any());
        org.mockito.Mockito.verify(notificationService, org.mockito.Mockito.times(2)).send(any(), any(), any());
    }

    @Test
    @DisplayName("초대코드로 그 병원과 열린 부서만 보고 이메일을 확인해 가입하면 승인 대기가 되고 승인받은 뒤에 로그인한다")
    void invitedStaffSignsUpAndWaitsForApproval() throws Exception {
        // given
        Long open = department("외래간호팀");
        sharedDepartment("원무팀");
        String manager = login(admin, "ADMIN").access();
        String invite = invite(manager);
        String target = send("POST", "/api/auth/invite/check", null, "{\"inviteCode\":\"" + invite.toLowerCase() + "\"}").body();
        int asked = askSignupCode(invite, "new@example.com").statusCode();

        // when
        HttpResponse<String> joined = signUp(invite, "new_staff", "N-1", open, mailedCode("new@example.com"), ",\"role\":\"ADMIN\",\"accountStatus\":\"ACTIVE\"");
        int early = signIn("new_staff");
        Long id = jdbc.queryForObject("SELECT id FROM `user` WHERE login_id = 'new_staff'", Long.class);
        var saved = jdbc.queryForMap("SELECT role, account_status, intt_cd, department_id FROM `user` WHERE id = ?", id);
        int approved = send("POST", "/api/users/approved/role", manager, "{\"userId\":" + id
                + ",\"role\":\"NURSE\",\"institutionCodes\":[\"" + HOME + "\"],\"primaryInstitutionCode\":\"" + HOME + "\"}").statusCode();

        // then
        assertThat(target).contains("외래간호팀").contains("합성 병원 일").doesNotContain("원무팀").doesNotContain(HOME);
        assertThat(asked).isEqualTo(200);
        assertThat(joined.statusCode()).as(joined.body()).isEqualTo(201);
        assertThat(early).isEqualTo(401);
        assertThat(saved).containsEntry("role", "WAIT").containsEntry("account_status", "WAITING_APPROVAL")
                .containsEntry("intt_cd", HOME).containsEntry("department_id", open);
        assertThat(approved).isEqualTo(200);
        assertThat(signIn("new_staff")).isEqualTo(200);
        assertThat(emailRecords()).containsExactly("EMAIL_VERIFIED_BY_SELF|" + id);
        assertThat(jdbc.queryForList("SELECT action_type FROM audit_log WHERE action_type IN ('STAFF_INVITE_ISSUED', 'REGISTERED_BY_INVITE') ORDER BY id", String.class))
                .containsExactly("STAFF_INVITE_ISSUED", "REGISTERED_BY_INVITE");
        assertThat(jdbc.queryForList("SELECT CONCAT_WS('|', entity_id, before_data, after_data) FROM audit_log", String.class))
                .noneMatch(row -> row.contains(invite) || row.contains("new@example.com"));
    }

    @Test
    @DisplayName("초대코드가 틀리거나 이미 쓰였거나 시간이 지났으면 병원 정보와 인증 메일과 가입이 모두 거절된다")
    void unusableInviteOpensNothing() throws Exception {
        // given
        Long open = department("외래간호팀");
        String manager = login(admin, "ADMIN").access();
        String used = invite(manager);
        askSignupCode(used, "new@example.com");
        int first = signUp(used, "new_staff", "N-1", open, mailedCode("new@example.com"), "").statusCode();
        String expired = invite(manager);
        var redisCodes = codes();
        redisCodes.expire("staff_invite:" + inviteId(expired), java.time.Duration.ofMillis(1));
        pause(50);

        // when
        List<Integer> refused = new java.util.ArrayList<>();
        for (String code : List.of(used, expired, "ABCDEFGHJKMN")) {
            refused.add(send("POST", "/api/auth/invite/check", null, "{\"inviteCode\":\"" + code + "\"}").statusCode());
            refused.add(askSignupCode(code, "other@example.com").statusCode());
            refused.add(signUp(code, "other_staff", "N-2", open, "123456", "").statusCode());
        }

        // then
        assertThat(first).isEqualTo(201);
        assertThat(refused).hasSize(9).containsOnly(400);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM `user` WHERE login_id = 'other_staff'", Integer.class)).isZero();
        org.mockito.Mockito.verify(notificationService, org.mockito.Mockito.never())
                .send(org.mockito.ArgumentMatchers.eq("other@example.com"), any(), any());
    }

    @Test
    @DisplayName("다른 병원이나 열리지 않은 부서나 틀린 인증 코드로는 가입할 수 없고 초대코드는 그대로 남아 바로잡아 가입할 수 있다")
    void wrongTargetIsRefusedAndInviteSurvives() throws Exception {
        // given
        Long open = department("외래간호팀");
        Long closed = sharedDepartment("원무팀");
        String invite = invite(login(admin, "ADMIN").access());
        askSignupCode(invite, "new@example.com");
        String code = mailedCode("new@example.com");
        String wrong = code.equals("111111") ? "222222" : "111111";

        // when
        List<Integer> refused = List.of(
                signUp(invite, "new_staff", "N-1", closed, code, "").statusCode(),
                signUp(invite, "new_staff", "N-1", open, code, ",\"inttCd\":\"H-OTHER\"").statusCode(),
                signUp(invite, "new_staff", "N-1", open, wrong, "").statusCode());
        int corrected = signUp(invite, "new_staff", "N-1", open, code, "").statusCode();

        // then
        assertThat(refused).containsOnly(400);
        assertThat(corrected).isEqualTo(201);
    }

    @Test
    @DisplayName("가입 저장이 실패하면 직원은 남지 않고 초대코드는 되살아나 다시 가입할 수 있다")
    void failedSignUpGivesTheInviteBack() throws Exception {
        // given
        Long open = department("외래간호팀");
        String invite = invite(login(admin, "ADMIN").access());
        askSignupCode(invite, "new@example.com");
        org.mockito.Mockito.doThrow(new IllegalStateException("기록 실패")).when(rawAudit())
                .logAuditRequired(any(), org.mockito.ArgumentMatchers.eq("REGISTERED_BY_INVITE"), any(), any(), any(), any(), any(), any());

        // when
        int failed = signUp(invite, "new_staff", "N-1", open, mailedCode("new@example.com"), "").statusCode();
        int left = jdbc.queryForObject("SELECT COUNT(*) FROM `user` WHERE login_id = 'new_staff'", Integer.class);
        reset(auditService);
        codes().delete("email_verification_sent:signup:" + inviteId(invite));
        askSignupCode(invite, "again@example.com");
        int retried = signUp(invite, "new_staff", "N-1", open, mailedCode("again@example.com"), "").statusCode();

        // then
        assertThat(failed).isEqualTo(500);
        assertThat(left).isZero();
        assertThat(retried).isEqualTo(201);
    }

    @Test
    @DisplayName("같은 초대코드로 여덟 명이 한꺼번에 가입해도 한 명만 가입된다")
    void oneInviteAdmitsOnePerson() throws Exception {
        // given
        Long open = department("외래간호팀");
        String invite = invite(login(admin, "ADMIN").access());
        var allPassEmail = org.mockito.Mockito.mock(com.sleekydz86.domain.auth.service.EmailVerificationService.class);
        org.mockito.Mockito.when(allPassEmail.verifyCode(any(), any(), any())).thenReturn(true);
        Object target = org.springframework.test.util.AopTestUtils.getUltimateTargetObject(authService);
        org.springframework.test.util.ReflectionTestUtils.setField(target, "emailVerificationService", allPassEmail);
        List<Integer> answers = new java.util.concurrent.CopyOnWriteArrayList<>();
        var pool = java.util.concurrent.Executors.newFixedThreadPool(8);
        var gate = new java.util.concurrent.CountDownLatch(1);

        // when
        try {
            for (int i = 0; i < 8; i++) {
                int n = i;
                pool.submit(() -> {
                    gate.await();
                    return answers.add(signUp(invite, "new_staff" + n, "N-" + n, open, "123456", "").statusCode());
                });
            }
            gate.countDown();
            pool.shutdown();
            assertThat(pool.awaitTermination(60, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
        } finally {
            org.springframework.test.util.ReflectionTestUtils.setField(target, "emailVerificationService", emailVerificationService);
            pool.shutdownNow();
        }

        // then
        assertThat(answers).hasSize(8).containsOnlyOnce(201).allMatch(status -> status == 201 || status == 400);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM `user` WHERE login_id LIKE 'new_staff%'", Integer.class)).isEqualTo(1);
    }

    @Test
    @DisplayName("초대코드 발급과 목록과 취소와 사용 부서 관리는 시스템 관리자와 직원 관리 권한이 있는 원무만 할 수 있다")
    void onlyStaffManagersIssueInvites() throws Exception {
        // given
        Long open = department("외래간호팀");
        Long doctor = user("revoke-doctor", "DOCTOR");
        join(doctor, HOME);
        String anonymous = null;
        String byDoctor = login(doctor, "DOCTOR").access();
        String byStaff = login(staff, "STAFF").access();
        String manager = login(admin, "ADMIN").access();
        String cancel = "/api/staff-invites/" + inviteId(invite(manager)) + "/cancel";

        // when
        List<Integer> withoutLogin = manageAll(anonymous, open, cancel);
        List<Integer> withoutPermission = new java.util.ArrayList<>(manageAll(byDoctor, open, cancel));
        withoutPermission.addAll(manageAll(byStaff, open, cancel));
        grantStaffManage(staff, HOME);
        List<Integer> permitted = manageAll(byStaff, open, cancel);

        // then
        assertThat(withoutLogin).hasSize(5).allMatch(status -> status == 401 || status == 403);
        assertThat(withoutPermission).hasSize(10).containsOnly(403);
        assertThat(permitted).containsExactly(201, 200, 200, 200, 200);
    }

    @Test
    @DisplayName("취소한 초대코드는 바로 쓸 수 없고 목록에는 사용 가능과 사용 완료와 취소와 만료가 처리한 사람과 시각과 사유와 함께 나뉜다")
    void cancelledInviteStopsAtOnceAndStatesAreDistinct() throws Exception {
        // given
        Long open = department("외래간호팀");
        String manager = login(admin, "ADMIN").access();
        String active = invite(manager);
        String used = invite(manager);
        askSignupCode(used, "new@example.com");
        int joined = signUp(used, "new_staff", "N-1", open, mailedCode("new@example.com"), "").statusCode();
        String expired = invite(manager);
        jdbc.update("UPDATE audit_log SET created_at = created_at - INTERVAL 4 DAY WHERE entity_type = 'StaffInvite' AND entity_id = ?", inviteId(expired));
        codes().delete("staff_invite:" + inviteId(expired));
        String cancelled = invite(manager);

        // when
        int noReason = cancelInvite(manager, cancelled, " ").statusCode();
        int cancel = cancelInvite(manager, cancelled, "잘못 보냄").statusCode();
        List<Integer> after = List.of(send("POST", "/api/auth/invite/check", null, "{\"inviteCode\":\"" + cancelled + "\"}").statusCode(),
                askSignupCode(cancelled, "other@example.com").statusCode(),
                signUp(cancelled, "other_staff", "N-2", open, "123456", "").statusCode());
        List<Integer> tooLate = List.of(cancelInvite(manager, cancelled, "다시").statusCode(),
                cancelInvite(manager, used, "늦음").statusCode(), cancelInvite(manager, expired, "늦음").statusCode());
        String body = send("GET", "/api/staff-invites", manager, null).body();
        var items = new java.util.HashMap<String, com.fasterxml.jackson.databind.JsonNode>();
        new com.fasterxml.jackson.databind.ObjectMapper().readTree(body).forEach(item -> items.put(item.path("inviteId").asText(), item));

        // then
        assertThat(joined).isEqualTo(201);
        assertThat(noReason).isEqualTo(400);
        assertThat(cancel).isEqualTo(200);
        assertThat(after).containsOnly(400);
        assertThat(tooLate).containsOnly(400);
        assertThat(items).hasSize(4);
        assertThat(items.get(inviteId(active)).path("status").asText()).isEqualTo("ACTIVE");
        assertThat(items.get(inviteId(used)).path("status").asText()).isEqualTo("USED");
        assertThat(items.get(inviteId(used)).path("closedByName").asText()).isEqualTo("남도현");
        assertThat(items.get(inviteId(expired)).path("status").asText()).isEqualTo("EXPIRED");
        assertThat(items.get(inviteId(cancelled)).path("status").asText()).isEqualTo("CANCELLED");
        assertThat(items.get(inviteId(cancelled)).path("closedByName").asText()).isEqualTo("revoke-admin");
        assertThat(items.get(inviteId(cancelled)).path("closedAt").asText()).isNotBlank();
        assertThat(items.get(inviteId(cancelled)).path("reason").asText()).isEqualTo("잘못 보냄");
        assertThat(body).doesNotContain(active).doesNotContain(used).doesNotContain(cancelled);
        assertThat(jdbc.queryForObject("SELECT account_status FROM `user` WHERE login_id = 'new_staff'", String.class)).isEqualTo("WAITING_APPROVAL");
    }

    @Test
    @DisplayName("가입과 취소가 동시에 와도 둘 중 하나만 되고 결과와 기록이 어긋나지 않는다")
    void signUpAndCancelNeverBothSucceed() throws Exception {
        // given
        Long open = department("외래간호팀");
        String manager = login(admin, "ADMIN").access();
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        List<List<Integer>> outcomes = new java.util.ArrayList<>();
        List<String> records = new java.util.ArrayList<>();

        // when
        try {
            for (int i = 0; i < 10; i++) {
                String invite = invite(manager);
                String address = "new" + i + "@example.com";
                askSignupCode(invite, address);
                String code = mailedCode(address);
                String loginId = "new_staff" + i;
                var gate = new java.util.concurrent.CyclicBarrier(2);
                var joining = pool.submit(() -> {
                    gate.await();
                    return signUpAs(address, invite, loginId, loginId, open, code, "").statusCode();
                });
                var cancelling = pool.submit(() -> {
                    gate.await();
                    return cancelInvite(manager, invite, "잘못 보냄").statusCode();
                });
                outcomes.add(List.of(joining.get(30, java.util.concurrent.TimeUnit.SECONDS), cancelling.get(30, java.util.concurrent.TimeUnit.SECONDS)));
                records.add(jdbc.queryForObject("SELECT GROUP_CONCAT(action_type ORDER BY id) FROM audit_log WHERE entity_type = 'StaffInvite' AND entity_id = ?",
                        String.class, inviteId(invite)));
            }
        } finally {
            pool.shutdownNow();
        }

        // then
        assertThat(outcomes).allMatch(pair -> pair.equals(List.of(201, 400)) || pair.equals(List.of(400, 200)));
        for (int i = 0; i < 10; i++) {
            boolean joined = outcomes.get(i).get(0) == 201;
            assertThat(records.get(i)).isEqualTo(joined ? "STAFF_INVITE_ISSUED,REGISTERED_BY_INVITE" : "STAFF_INVITE_ISSUED,STAFF_INVITE_CANCELLED");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM `user` WHERE login_id = ?", Integer.class, "new_staff" + i)).isEqualTo(joined ? 1 : 0);
        }
    }

    @Test
    @DisplayName("부서는 병원마다 따로 켜고 끄며 끈 부서로는 가입할 수 없고 이미 있는 직원의 부서는 바뀌지 않는다")
    void departmentsAreManagedPerHospital() throws Exception {
        // given
        Long nursing = department("외래간호팀");
        Long desk = sharedDepartment("원무팀");
        jdbc.update("UPDATE `user` SET department_id = ? WHERE id = ?", nursing, staff);
        String here = login(admin, "ADMIN").access();
        String there = otherHospitalClerk();
        String invite = invite(here);
        askSignupCode(invite, "new@example.com");
        String code = mailedCode("new@example.com");

        // when
        int otherOpened = switchDepartment(there, desk, true);
        String mine = send("GET", "/api/institution-departments", here, null).body();
        String others = send("GET", "/api/institution-departments", there, null).body();
        int otherHospitals = signUp(invite, "new_staff", "N-1", desk, code, "").statusCode();
        int closed = switchDepartment(here, nursing, false);
        int closedJoin = signUp(invite, "new_staff", "N-1", nursing, code, "").statusCode();
        int noDepartment = send("POST", "/api/staff-invites", here, null).statusCode();
        int reopened = switchDepartment(here, nursing, true);
        int joined = signUp(invite, "new_staff", "N-1", nursing, code, "").statusCode();

        // then
        assertThat(List.of(otherOpened, closed, reopened)).containsOnly(200);
        assertThat(mine).contains("\"id\":" + nursing + ",\"name\":\"외래간호팀\",\"active\":true").contains("\"id\":" + desk + ",\"name\":\"원무팀\",\"active\":false");
        assertThat(others).contains("\"id\":" + nursing + ",\"name\":\"외래간호팀\",\"active\":false").contains("\"id\":" + desk + ",\"name\":\"원무팀\",\"active\":true");
        assertThat(List.of(otherHospitals, closedJoin, noDepartment)).containsOnly(400);
        assertThat(joined).isEqualTo(201);
        assertThat(jdbc.queryForList("SELECT DISTINCT CONCAT(i.institution_code, ':', m.intt_cd) FROM institution_department m JOIN institution i ON i.institution_id = m.institution_id WHERE m.department_id = ?", String.class, desk)).containsExactly("T002:T002");
        assertThat(switchDepartment(here, 999999L, true)).isEqualTo(404);
        assertThat(jdbc.queryForObject("SELECT department_id FROM `user` WHERE id = ?", Long.class, staff)).isEqualTo(nursing);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE entity_type = 'InstitutionDepartment'", Integer.class)).isEqualTo(3);
    }

    @Test
    @DisplayName("다른 병원에서 발급한 초대코드는 목록에 보이지 않고 번호를 알아도 취소할 수 없다")
    void otherHospitalsInviteCannotBeManaged() throws Exception {
        // given
        department("외래간호팀");
        String mine = invite(login(admin, "ADMIN").access());
        String there = otherHospitalClerk();

        // when
        String list = send("GET", "/api/staff-invites", there, null).body();
        int cancel = cancelInvite(there, mine, "남의 것").statusCode();
        int unknown = send("POST", "/api/staff-invites/unknown/cancel", there, "{\"reason\":\"없음\"}").statusCode();

        // then
        assertThat(list).isEqualTo("[]");
        assertThat(List.of(cancel, unknown)).containsOnly(404);
        assertThat(send("POST", "/api/auth/invite/check", null, "{\"inviteCode\":\"" + mine + "\"}").statusCode()).isEqualTo(200);
    }

    @Test
    @DisplayName("업그레이드 SQL 을 두 번 실행하면 재직자와 정지된 직원의 부서만 한 번씩 들어가고 퇴직자만 있거나 직원이 없는 부서는 빠지며 끈 부서와 나중에 직원이 생긴 부서는 다시 실행해도 켜지지 않으며 직원과 부서는 그대로다")
    void upgradeFillsDepartmentsFromWorkingStaff() {
        // given
        Long nursing = sharedDepartment("외래간호팀");
        Long desk = sharedDepartment("원무팀");
        Long left = sharedDepartment("퇴직자부서");
        Long paused = sharedDepartment("정지자부서");
        sharedDepartment("빈부서");
        Long suspended = user("paused_staff", "STAFF");
        join(suspended, HOME);
        jdbc.update("UPDATE `user` SET department_id = ?, account_status = 'SUSPENDED' WHERE id = ?", paused, suspended);
        Long sameDepartment = user("same_staff", "STAFF");
        join(sameDepartment, HOME);
        jdbc.update("UPDATE `user` SET department_id = ? WHERE id = ?", nursing, sameDepartment);
        jdbc.update("UPDATE `user` SET department_id = ? WHERE id = ?", nursing, staff);
        Long second = user("second_staff", "STAFF");
        join(second, HOME);
        jdbc.update("UPDATE `user` SET department_id = ? WHERE id = ?", desk, second);
        Long retired = user("retired_staff", "STAFF");
        join(retired, HOME);
        jdbc.update("UPDATE `user` SET department_id = ?, account_status = 'RETIRED' WHERE id = ?", left, retired);
        List<java.util.Map<String, Object>> before = jdbc.queryForList("SELECT id, department_id, account_status, last_modified_date FROM `user` ORDER BY id");
        jdbc.execute("DROP TABLE institution_department");
        var section = new ResourceDatabasePopulator(new FileSystemResource(MigrationSql.upgrade("create_institution_department")));

        // when
        section.execute(dataSource);
        jdbc.update("UPDATE institution_department SET is_active = 0 WHERE department_id = ?", desk);
        Long later = user("later_staff", "STAFF");
        join(later, HOME);
        jdbc.update("UPDATE `user` SET department_id = ? WHERE id = ?", left, later);
        section.execute(dataSource);

        // then
        assertThat(jdbc.queryForList("SELECT CONCAT(department_id, ':', is_active + 0, ':', intt_cd) FROM institution_department ORDER BY department_id", String.class))
                .containsExactly(nursing + ":1:" + HOME, desk + ":0:" + HOME, paused + ":1:" + HOME);
        assertThat(jdbc.queryForList("SELECT id, department_id, account_status, last_modified_date FROM `user` WHERE id <> ? ORDER BY id", later)).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM department", Integer.class)).isEqualTo(5);
    }

    @Test
    @DisplayName("같은 부서를 여덟 번 동시에 켜도 병원과 부서의 줄은 하나이고 서버 오류가 나지 않는다")
    void sameDepartmentIsMappedOnce() throws Exception {
        // given
        Long desk = sharedDepartment("원무팀");
        String manager = login(admin, "ADMIN").access();
        List<Integer> answers = new java.util.concurrent.CopyOnWriteArrayList<>();
        var pool = java.util.concurrent.Executors.newFixedThreadPool(8);
        var gate = new java.util.concurrent.CountDownLatch(1);

        // when
        for (int i = 0; i < 8; i++) {
            pool.submit(() -> {
                gate.await();
                return answers.add(switchDepartment(manager, desk, true));
            });
        }
        gate.countDown();
        pool.shutdown();
        boolean finished = pool.awaitTermination(60, java.util.concurrent.TimeUnit.SECONDS);

        // then
        assertThat(finished).isTrue();
        assertThat(answers).hasSize(8).contains(200).allMatch(status -> status == 200 || status == 409);
        assertThat(jdbc.queryForList("SELECT is_active + 0 FROM institution_department WHERE department_id = ?", Integer.class, desk)).containsExactly(1);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO institution_department (institution_id, department_id, is_active) SELECT institution_id, department_id, 1 FROM institution_department"))
                .isInstanceOf(org.springframework.dao.DuplicateKeyException.class);
    }

    @Test
    @DisplayName("직접 등록과 부서 변경은 우리 병원이 쓰는 부서로만 되고 원무는 전처럼 직원을 등록하지 못하며 부서를 바꾸지 않는 수정은 끈 부서의 직원도 된다")
    void directAssignmentUsesOnlyHospitalDepartments() throws Exception {
        // given
        Long nursing = department("외래간호팀");
        Long desk = department("원무팀");
        Long foreign = sharedDepartment("검사팀");
        openDepartment(foreign, "T002", otherHospitalClerk());
        jdbc.update("UPDATE `user` SET department_id = ? WHERE id = ?", nursing, staff);
        Long clerk = user("clerk", "STAFF");
        join(clerk, HOME);
        grantStaffManage(clerk, HOME);
        List<Integer> refused = new java.util.ArrayList<>();
        List<Integer> allowed = new java.util.ArrayList<>();

        // when
        String manager = login(admin, "ADMIN").access();
        String byClerk = login(clerk, "STAFF").access();
        refused.add(createStaff(manager, "direct_no", foreign));
        allowed.add(createStaff(manager, "direct_ok", desk));
        for (String token : List.of(manager, byClerk)) {
            refused.add(moveStaff(token, staff, foreign));
            allowed.add(moveStaff(token, staff, token.equals(manager) ? desk : nursing));
        }
        int clerkCreates = createStaff(byClerk, "direct_clerk", desk);
        int closed = switchDepartment(manager, nursing, false);
        int sameDepartment = moveStaff(manager, staff, nursing);
        int profile = send("PUT", "/api/users/" + staff, manager, "{\"address\":\"서울시 중구 세종대로 77\"}").statusCode();
        int backToClosed = List.of(moveStaff(manager, staff, desk), moveStaff(manager, staff, nursing)).get(1);

        // then
        assertThat(refused).hasSize(3).containsOnly(400);
        assertThat(allowed).containsExactly(201, 200, 200);
        assertThat(clerkCreates).isEqualTo(403);
        assertThat(List.of(closed, sameDepartment, profile)).containsOnly(200);
        assertThat(backToClosed).isEqualTo(400);
        assertThat(departmentOf(staff)).isEqualTo(desk);
        assertThat(jdbc.queryForList("SELECT login_id FROM `user` WHERE login_id LIKE 'direct%' ORDER BY login_id", String.class)).containsExactly("direct_ok");
    }

    @Test
    @DisplayName("부서가 없는 새 병원은 직원 등록이 거절되고 부서를 켠 뒤에는 등록과 승인이 된다")
    void newHospitalOpensDepartmentsFirst() throws Exception {
        // given
        Long desk = sharedDepartment("원무팀");
        String manager = login(admin, "ADMIN").access();

        // when
        int before = createStaff(manager, "first_staff", desk);
        int opened = switchDepartment(manager, desk, true);
        int created = createStaff(manager, "first_staff", desk);
        int approved = approve(manager, idOf("first_staff"));

        // then
        assertThat(List.of(before, opened, created, approved)).containsExactly(400, 200, 201, 200);
        assertThat(jdbc.queryForObject("SELECT account_status FROM `user` WHERE login_id = 'first_staff'", String.class)).isEqualTo("ACTIVE");
    }

    @Test
    @DisplayName("승인과 부서 변경은 직원이 속하는 병원마다 부서를 쓰는지 확인하고 쓰는 부서로 바꾸면 승인된다")
    void approvalChecksDepartmentsAgain() throws Exception {
        // given
        Long nursing = department("외래간호팀");
        Long desk = department("원무팀");
        otherHospitalClerk();
        String manager = login(admin, "ADMIN").access();
        createStaff(manager, "waiting_staff", nursing);
        Long waiting = idOf("waiting_staff");
        switchDepartment(manager, nursing, false);

        // when
        int closed = approve(manager, waiting);
        String afterRefusal = jdbc.queryForObject("SELECT CONCAT_WS('|', role, account_status) FROM `user` WHERE id = ?", String.class, waiting);
        int moved = moveStaff(manager, waiting, desk);
        int twoHospitals = send("POST", "/api/users/approved/role", manager, "{\"userId\":" + waiting
                + ",\"role\":\"STAFF\",\"institutionCodes\":[\"T002\",\"" + HOME + "\"],\"primaryInstitutionCode\":\"" + HOME + "\"}").statusCode();
        int memberships = jdbc.queryForObject("SELECT COUNT(*) FROM user_institution WHERE user_id = ?", Integer.class, waiting);
        int approved = approve(manager, waiting);
        switchDepartment(manager, nursing, true);
        join(waiting, "T002");
        int closedElsewhere = moveStaff(manager, waiting, nursing);

        // then
        assertThat(closedElsewhere).as("다른 소속 병원에서 쓰지 않는 부서로는 옮기지 못한다").isEqualTo(400);
        assertThat(departmentOf(waiting)).isEqualTo(desk);
        assertThat(List.of(closed, moved, twoHospitals, approved)).containsExactly(400, 200, 400, 200);
        assertThat(afterRefusal).isEqualTo("WAIT|WAITING_APPROVAL");
        assertThat(memberships).isZero();
    }

    @ParameterizedTest(name = "{0}")
    @org.junit.jupiter.params.provider.ValueSource(strings = {"가입", "승인", "직접 등록", "부서 변경"})
    @DisplayName("부서를 끄는 처리가 먼저 잠그면 배정은 끝나기를 기다렸다가 거절되고 배정이 먼저 잠그면 끄는 쪽이 기다린다")
    void assignmentAndClosingWaitForEachOther(String kind) throws Exception {
        // given
        Long nursing = department("외래간호팀");
        Long desk = department("원무팀");
        String manager = login(admin, "ADMIN").access();
        Assignment assignment = assignment(kind, 0, manager, nursing, desk);
        var pool = java.util.concurrent.Executors.newFixedThreadPool(2);

        try (Connection held = dataSource.getConnection()) {
            held.setAutoCommit(false);

            // when
            held.createStatement().executeUpdate("UPDATE institution_department SET is_active = 0 WHERE department_id = " + nursing);
            var late = pool.submit(assignment.call());
            boolean assignmentWaited = stillWaiting(late);
            held.commit();
            int refused = late.get(30, java.util.concurrent.TimeUnit.SECONDS);
            boolean assignedToClosed = assignment.done().getAsBoolean();

            jdbc.update("UPDATE institution_department SET is_active = 1 WHERE department_id = ?", nursing);
            held.createStatement().executeQuery("SELECT is_active FROM institution_department WHERE department_id = " + nursing + " FOR SHARE").close();
            var closing = pool.submit(() -> switchDepartment(manager, nursing, false));
            boolean closingWaited = stillWaiting(closing);
            held.rollback();

            // then
            assertThat(assignmentWaited).isTrue();
            assertThat(refused).isEqualTo(400);
            assertThat(assignedToClosed).isFalse();
            assertThat(closingWaited).isTrue();
            assertThat(closing.get(30, java.util.concurrent.TimeUnit.SECONDS)).isEqualTo(200);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("가입과 승인과 직접 등록과 부서 변경을 부서 끄기와 함께 열 번씩 겹쳐도 교착이 없고 끈 뒤에 배정된 직원이 없다")
    void assignmentsNeverLandOnClosedDepartment() throws Exception {
        // given
        Long nursing = department("외래간호팀");
        Long desk = department("원무팀");
        String manager = login(admin, "ADMIN").access();
        List<String> kinds = List.of("가입", "승인", "직접 등록", "부서 변경");
        long deadlocks = deadlocks();
        var pool = java.util.concurrent.Executors.newFixedThreadPool(5);
        List<String> wrong = new java.util.ArrayList<>();
        int[] succeeded = new int[1];

        // when
        try {
            for (int round = 0; round < 10; round++) {
                jdbc.update("UPDATE institution_department SET is_active = 1 WHERE department_id = ?", nursing);
                List<Assignment> assignments = new java.util.ArrayList<>();
                for (String kind : kinds) {
                    assignments.add(assignment(kind, round, manager, nursing, desk));
                }
                var gate = new java.util.concurrent.CyclicBarrier(5);
                List<java.util.concurrent.Future<Integer>> answers = new java.util.ArrayList<>();
                for (Assignment assignment : assignments) {
                    answers.add(pool.submit(() -> {
                        gate.await();
                        return assignment.call().call();
                    }));
                }
                int pause = round * 15;
                var closing = pool.submit(() -> {
                    gate.await();
                    pause(pause);
                    return switchDepartment(manager, nursing, false);
                });
                if (closing.get(30, java.util.concurrent.TimeUnit.SECONDS) != 200) {
                    wrong.add(round + "회 끄기 실패");
                }
                for (int k = 0; k < kinds.size(); k++) {
                    int answer = answers.get(k).get(30, java.util.concurrent.TimeUnit.SECONDS);
                    boolean done = assignments.get(k).done().getAsBoolean();
                    boolean success = answer == 200 || answer == 201;
                    succeeded[0] += success ? 1 : 0;
                    if (!success && answer != 400 || success != done) {
                        wrong.add(round + "회 " + kinds.get(k) + " 응답 " + answer + " 배정 " + done);
                    }
                }
                Long closedAt = jdbc.queryForObject("SELECT MAX(id) FROM audit_log WHERE entity_type = 'InstitutionDepartment'", Long.class);
                Integer later = jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE id > ? AND action_type IN ('REGISTERED_BY_INVITE', 'APPROVE', 'CREATE', 'UPDATE')", Integer.class, closedAt);
                if (later != 0) {
                    wrong.add(round + "회 끈 뒤 배정 " + later);
                }
            }
        } finally {
            pool.shutdownNow();
        }

        // then
        org.slf4j.LoggerFactory.getLogger(TokenRevocationMySqlTest.class).info("부서 끄기와 겹친 배정 마흔 번 가운데 성공 {} 번", succeeded[0]);
        assertThat(wrong).isEmpty();
        assertThat(deadlocks()).isEqualTo(deadlocks);
    }

    @Test
    @DisplayName("직원 관리 권한이 있는 다른 병원 원무가 발급한 코드는 그 병원으로만 가입되고 우리 병원 승인 목록에는 보이지 않는다")
    void inviteIsBoundToTheIssuersHospital() throws Exception {
        // given
        Long open = department("외래간호팀");
        String other = "T002";
        String token = otherHospitalClerk();
        jdbc.update("INSERT INTO institution_department (institution_id, department_id, is_active) SELECT institution_id, ?, 1 FROM institution WHERE institution_code = ?", open, other);
        String invite = invite(token);
        String target = send("POST", "/api/auth/invite/check", null, "{\"inviteCode\":\"" + invite + "\"}").body();
        askSignupCode(invite, "new@example.com");

        // when
        int joined = signUp(invite, "new_staff", "N-1", open, mailedCode("new@example.com"), "").statusCode();
        String here = send("GET", "/api/users/approved/waitlist", login(admin, "ADMIN").access(), null).body();
        String there = send("GET", "/api/users/approved/waitlist", token, null).body();

        // then
        assertThat(target).contains("한빛병원").doesNotContain("합성 병원 일");
        assertThat(joined).isEqualTo(201);
        assertThat(jdbc.queryForObject("SELECT intt_cd FROM `user` WHERE login_id = 'new_staff'", String.class)).isEqualTo(other);
        assertThat(here).doesNotContain("new_staff");
        assertThat(there).contains("new_staff");
    }

    @Test
    @DisplayName("코드를 받은 이메일이 아니거나 병원 사용이 중지됐으면 가입할 수 없고 잘못된 이메일 형식과 1분 안의 재요청은 메일을 보내지 않는다")
    void signUpNeedsTheConfirmedEmailAndAnActiveHospital() throws Exception {
        // given
        Long open = department("외래간호팀");
        String invite = invite(login(admin, "ADMIN").access());
        int malformed = askSignupCode(invite, "a@b").statusCode();
        askSignupCode(invite, "new@example.com");
        String code = mailedCode("new@example.com");

        // when
        int again = askSignupCode(invite, "other@example.com").statusCode();
        int otherEmail = signUpAs("other@example.com", invite, "new_staff", "N-1", open, code, "").statusCode();
        jdbc.update("UPDATE institution SET is_active = false");
        int closed = signUp(invite, "new_staff", "N-1", open, code, "").statusCode();

        // then
        assertThat(List.of(malformed, again, otherEmail)).containsOnly(400);
        assertThat(closed).isEqualTo(404);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM `user` WHERE login_id = 'new_staff'", Integer.class)).isZero();
        org.mockito.Mockito.verify(notificationService, org.mockito.Mockito.times(1)).send(any(), any(), any());
    }

    private Long department(String name) {
        Long id = sharedDepartment(name);
        jdbc.update("INSERT INTO institution_department (institution_id, department_id, is_active) SELECT institution_id, ?, 1 FROM institution WHERE institution_code = ?", id, HOME);
        return id;
    }

    private Long sharedDepartment(String name) {
        jdbc.update("INSERT INTO department (department_code, department_name, department_type, created_date, last_modified_date) VALUES (?, ?, 'OTHER', NOW(6), NOW(6))",
                "D" + Math.abs(name.hashCode() % 100000), name);
        return jdbc.queryForObject("SELECT id FROM department WHERE department_name = ?", Long.class, name);
    }

    private record Assignment(java.util.concurrent.Callable<Integer> call, java.util.function.BooleanSupplier done) {
    }

    private Assignment assignment(String kind, int round, String manager, Long target, Long current) throws Exception {
        String name = "race" + kinds(kind) + round;
        if (kind.equals("가입")) {
            String invite = invite(manager);
            String address = name + "@example.com";
            askSignupCode(invite, address);
            String code = mailedCode(address);
            return new Assignment(() -> signUpAs(address, invite, name, name, target, code, "").statusCode(), () -> exists(name));
        }
        if (kind.equals("직접 등록")) {
            return new Assignment(() -> createStaff(manager, name, target), () -> exists(name));
        }
        Long id = user(name, kind.equals("승인") ? "WAIT" : "STAFF");
        if (kind.equals("승인")) {
            jdbc.update("UPDATE `user` SET department_id = ?, account_status = 'WAITING_APPROVAL' WHERE id = ?", target, id);
            return new Assignment(() -> approve(manager, id),
                    () -> "ACTIVE".equals(jdbc.queryForObject("SELECT account_status FROM `user` WHERE id = ?", String.class, id)));
        }
        join(id, HOME);
        jdbc.update("UPDATE `user` SET department_id = ? WHERE id = ?", current, id);
        return new Assignment(() -> moveStaff(manager, id, target), () -> target.equals(departmentOf(id)));
    }

    private static int kinds(String kind) {
        return List.of("가입", "승인", "직접 등록", "부서 변경").indexOf(kind);
    }

    private boolean stillWaiting(java.util.concurrent.Future<Integer> task) throws Exception {
        try {
            task.get(1_500, java.util.concurrent.TimeUnit.MILLISECONDS);
            return false;
        } catch (java.util.concurrent.TimeoutException e) {
            return true;
        }
    }

    private long deadlocks() {
        return jdbc.queryForObject("SELECT COUNT FROM information_schema.INNODB_METRICS WHERE NAME = 'lock_deadlocks'", Long.class);
    }

    private boolean exists(String loginId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM `user` WHERE login_id = ?", Integer.class, loginId) == 1;
    }

    private Long idOf(String loginId) {
        return jdbc.queryForObject("SELECT id FROM `user` WHERE login_id = ?", Long.class, loginId);
    }

    private Long departmentOf(Long userId) {
        return jdbc.queryForObject("SELECT department_id FROM `user` WHERE id = ?", Long.class, userId);
    }

    private void openDepartment(Long departmentId, String hospital, String token) throws Exception {
        assertThat(switchDepartment(token, departmentId, true)).as(hospital).isEqualTo(200);
    }

    private int createStaff(String token, String loginId, Long departmentId) throws Exception {
        return createStaff(token, loginId, departmentId, ",\"role\":\"WAIT\"");
    }

    private int createStaff(String token, String loginId, Long departmentId, String more) throws Exception {
        return send("POST", "/api/users", token, "{\"employeeNo\":\"" + loginId + "\",\"departmentId\":" + departmentId
                + ",\"name\":\"남도현\",\"loginId\":\"" + loginId + "\",\"password\":\"" + PASSWORD + "\"" + more + "}").statusCode();
    }

    private String account(String loginId) {
        return jdbc.queryForObject("SELECT CONCAT_WS('|', u.role, u.account_status, h.role, h.employment_status) FROM `user` u "
                + "JOIN employment_history h ON h.user_id = u.id WHERE u.login_id = ?", String.class, loginId);
    }

    @ParameterizedTest(name = "{0}")
    @org.junit.jupiter.params.provider.EnumSource(value = com.sleekydz86.domain.user.type.RoleType.class, mode = org.junit.jupiter.params.provider.EnumSource.Mode.EXCLUDE, names = "WAIT")
    @DisplayName("승인 대기가 아닌 역할로 직원을 등록하면 400 이고 계정과 근무 이력과 기록이 하나도 남지 않는다")
    void directRegistrationCannotSkipApproval(com.sleekydz86.domain.user.type.RoleType role) throws Exception {
        // given
        Long desk = department("원무팀");
        String manager = login(admin, "ADMIN").access();
        int histories = jdbc.queryForObject("SELECT COUNT(*) FROM employment_history", Integer.class);
        int records = jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE action_type = 'CREATE'", Integer.class);

        // when
        int refused = createStaff(manager, "skip_staff", desk, ",\"role\":\"" + role + "\"");

        // then
        assertThat(refused).isEqualTo(400);
        assertThat(exists("skip_staff")).isFalse();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM employment_history", Integer.class)).isEqualTo(histories);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE action_type = 'CREATE'", Integer.class)).isEqualTo(records);
    }

    @Test
    @DisplayName("직원 등록은 늘 승인 대기로 남아 로그인하지 못하고 승인해야 역할과 소속과 상태가 함께 정해진다")
    void registrationWaitsUntilApproved() throws Exception {
        // given
        Long desk = department("원무팀");
        String manager = login(admin, "ADMIN").access();

        // when
        int created = createStaff(manager, "wait_staff", desk, ",\"role\":\"WAIT\",\"accountStatus\":\"ACTIVE\"");
        String before = account("wait_staff");
        int early = signIn("wait_staff");
        int activated = send("POST", "/api/users/" + idOf("wait_staff") + "/activate", manager, null).statusCode();
        String afterActivate = account("wait_staff");
        int approved = approve(manager, idOf("wait_staff"));
        int late = signIn("wait_staff");

        // then
        assertThat(List.of(created, approved, late)).containsExactly(201, 200, 200);
        assertThat(List.of(before, afterActivate)).containsOnly("WAIT|WAITING_APPROVAL|WAIT|WAITING_APPROVAL");
        assertThat(List.of(early, activated)).allMatch(status -> status >= 400 && status < 500);
        assertThat(account("wait_staff")).isEqualTo("STAFF|ACTIVE|STAFF|ACTIVE");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM user_institution WHERE user_id = ?", Integer.class, idOf("wait_staff"))).isEqualTo(1);
    }

    @Test
    @DisplayName("역할이 적혀 있어도 승인 대기인 계정은 사용 시작으로 열리지 않는다")
    void activationIsNotApproval() throws Exception {
        // given
        Long waiting = user("role_only", "STAFF");
        jdbc.update("UPDATE `user` SET account_status = 'WAITING_APPROVAL' WHERE id = ?", waiting);

        // when
        int activated = send("POST", "/api/users/" + waiting + "/activate", login(admin, "ADMIN").access(), null).statusCode();

        // then
        assertThat(activated).isEqualTo(400);
        assertThat(jdbc.queryForObject("SELECT account_status FROM `user` WHERE id = ?", String.class, waiting)).isEqualTo("WAITING_APPROVAL");
    }

    @Test
    @DisplayName("부서가 없는 대기 직원은 승인되지 않고 우리 병원 부서를 정한 뒤에 승인된다")
    void approvalNeedsDepartment() throws Exception {
        // given
        Long desk = department("원무팀");
        String manager = login(admin, "ADMIN").access();
        Long waiting = user("no_department", "WAIT");
        jdbc.update("UPDATE `user` SET account_status = 'WAITING_APPROVAL' WHERE id = ?", waiting);

        // when
        int refused = approve(manager, waiting);
        String afterRefusal = jdbc.queryForObject("SELECT CONCAT_WS('|', role, account_status) FROM `user` WHERE id = ?", String.class, waiting);
        int moved = moveStaff(manager, waiting, desk);
        int approved = approve(manager, waiting);

        // then
        assertThat(List.of(refused, moved, approved)).containsExactly(400, 200, 200);
        assertThat(afterRefusal).isEqualTo("WAIT|WAITING_APPROVAL");
    }

    @Test
    @DisplayName("권한이 없거나 다른 병원이면 등록도 승인도 되지 않는다")
    void registrationAndApprovalStayInsideHospital() throws Exception {
        // given
        Long desk = department("원무팀");
        String manager = login(admin, "ADMIN").access();
        String foreign = otherHospitalClerk();
        createStaff(manager, "home_staff", desk);
        Long waiting = idOf("home_staff");

        // when
        int foreignHospital = createStaff(manager, "foreign_staff", desk, ",\"role\":\"WAIT\",\"inttCd\":\"T002\"");
        int byStaff = createStaff(login(staff, "STAFF").access(), "clerk_staff", desk);
        int byOther = createStaff(foreign, "other_staff", desk);
        int otherApproves = approve(foreign, waiting);
        int otherTakes = send("POST", "/api/users/approved/role", foreign, "{\"userId\":" + waiting
                + ",\"role\":\"STAFF\",\"institutionCodes\":[\"T002\"],\"primaryInstitutionCode\":\"T002\"}").statusCode();
        int withoutGrant = approve(login(staff, "STAFF").access(), waiting);

        // then
        assertThat(List.of(foreignHospital, byStaff, byOther, withoutGrant)).containsExactly(400, 403, 403, 403);
        assertThat(List.of(otherApproves, otherTakes)).allMatch(status -> status == 403 || status == 404);
        assertThat(account("home_staff")).isEqualTo("WAIT|WAITING_APPROVAL|WAIT|WAITING_APPROVAL");
        assertThat(jdbc.queryForList("SELECT login_id FROM `user` WHERE login_id IN ('foreign_staff','clerk_staff','other_staff')", String.class)).isEmpty();
    }

    @Test
    @DisplayName("같은 직원을 동시에 승인하면 한 번만 되고 승인과 취소가 겹쳐도 취소한 계정이 열리지 않는다")
    void approvalRacesLeaveOneResult() throws Exception {
        // given
        Long desk = department("원무팀");
        String manager = login(admin, "ADMIN").access();
        List<Integer> approvals = new java.util.ArrayList<>();
        List<String> states = new java.util.ArrayList<>();

        // when
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            for (int round = 0; round < 10; round++) {
                createStaff(manager, "twice" + round, desk);
                Long twice = idOf("twice" + round);
                var both = pool.invokeAll(List.<java.util.concurrent.Callable<Integer>>of(() -> approve(manager, twice), () -> approve(manager, twice)));
                approvals.add((int) both.stream().filter(task -> task.resultNow() == 200).count());
                approvals.add(jdbc.queryForObject("SELECT COUNT(*) FROM user_institution WHERE user_id = ?", Integer.class, twice));
                createStaff(manager, "cancel" + round, desk);
                Long cancelled = idOf("cancel" + round);
                var mixed = pool.invokeAll(List.<java.util.concurrent.Callable<Integer>>of(() -> approve(manager, cancelled),
                        () -> send("DELETE", "/api/users/" + cancelled, manager, null).statusCode()));
                states.add(mixed.get(1).resultNow() + "|" + jdbc.queryForObject("SELECT account_status FROM `user` WHERE id = ?", String.class, cancelled)
                        + "|" + (mixed.get(0).resultNow() < 500));
            }
        }

        // then
        assertThat(approvals).hasSize(20).containsOnly(1);
        assertThat(states).hasSize(10).containsOnly("204|SUSPENDED|true");
    }

    @Test
    @DisplayName("소속 병원이 없는 승인은 거절되어 대기로 남고 시스템 관리자 역할만 병원 없이 승인된다")
    void approvalNeedsInstitution() throws Exception {
        // given
        String manager = login(admin, "ADMIN").access();
        createStaff(manager, "waiting_staff", department("원무팀"));
        Long waiting = idOf("waiting_staff");

        // when
        int missing = approveWithoutInstitution(manager, waiting, "NURSE", "");
        int empty = approveWithoutInstitution(manager, waiting, "STAFF", ",\"institutionCodes\":[]");
        int blank = approveWithoutInstitution(manager, waiting, "STAFF", ",\"institutionCodes\":[null]");
        String afterRefusal = jdbc.queryForObject("SELECT CONCAT_WS('|', role, account_status) FROM `user` WHERE id = ?", String.class, waiting);
        int memberships = jdbc.queryForObject("SELECT COUNT(*) FROM user_institution WHERE user_id = ?", Integer.class, waiting);
        int asAdmin = approveWithoutInstitution(manager, waiting, "ADMIN", ",\"institutionCodes\":[]");

        // then
        assertThat(List.of(missing, empty, blank, asAdmin)).containsExactly(400, 400, 400, 200);
        assertThat(afterRefusal).isEqualTo("WAIT|WAITING_APPROVAL");
        assertThat(memberships).isZero();
    }

    private int approveWithoutInstitution(String token, Long userId, String role, String institutions) throws Exception {
        return send("POST", "/api/users/approved/role", token, "{\"userId\":" + userId + ",\"role\":\"" + role + "\"" + institutions + "}").statusCode();
    }

    private int moveStaff(String token, Long userId, Long departmentId) throws Exception {
        return send("PUT", "/api/users/" + userId + "/department", token, "{\"departmentId\":" + departmentId + "}").statusCode();
    }

    private int approve(String token, Long userId) throws Exception {
        return send("POST", "/api/users/approved/role", token, "{\"userId\":" + userId + ",\"role\":\"STAFF\",\"institutionCodes\":[\"" + HOME
                + "\"],\"primaryInstitutionCode\":\"" + HOME + "\"}").statusCode();
    }

    private void join(Long userId, String hospital) {
        jdbc.update("INSERT INTO user_institution (user_id, institution_id, is_primary, created_date, last_modified_date) "
                + "SELECT ?, institution_id, true, NOW(6), NOW(6) FROM institution WHERE institution_code = ?", userId, hospital);
    }

    private void grantStaffManage(Long userId, String hospital) {
        jdbc.update("INSERT INTO finance_permission_grant (intt_cd, user_id, permission, granted_by, granted_at, grant_reason, active_marker) "
                + "VALUES (?, ?, 'STAFF_MANAGE', ?, NOW(6), '운영 담당', 1)", hospital, userId, admin);
    }

    private String otherHospitalClerk() {
        String other = "T002";
        jdbc.update("INSERT INTO institution (institution_code, institution_name, is_active, intt_cd, created_date, last_modified_date) "
                + "VALUES (?, '한빛병원', true, ?, NOW(6), NOW(6))", other, other);
        Long clerk = user("other_clerk", "STAFF");
        jdbc.update("UPDATE `user` SET intt_cd = ? WHERE id = ?", other, clerk);
        join(clerk, other);
        grantStaffManage(clerk, other);
        var tokens = jwtUtil.generateTokenPair(clerk, "STAFF", other);
        refreshTokenService.saveRefreshToken(clerk, tokens.getRefreshToken().getValue());
        return tokens.getAccessToken().getValue();
    }

    private List<Integer> manageAll(String token, Long departmentId, String cancelPath) throws Exception {
        return List.of(send("POST", "/api/staff-invites", token, null).statusCode(),
                send("GET", "/api/staff-invites", token, null).statusCode(),
                send("POST", cancelPath, token, "{\"reason\":\"잘못 보냄\"}").statusCode(),
                send("GET", "/api/institution-departments", token, null).statusCode(),
                switchDepartment(token, departmentId, false));
    }

    private int switchDepartment(String token, Long departmentId, boolean active) throws Exception {
        return send("PUT", "/api/institution-departments/" + departmentId, token, "{\"active\":" + active + "}").statusCode();
    }

    private HttpResponse<String> cancelInvite(String token, String invite, String reason) throws Exception {
        return send("POST", "/api/staff-invites/" + inviteId(invite) + "/cancel", token, "{\"reason\":\"" + reason + "\"}");
    }

    private String invite(String token) throws Exception {
        HttpResponse<String> issued = send("POST", "/api/staff-invites", token, null);
        assertThat(issued.statusCode()).as(issued.body()).isEqualTo(201);
        return new com.fasterxml.jackson.databind.ObjectMapper().readTree(issued.body()).path("inviteCode").asText();
    }

    private static String inviteId(String code) throws Exception {
        return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                .digest(code.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }

    private HttpResponse<String> askSignupCode(String invite, String email) throws Exception {
        return send("POST", "/api/auth/invite/email-code", null, "{\"inviteCode\":\"" + invite + "\",\"email\":\"" + email + "\"}");
    }

    private HttpResponse<String> signUp(String invite, String loginId, String employeeNo, Long departmentId, String code, String more) throws Exception {
        String email = org.mockito.Mockito.mockingDetails(notificationService).getInvocations().stream()
                .map(sent -> (String) sent.getArgument(0)).reduce((before, last) -> last).orElse("new@example.com");
        return signUpAs(email, invite, loginId, employeeNo, departmentId, code, more);
    }

    private HttpResponse<String> signUpAs(String email, String invite, String loginId, String employeeNo, Long departmentId, String code, String more) throws Exception {
        return send("POST", "/api/auth/register", null, "{\"inviteCode\":\"" + invite + "\",\"emailCode\":\"" + code
                + "\",\"employeeNo\":\"" + employeeNo + "\",\"departmentId\":" + departmentId + ",\"name\":\"남도현\",\"gender\":\"MALE\",\"loginId\":\""
                + loginId + "\",\"password\":\"" + PASSWORD + "\",\"email\":\"" + email
                + "\",\"telNum\":\"010-6200-9911\",\"birth\":\"1990-01-01\",\"hireDate\":\"2026-12-31\"" + more + "}");
    }

    private int signIn(String loginId) throws Exception {
        return send("POST", "/api/auth/login", null, "{\"loginId\":\"" + loginId + "\",\"password\":\"" + PASSWORD + "\"}").statusCode();
    }

    private static final String PASSWORD = "Presentpass9!";

    private String signedInStaff() {
        email(staff, "staff@example.com");
        jdbc.update("DELETE FROM audit_log");
        jdbc.update("UPDATE `user` SET password = ? WHERE id = ?", passwordEncoder.encode(PASSWORD), staff);
        return login(staff, "STAFF").access();
    }

    private HttpResponse<String> askEmailCode(String token, String email, String password) throws Exception {
        return send("POST", "/api/users/me/email-code", token, "{\"email\":\"" + email + "\",\"currentPassword\":\"" + password + "\"}");
    }

    private HttpResponse<String> editMe(String token, String fields) throws Exception {
        return send("PUT", "/api/users/" + staff, token, "{" + fields + "}");
    }

    private String savedEmail() {
        return new org.springframework.transaction.support.TransactionTemplate(transactionManager)
                .execute(state -> userRepository.findById(staff).orElseThrow().getEmailValue());
    }

    private String savedName() {
        return jdbc.queryForObject("SELECT name FROM `user` WHERE id = ?", String.class, staff);
    }

    private List<String> emailRecords() {
        return jdbc.queryForList("SELECT CONCAT(action_type, '|', user_id) FROM audit_log WHERE entity_type = 'UserEmail' ORDER BY id", String.class);
    }

    @SuppressWarnings("unchecked")
    private org.springframework.data.redis.core.RedisTemplate<String, String> codes() {
        return (org.springframework.data.redis.core.RedisTemplate<String, String>) org.springframework.test.util.ReflectionTestUtils
                .getField(emailVerificationService, "redisTemplate");
    }

    private void email(Long userId, String email) {
        new org.springframework.transaction.support.TransactionTemplate(transactionManager).executeWithoutResult(status -> userRepository
                .findById(userId).orElseThrow().changeEmail(com.sleekydz86.domain.common.valueobject.Email.of(email)));
        verified(userId);
    }

    private void verified(Long userId) {
        new org.springframework.transaction.support.TransactionTemplate(transactionManager).executeWithoutResult(state -> {
            var user = userRepository.findById(userId).orElseThrow();
            emailOwnershipService.recordVerified(user, user.getEmail());
        });
    }

    private HttpResponse<String> askReset(String loginId, String email) throws Exception {
        return send("POST", "/api/auth/password/reset-request", null, "{\"loginId\":\"" + loginId + "\",\"email\":\"" + email + "\"}");
    }

    private HttpResponse<String> confirmReset(String loginId, String email, String code) throws Exception {
        return send("POST", "/api/auth/password/reset", null, "{\"loginId\":\"" + loginId + "\",\"email\":\"" + email
                + "\",\"code\":\"" + code + "\",\"newPassword\":\"Renewedpass9!\"}");
    }

    private com.sleekydz86.core.audit.service.AuditService rawAudit() {
        return org.springframework.test.util.AopTestUtils.getUltimateTargetObject(auditService);
    }

    private String mailedCode() {
        return mailedCode("staff@example.com");
    }

    private String mailedCode(String address) {
        var text = org.mockito.ArgumentCaptor.forClass(String.class);
        org.mockito.Mockito.verify(notificationService, org.mockito.Mockito.timeout(5_000))
                .send(org.mockito.ArgumentMatchers.eq(address), any(), text.capture());
        return text.getValue().replaceAll("\\D", "");
    }

    @Test
    @DisplayName("Redis 와 DB 가 모두 끊긴 동안의 로그아웃은 실패로 답하고 DB 가 돌아오면 요청이 더 없어도 그 로그인을 폐기한다")
    void logoutDuringTotalOutageIsFinishedLater() throws Exception {
        // given
        Login leaving = login(staff, "STAFF");
        Login staying = login(staff, "STAFF");
        redis.down = true;
        doThrow(new DataAccessResourceFailureException("연결 실패")).when(store).find(any(), any());
        doThrow(new DataAccessResourceFailureException("연결 실패")).when(store).revokeSession(any(), any());

        // when
        int answered = logout(leaving).statusCode();
        reset(store);
        redis.down = false;
        long deadline = System.nanoTime() + java.time.Duration.ofSeconds(15).toNanos();
        while (revocations() == 0 && System.nanoTime() < deadline) {
            pause(200);
        }

        // then
        assertThat(answered).isEqualTo(503);
        assertThat(revocations()).isEqualTo(1);
        assertThat(List.of(read(leaving).statusCode(), refresh(leaving).statusCode())).containsOnly(401);
        assertThat(read(staying).statusCode()).as("다른 로그인은 그대로").isEqualTo(200);
    }

    @Test
    @DisplayName("틀린 비밀번호 서른 번이 한꺼번에 와도 비밀번호 확인은 다섯 번까지만 하고 대소문자를 바꿔도 횟수를 나누지 못한다")
    void parallelWrongPasswordsAreCountedOnce() throws Exception {
        // given
        resetPassword(login(admin, "ADMIN").access());
        List<Integer> codes = new java.util.concurrent.CopyOnWriteArrayList<>();
        List<String> ids = List.of("revoke-staff", "Revoke-Staff", "REVOKE-STAFF");
        var ready = new java.util.concurrent.CyclicBarrier(30);

        // when
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(30)) {
            for (int i = 0; i < 30; i++) {
                String id = ids.get(i % ids.size());
                pool.submit(() -> {
                    ready.await();
                    return codes.add(signIn(id, "Wrongpass9!"));
                });
            }
        }
        int right = signIn("revoke-staff", "Renewedpass9!");

        // then
        assertThat(codes).hasSize(30).containsOnly(401);
        org.mockito.Mockito.verify(accountLockService, org.mockito.Mockito.times(5)).recordFailedAttempt(any());
        assertThat(right).as("잠긴 뒤에는 맞는 비밀번호도 거절").isEqualTo(401);
    }

    @Test
    @DisplayName("네 번 틀린 뒤 맞으면 로그인되고 횟수는 처음부터 다시 센다")
    void correctPasswordClearsCount() throws Exception {
        // given
        resetPassword(login(admin, "ADMIN").access());

        // when
        List<Integer> answers = new java.util.ArrayList<>();
        for (int round = 0; round < 2; round++) {
            for (int i = 0; i < 4; i++) {
                signIn("revoke-staff", "Wrongpass9!");
            }
            answers.add(signIn("revoke-staff", "Renewedpass9!"));
        }

        // then
        assertThat(answers).containsOnly(200);
    }

    @Test
    @DisplayName("정지된 직원이 맞는 비밀번호로 여러 번 시도해도 실패 횟수로 세지 않아 해제 뒤 바로 로그인된다")
    void suspendedAttemptsAreNotCounted() throws Exception {
        // given
        resetPassword(login(admin, "ADMIN").access());
        jdbc.update("UPDATE `user` SET account_status = 'SUSPENDED' WHERE id = ?", staff);

        // when
        List<Integer> refused = new java.util.ArrayList<>();
        for (int i = 0; i < 7; i++) {
            refused.add(signIn("revoke-staff", "Renewedpass9!"));
        }
        jdbc.update("UPDATE `user` SET account_status = 'ACTIVE' WHERE id = ?", staff);

        // then
        assertThat(refused).containsOnly(401);
        assertThat(signIn("revoke-staff", "Renewedpass9!")).isEqualTo(200);
    }

    @Test
    @DisplayName("로그인 처리가 끝맺지 못하고 끊겨도 30초 안에 자리가 비고 진행 중인 로그인은 실패로 세지 않는다")
    void unfinishedAttemptsExpire() throws Exception {
        // given
        resetPassword(login(admin, "ADMIN").access());
        for (int i = 0; i < 4; i++) {
            accountLockService.tooManyAttempts("revoke-staff");
        }

        // when
        int wrong = signIn("revoke-staff", "Wrongpass9!");
        boolean locked = accountLockService.isAccountLocked("revoke-staff");
        Long left = codes().getExpire("running_attempt:revoke-staff", java.util.concurrent.TimeUnit.MILLISECONDS);
        codes().delete("running_attempt:revoke-staff");

        // then
        assertThat(wrong).isEqualTo(401);
        assertThat(locked).as("진행 중인 네 건과 실패 한 건으로 잠기지 않음").isFalse();
        assertThat(left).isBetween(1L, 30_000L);
        assertThat(signIn("revoke-staff", "Renewedpass9!")).isEqualTo(200);
    }

    private int signIn(String loginId, String password) throws Exception {
        return send("POST", "/api/auth/login", null,
                "{\"loginId\":\"" + loginId + "\",\"password\":\"" + password + "\"}").statusCode();
    }

    private long revocations() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM token_revocation", Long.class);
    }

    private Long user(String loginId, String role) {
        jdbc.update("INSERT INTO `user` (role, account_status, login_id, password, name, intt_cd, created_date, last_modified_date) "
                + "VALUES (?, 'ACTIVE', ?, 'synthetic-not-a-password', ?, ?, NOW(6), NOW(6))", role, loginId, loginId, HOME);
        return jdbc.queryForObject("SELECT id FROM `user` WHERE login_id = ?", Long.class, loginId);
    }

    private void resetPassword(String manager) {
        try {
            assertThat(send("POST", "/api/users/" + staff + "/reset-password", manager, "{\"newPassword\":\"Renewedpass9!\"}").statusCode()).isEqualTo(200);
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    private void awaitSecondRecord() {
        org.mockito.Mockito.verify(store, org.mockito.Mockito.timeout(5_000).times(2)).revokeUsers(any(), any());
        pause(300);
        org.mockito.Mockito.clearInvocations(store);
    }

    private static void pause(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private String status() {
        return jdbc.queryForObject("SELECT account_status FROM `user` WHERE id = ?", String.class, staff);
    }

    private Login login(Long userId, String role) {
        var tokens = jwtUtil.generateTokenPair(userId, role, HOME);
        refreshTokenService.saveRefreshToken(userId, tokens.getRefreshToken().getValue());
        return new Login(tokens.getAccessToken().getValue(), tokens.getRefreshToken().getValue());
    }

    private HttpResponse<String> read(Login login) throws Exception {
        return send("GET", READ, login.access(), null);
    }

    private HttpResponse<String> refresh(Login login) throws Exception {
        return send("POST", "/api/auth/refresh", null, "{\"refreshToken\":\"" + login.refresh() + "\"}");
    }

    private HttpResponse<String> logout(Login login) throws Exception {
        return send("POST", "/api/auth/logout", login.access(),
                "{\"token\":\"" + login.access() + "\",\"refreshToken\":\"" + login.refresh() + "\"}");
    }

    private HttpResponse<String> send(String method, String path, String token, String body) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + serverPort + path))
                .header("Content-Type", "application/json")
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
}
