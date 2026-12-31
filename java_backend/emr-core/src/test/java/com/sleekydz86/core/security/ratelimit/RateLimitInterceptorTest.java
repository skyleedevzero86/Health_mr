package com.sleekydz86.core.security.ratelimit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sleekydz86.core.security.jwt.JwtSendErrorService;
import com.sleekydz86.core.tenant.TenantContext;
import jakarta.servlet.DispatcherType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerMapping;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

@DisplayName("요청 제한")
class RateLimitInterceptorTest {

    private static final String HOSPITAL_ADDRESS = "203.0.113.10";
    private static final String PROXY = "10.1.0.5";
    private static final int USER = 100;
    private static final int INSTITUTION = 250;
    private static final int ADDRESS = 50;
    private static final int LOGIN = 10;
    private static final int REFRESH = 20;

    private RateLimitInterceptor interceptor = interceptor(Duration.ofSeconds(60));

    @SuppressWarnings("unchecked")
    private static RateLimitInterceptor interceptor(Duration window) {
        RateLimitProperties properties = new RateLimitProperties(USER, INSTITUTION, ADDRESS, LOGIN, REFRESH,
                window, Duration.ofMillis(300), Duration.ofSeconds(10), List.of("10.1.0.0/24"));
        return new RateLimitInterceptor(new JwtSendErrorService(new ObjectMapper().findAndRegisterModules()),
                new RateLimitCounter(mock(RedisTemplate.class), properties), new ClientAddressResolver(properties), properties);
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
        TenantContext.clear();
    }

