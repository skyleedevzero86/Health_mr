package com.sleekydz86.core.security.jwt;

import static org.mockito.Mockito.verify;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.any;
import com.sleekydz86.core.tenant.TenantContext;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class JwtAuthenticationFilterTenantTest {

    private static final Long HOME_MEMBER = 1L;
    private static final Long MEMBERLESS = 2L;
    private static final Long ADMIN = 3L;

    private JwtUtil jwtUtil;
    private JwtAuthenticationFilter filter;
    private JwtAuthenticationEntryPoint entryPoint;
    private boolean databaseDown;
    private final Map<Long, List<String>> memberships = new HashMap<>();
    private final List<String> activeInstitutions = new ArrayList<>();
    private final List<String> observedTenantIds = new ArrayList<>();
    private final List<Boolean> observedAdmin = new ArrayList<>();
    private final List<Boolean> observedBelongs = new ArrayList<>();
    private final List<List<String>> observedTenantIdLists = new ArrayList<>();
    private final List<Long> resolverCalls = new ArrayList<>();
    private final List<Boolean> observedAuthenticated = new ArrayList<>();

    @BeforeEach
    void setUp() {
        byte[] secret = new byte[64];
        new SecureRandom().nextBytes(secret);
        jwtUtil = new JwtUtil();
        ReflectionTestUtils.setField(jwtUtil, "secret", Base64.getEncoder().encodeToString(secret));
        jwtUtil.init();
        TokenBlacklistService blacklist = mock(TokenBlacklistService.class);
        activeInstitutions.addAll(List.of("T001", "T002", "T003"));
        memberships.put(HOME_MEMBER, List.of("T001", "T003"));
        memberships.put(MEMBERLESS, List.of());
        TenantResolver resolver = new TenantResolver() {
            @Override
            public List<String> findInstitutionCodesByUserId(Long userId) {
                resolverCalls.add(userId);
                return memberships.getOrDefault(userId, List.of());
            }

            @Override
            public boolean isActiveInstitution(String institutionCode) {
                if (databaseDown) {
                    throw new org.springframework.dao.DataAccessResourceFailureException("연결 실패");
                }
                return activeInstitutions.contains(institutionCode);
            }
        };
        entryPoint = mock(JwtAuthenticationEntryPoint.class);
        filter = new JwtAuthenticationFilter(jwtUtil, entryPoint, blacklist, resolver);
        TenantContext.clear();
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("병원 소속을 DB 에서 확인하지 못하면 요청을 넘기지 않고 확인 장애로 알린다")
    void databaseFailureIsReportedAsUnavailable() throws Exception {
        // given
        databaseDown = true;

        // when
        run(token(HOME_MEMBER, "STAFF", "T001"));

        // then
        assertThat(observedTenantIds).isEmpty();
        verify(entryPoint).commence(any(), any(), argThat(error ->
                error instanceof CustomAuthenticationException custom && custom.getErrorCode() == ErrorCode.TOKEN_CHECK_UNAVAILABLE));
    }

    @Test
    @DisplayName("사용이 중지된 병원의 직원 토큰은 요청이 서비스까지 가지 못하고 다시 사용하면 살아난다")
    void suspendedInstitutionBlocksStaffToken() throws Exception {
        // given
        String token = token(HOME_MEMBER, "STAFF", "T001");
        activeInstitutions.remove("T001");

        // when
        run(token);
        List<String> whileSuspended = List.copyOf(observedTenantIds.stream().map(String::valueOf).toList());
        activeInstitutions.add("T001");
        run(token);

        // then
        assertThat(whileSuspended).isEmpty();
        assertThat(observedTenantIds).containsExactly("T001");
    }

    @Test
    @DisplayName("N3 소속이 없는 사용자는 토큰에 기관 코드가 있어도 현재 기관이 정해지지 않는다")
    void memberlessClaimIsNotTrusted() throws Exception {
        // given
        String token = token(MEMBERLESS, "STAFF", "T001");

        // when
        run(token);

        // then
        assertThat(observedTenantIds).containsExactly((String) null);
        assertThat(observedBelongs).containsExactly(false);
        assertThat(observedAdmin).containsExactly(false);
        assertThat(observedTenantIdLists).containsExactly((List<String>) null);
    }

    @Test
    @DisplayName("소속 기관과 같은 토큰 기관은 현재 기관이 된다")
    void claimInsideMembershipIsUsed() throws Exception {
        // given
        String token = token(HOME_MEMBER, "STAFF", "T003");

        // when
        run(token);

        // then
        assertThat(observedTenantIds).containsExactly("T003");
    }

    @Test
    @DisplayName("소속에 없는 토큰 기관은 첫 소속이나 주 소속으로 대체하지 않고 인증만 유지한 채 현재 기관을 비운다")
    void claimOutsideMembershipIsNotSubstituted() throws Exception {
        // given
        String token = token(HOME_MEMBER, "STAFF", "T002");

        // when
        run(token);

        // then
        assertThat(observedTenantIds).containsExactly((String) null);
        assertThat(observedAuthenticated).as("인증 실패와 기관 없음 구분").containsExactly(true);
        assertThat(observedTenantIdLists).containsExactly(List.of("T001", "T003"));
    }

    @Test
    @DisplayName("같은 스레드의 다음 요청에 이전 요청 기관이 남지 않는다")
    void previousRequestTenantDoesNotLeak() throws Exception {
        // given
        String member = token(HOME_MEMBER, "STAFF", "T001");
        String memberless = token(MEMBERLESS, "STAFF", null);

        // when
        run(member);
        run(memberless);

        // then
        assertThat(observedTenantIds).containsExactly("T001", null);
        assertThat(TenantContext.getTenantId()).isNull();
    }

    @Test
    @DisplayName("ADMIN 토큰의 병원이 사용 중이 아니면 기관 없이 관리자 표시만 정해지고 소속을 조회하지 않는다")
    void adminGetsNoTenant() throws Exception {
        // given
        activeInstitutions.clear();
        String token = token(ADMIN, "ADMIN", "T001");

        // when
        run(token);

        // then
        assertThat(observedTenantIds).containsExactly((String) null);
        assertThat(observedAdmin).containsExactly(true);
        assertThat(observedBelongs).containsExactly(false);
        assertThat(resolverCalls).isEmpty();
    }

    @Test
    @DisplayName("ADMIN 이 고른 병원이 사용 중이면 그 병원만 현재 기관이 되고 중지되면 다음 요청부터 기관이 사라진다")
    void adminSelectionFollowsInstitutionState() throws Exception {
        // given
        String token = token(ADMIN, "ADMIN", "T001");
        activeInstitutions.add("T001");

        // when
        run(token);
        activeInstitutions.clear();
        run(token);

        // then
        assertThat(observedTenantIds).containsExactly("T001", null);
        assertThat(observedAdmin).containsExactly(true, true);
        assertThat(observedBelongs).containsExactly(true, false);
    }

    @Test
    @DisplayName("소속이 있는 사용자의 토큰에 기관이 없으면 첫 소속을 고르지 않고 현재 기관을 비운다")
    void memberWithoutClaimGetsNoCurrentInstitution() throws Exception {
        // given
        String token = token(HOME_MEMBER, "STAFF", null);

        // when
        run(token);

        // then
        assertThat(observedTenantIds).containsExactly((String) null);
        assertThat(observedTenantIdLists).containsExactly(List.of("T001", "T003"));
        assertThat(observedAuthenticated).containsExactly(true);
    }

    private String token(Long userId, String role, String inttCd) {
        return jwtUtil.generateAccessToken(userId, role, inttCd).getValue();
    }

    private void run(String token) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/patient");
        request.addHeader("Authorization", "Bearer " + token);
        FilterChain chain = (req, res) -> {
            observedTenantIds.add(TenantContext.getTenantId());
            observedAdmin.add(TenantContext.isAdmin());
            observedBelongs.add(TenantContext.belongsToTenant("T001"));
            observedTenantIdLists.add(TenantContext.getTenantIds());
            observedAuthenticated.add(SecurityContextHolder.getContext().getAuthentication() != null);
        };
        filter.doFilter(request, new MockHttpServletResponse(), chain);
        SecurityContextHolder.clearContext();
    }
}
