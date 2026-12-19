package com.sleekydz86.emrclinical;

import com.sleekydz86.core.security.masking.interceptor.SensitiveDataInterceptor;
import com.sleekydz86.core.security.masking.service.DataMaskingService;
import com.sleekydz86.domain.patient.dto.PatientDetailResponse;
import com.sleekydz86.domain.patient.dto.PatientListResponse;
import com.sleekydz86.domain.patient.dto.PatientSearchResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class MaskingByRoleTest {

    private final SensitiveDataInterceptor advice = new SensitiveDataInterceptor(new DataMaskingService());

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    private void loginAs(String role) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "user", null, List.of(new SimpleGrantedAuthority("ROLE_" + role))));
    }

    private PatientDetailResponse detail() {
        return PatientDetailResponse.builder().patientNo(100L).patientName("홍길동")
                .patientRrn("900101-1234567").patientAddress("서울시 강남구 테헤란로 123")
                .patientEmail("abc@test.com").patientTel("010-1234-5678").patientPassport("M12345678").build();
    }

    private PatientDetailResponse write(Object body) {
        return (PatientDetailResponse) advice.beforeBodyWrite(body, null, null, null, null, null);
    }

    @ParameterizedTest(name = "{0} 주민번호={1} 연락처={2} 이메일={3} 주소={4}")
    @CsvSource({
            "DOCTOR,900101-1******,*******5678,ab***@test.com,서울시 강남 ***",
            "NURSE,900101-1******,010-1234-5678,ab***@test.com,서울시 강남 ***",
            "STAFF,900101-1234567,010-1234-5678,abc@test.com,서울시 강남구 테헤란로 123",
            "PHARMACIST,900101-1******,*******5678,ab***@test.com,서울시 강남 ***",
            "MEDICAL_RECORDS,900101-1234567,*******5678,ab***@test.com,서울시 강남구 테헤란로 123",
            "ADMIN,900101-1234567,010-1234-5678,abc@test.com,서울시 강남구 테헤란로 123"
    })
    @DisplayName("환자 상세는 역할마다 규칙표대로 보인다")
    void detailFollowsTable(String role, String rrn, String tel, String email, String address) {
        // given
        loginAs(role);

        // when
        PatientDetailResponse response = write(detail());

        // then
        assertThat(response.patientRrn()).isEqualTo(rrn);
        assertThat(response.patientTel()).isEqualTo(tel);
        assertThat(response.patientEmail()).isEqualTo(email);
        assertThat(response.patientAddress()).isEqualTo(address);
        assertThat(response.patientName()).isEqualTo("홍길동");
    }

    @Test
    @DisplayName("여권번호는 STAFF와 의무기록실만 원문이다")
    void passportOnlyForStaffAndRecords() {
        // given
        loginAs("DOCTOR");

        // when
        PatientDetailResponse doctor = write(detail());
        loginAs("MEDICAL_RECORDS");
        PatientDetailResponse records = write(detail());

        // then
        assertThat(doctor.patientPassport()).isEqualTo("*********");
        assertThat(records.patientPassport()).isEqualTo("M12345678");
    }

    @Test
    @DisplayName("원본 객체는 바뀌지 않고 가린 복사본이 나간다")
    void originalIsNotMutated() {
        // given
        loginAs("DOCTOR");
        PatientDetailResponse original = detail();

        // when
        PatientDetailResponse masked = write(original);

        // then
        assertThat(masked).isNotSameAs(original);
        assertThat(original.patientRrn()).isEqualTo("900101-1234567");
    }

    @Test
    @DisplayName("검색 목록과 페이지 목록은 STAFF도 연락처와 이메일이 가려진다")
    void listsAreMaskedForEveryone() {
        // given
        loginAs("STAFF");
        PatientSearchResponse search = PatientSearchResponse.builder().patientNo(1L).patientName("홍길동")
                .patientTel("010-1234-5678").patientEmail("abc@test.com").build();
        PatientListResponse listed = PatientListResponse.builder().patientNo(1L).patientName("홍길동")
                .patientTel("010-1234-5678").patientEmail("abc@test.com").build();

        // when
        @SuppressWarnings("unchecked")
        List<PatientSearchResponse> searchResult = (List<PatientSearchResponse>) advice.beforeBodyWrite(
                List.of(search), null, null, null, null, null);
        @SuppressWarnings("unchecked")
        PageImpl<PatientListResponse> pageResult = (PageImpl<PatientListResponse>) advice.beforeBodyWrite(
                new PageImpl<>(List.of(listed), PageRequest.of(0, 10), 1), null, null, null, null, null);

        // then
        assertThat(searchResult.get(0).patientTel()).isEqualTo("*******5678");
        assertThat(searchResult.get(0).patientEmail()).isEqualTo("ab***@test.com");
        assertThat(pageResult.getContent().get(0).patientTel()).isEqualTo("*******5678");
        assertThat(pageResult.getTotalElements()).isEqualTo(1);
    }

    @Test
    @DisplayName("지도 안에 담긴 응답도 가려진다")
    void nestedInMapIsMasked() {
        // given
        loginAs("DOCTOR");

        // when
        @SuppressWarnings("unchecked")
        Map<String, Object> result = (Map<String, Object>) advice.beforeBodyWrite(
                Map.of("message", "성공", "data", detail()), null, null, null, null, null);

        // then
        assertThat(((PatientDetailResponse) result.get("data")).patientRrn()).isEqualTo("900101-1******");
        assertThat(result.get("message")).isEqualTo("성공");
    }

    @Test
    @DisplayName("로그인 정보가 없으면 모두 가려진다")
    void anonymousIsMasked() {
        // given
        SecurityContextHolder.clearContext();

        // when
        PatientDetailResponse response = write(detail());

        // then
        assertThat(response.patientRrn()).isEqualTo("900101-1******");
        assertThat(response.patientTel()).isEqualTo("*******5678");
    }

    @Test
    @DisplayName("가릴 항목이 없는 응답은 그대로 나간다")
    void plainBodiesAreUntouched() {
        // given
        loginAs("DOCTOR");
        Map<String, Object> body = Map.of("message", "성공");

        // when
        Object result = advice.beforeBodyWrite(body, null, null, null, null, null);

        // then
        assertThat(result).isSameAs(body);
    }
}