    private MockHttpServletResponse send(String path, String userId, String institution, String remote, String... forwardedFor) throws Exception {
        clear();
        if (userId != null) {
            SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                    userId, null, List.of(new SimpleGrantedAuthority("ROLE_STAFF"))));
            TenantContext.setTenantId(institution);
        }
        MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
        request.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, path);
        request.setRemoteAddr(remote);
        for (String line : forwardedFor) {
            request.addHeader("X-Forwarded-For", line);
        }
        MockHttpServletResponse response = new MockHttpServletResponse();
        boolean passed = interceptor.preHandle(request, response, new Object());
        assertThat(passed).isEqualTo(response.getStatus() == 200);
        return response;
    }

    private int staff(String userId, String institution) throws Exception {
        return send("/api/check-in", userId, institution, HOSPITAL_ADDRESS).getStatus();
    }

    @Test
    @DisplayName("같은 병원 주소를 쓰는 직원 7명이 20건씩 보내도 아무도 막히지 않는다")
    void staffBehindOneAddressDoNotBlockEachOther() throws Exception {
        // given
        int blocked = 0;

        // when
        for (int round = 0; round < 20; round++) {
            for (int user = 1; user <= 7; user++) {
                if (staff(String.valueOf(user), "T001") == 429) {
                    blocked++;
                }
            }
        }

        // then
        assertThat(blocked).isZero();
    }

    @Test
    @DisplayName("직원 한 명이 지나치게 많이 보내면 그 직원만 막히고 초과분이 병원 몫을 쓰지 않아 동료는 자기 몫을 다 쓴다")
    void oneFloodingUserIsBlockedAlone() throws Exception {
        // given
        int blocked = 0;
        for (int i = 0; i < 2000; i++) {
            if (staff("1", "T001") == 429) {
                blocked++;
            }
        }

        // when
        int colleagueBlocked = 0;
        for (int i = 0; i < USER; i++) {
            if (staff("2", "T001") == 429) {
                colleagueBlocked++;
            }
        }

        // then
        assertThat(blocked).isEqualTo(2000 - USER);
        assertThat(colleagueBlocked).isZero();
    }

    @Test
    @DisplayName("병원 전체 상한에 걸리면 직원 제한과 다른 코드로 알리고 다른 병원은 계속 쓴다")
    void institutionLimitIsReportedSeparately() throws Exception {
        // given
        for (int i = 0; i < INSTITUTION; i++) {
            assertThat(staff(String.valueOf(i % 5), "T001")).isEqualTo(200);
        }

        // when
        MockHttpServletResponse institutionLimited = send("/api/check-in", "9", "T001", HOSPITAL_ADDRESS);
        int otherInstitution = staff("20", "T002");
        for (int i = 0; i < USER; i++) {
            staff("30", "T003");
        }
        MockHttpServletResponse userLimited = send("/api/check-in", "30", "T003", HOSPITAL_ADDRESS);

        // then
        assertThat(institutionLimited.getStatus()).isEqualTo(429);
        assertThat(institutionLimited.getContentAsString()).contains("INSTITUTION_RATE_LIMIT_EXCEEDED").contains("병원 전체");
        assertThat(otherInstitution).isEqualTo(200);
        assertThat(userLimited.getStatus()).isEqualTo(429);
        assertThat(userLimited.getContentAsString()).contains("\"RATE_LIMIT_EXCEEDED\"").doesNotContain("병원 전체");
    }

    @Test
    @DisplayName("로그인하지 않은 요청이 주소 머리글을 바꿔 가며 보내도 제한을 피하지 못한다")
    void forgedAddressHeaderDoesNotBypassLimit() throws Exception {
        // given
        int blocked = 0;

        // when
        for (int i = 0; i < 300; i++) {
            if (send("/api/departments/all", null, null, HOSPITAL_ADDRESS, "198.51.100." + i % 250).getStatus() == 429) {
                blocked++;
            }
        }

        // then
        assertThat(blocked).isEqualTo(300 - ADDRESS);
    }

    @ParameterizedTest
    @CsvSource({"/api/auth/login,10", "/api/auth/register,10", "/api/auth/password/reset-request,10", "/api/auth/password/reset,10", "/api/auth/invite/check,10", "/api/auth/invite/email-code,10", "/api/auth/refresh,20"})
    @DisplayName("로그인과 갱신 경로는 토큰을 붙이거나 주소 머리글을 바꿔도 접속 주소로 따로 센다")
    void authenticationPathsAreProtected(String path, int limit) throws Exception {
        // given
        for (int i = 0; i < limit; i++) {
            assertThat(send(path, i % 2 == 0 ? String.valueOf(i) : null, "T001", HOSPITAL_ADDRESS, "198.51.100." + i).getStatus()).isEqualTo(200);
        }

        // when
        MockHttpServletResponse limited = send(path, "77", "T001", HOSPITAL_ADDRESS, "198.51.100.200");
        int otherAddress = send(path, null, null, "203.0.113.99").getStatus();
        int work = staff("1", "T001");

        // then
        assertThat(limited.getStatus()).isEqualTo(429);
        assertThat(limited.getContentAsString()).contains("LOGIN_RATE_LIMIT_EXCEEDED");
        assertThat(otherAddress).isEqualTo(200);
        assertThat(work).isEqualTo(200);
    }

    @Test
    @DisplayName("가입 요청이 몰려 막혀도 같은 주소의 로그인은 막히지 않고 로그인이 막혀도 가입은 막히지 않는다")
    void signUpAndLoginAreCountedApart() throws Exception {
        // given
        for (int i = 0; i < 11; i++) {
            send("/api/auth/invite/check", null, null, HOSPITAL_ADDRESS, "198.51.100.1");
        }

        // when
        int signUp = send("/api/auth/register", null, null, HOSPITAL_ADDRESS, "198.51.100.1").getStatus();
        int login = send("/api/auth/login", null, null, HOSPITAL_ADDRESS, "198.51.100.1").getStatus();
        for (int i = 0; i < 11; i++) {
            send("/api/auth/login", null, null, "203.0.113.99", "198.51.100.1");
        }
        int otherSignUp = send("/api/auth/register", null, null, "203.0.113.99", "198.51.100.1").getStatus();

        // then
        assertThat(signUp).isEqualTo(429);
        assertThat(login).isEqualTo(200);
        assertThat(otherSignUp).isEqualTo(200);
    }

    @Test
    @DisplayName("믿는 프록시가 붙인 주소로는 접속자를 나눠 세고 접속자가 앞에 꾸며 넣은 주소는 쓰지 않는다")
    void trustedProxyAddressIsUsed() throws Exception {
        // given
        for (int i = 0; i < LOGIN; i++) {
            assertThat(send("/api/auth/login", null, null, PROXY, "192.0.2." + i, "198.51.100.1, 10.1.0.9").getStatus()).isEqualTo(200);
        }

        // when
        int same = send("/api/auth/login", null, null, PROXY, "192.0.2.99, 198.51.100.1").getStatus();
        int other = send("/api/auth/login", null, null, PROXY, "198.51.100.2").getStatus();

        // then
        assertThat(same).isEqualTo(429);
        assertThat(other).isEqualTo(200);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"unknown", "evil.example.com", "999.1.1.1", "''", "198.51.100.1:443", "198.51.100.1, garbage"})
    @DisplayName("믿는 프록시가 보낸 값이라도 주소 모양이 아니면 프록시 주소로 센다")
    void malformedForwardedAddressFallsBackToProxy(String header) throws Exception {
        // given
        for (int i = 0; i < LOGIN; i++) {
            send("/api/auth/login", null, null, PROXY);
        }

        // when
        int status = send("/api/auth/login", null, null, PROXY, header).getStatus();

        // then
        assertThat(status).isEqualTo(429);
    }

    @Test
    @DisplayName("IPv6 접속자가 같은 대역에서 주소만 바꿔도 같은 접속자로 센다")
    void ipv6NetworkSharesOneLimit() throws Exception {
        // given
        for (int i = 0; i < LOGIN; i++) {
            send("/api/auth/login", null, null, "2001:db8:1:2::" + Integer.toHexString(i + 1));
        }

        // when
        int sameNetwork = send("/api/auth/login", null, null, "2001:db8:1:2:aaaa::1").getStatus();
        int otherNetwork = send("/api/auth/login", null, null, "2001:db8:1:3::1").getStatus();

        // then
        assertThat(sameNetwork).isEqualTo(429);
        assertThat(otherNetwork).isEqualTo(200);
    }

    @Test
    @DisplayName("막을 때 알린 시간만큼 기다리면 다시 쓸 수 있고 그 전에는 막힌다")
    void retryAfterTellsWhenLimitEnds() throws Exception {
        // given
        interceptor = interceptor(Duration.ofSeconds(2));
        for (int i = 0; i < LOGIN; i++) {
            send("/api/auth/login", null, null, HOSPITAL_ADDRESS);
        }

        // when
        MockHttpServletResponse limited = send("/api/auth/login", null, null, HOSPITAL_ADDRESS);
        long seconds = Long.parseLong(limited.getHeader("Retry-After"));
        Thread.sleep(500);
        int tooEarly = send("/api/auth/login", null, null, HOSPITAL_ADDRESS).getStatus();
        Thread.sleep(seconds * 1000 - 500);
        int afterWait = send("/api/auth/login", null, null, HOSPITAL_ADDRESS).getStatus();

        // then
        assertThat(seconds).isBetween(1L, 2L);
        assertThat(tooEarly).isEqualTo(429);
        assertThat(afterWait).isEqualTo(200);
    }

    @Test
    @DisplayName("오류 화면으로 다시 넘긴 요청은 두 번 세지 않는다")
    void errorDispatchIsNotCountedTwice() throws Exception {
        // given
        MockHttpServletRequest error = new MockHttpServletRequest("GET", "/error");
        error.setDispatcherType(DispatcherType.ERROR);
        error.setRemoteAddr(HOSPITAL_ADDRESS);

        // when
        for (int i = 0; i < ADDRESS * 3; i++) {
            assertThat(interceptor.preHandle(error, new MockHttpServletResponse(), new Object())).isTrue();
        }

        // then
        assertThat(send("/api/departments/all", null, null, HOSPITAL_ADDRESS).getStatus()).isEqualTo(200);
    }

    @Test
    @DisplayName("믿는 프록시 설정이 주소가 아니면 기동을 막는다")
    void invalidTrustedProxyIsRejected() {
        // given
        RateLimitProperties properties = new RateLimitProperties(1, 1, 1, 1, 1, Duration.ofSeconds(60),
                Duration.ofMillis(300), Duration.ofSeconds(10), List.of("proxy.example.com"));

        // when
        // then
        assertThatThrownBy(() -> new ClientAddressResolver(properties)).isInstanceOf(IllegalArgumentException.class);
    }
}
