package com.sleekydz86.app.tenant;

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
    private RefreshTokenService refreshTokenService;

    @MockitoSpyBean
    private com.sleekydz86.domain.auth.service.AccountLockService accountLockService;

    @Autowired
    private com.sleekydz86.domain.user.service.UserService userService;

    @Autowired
    private com.sleekydz86.domain.institution.service.InstitutionService institutionService;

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
        reset(store, refreshTokenService, accountLockService);
        redis.down = false;
        REDIS.clear(redis);
        for (String table : List.of("token_revocation", "audit_log", "attendance", "employment_history", "user_institution", "`user`", "institution")) {
            jdbc.update("DELETE FROM " + table);
        }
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
