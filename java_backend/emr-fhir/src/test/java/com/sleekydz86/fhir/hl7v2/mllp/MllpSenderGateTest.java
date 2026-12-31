package com.sleekydz86.fhir.hl7v2.mllp;

import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.user.entity.UserEntity;
import com.sleekydz86.domain.institution.service.InstitutionService;
import com.sleekydz86.domain.user.repository.UserRepository;
import com.sleekydz86.domain.user.type.AccountStatus;
import com.sleekydz86.domain.user.type.RoleType;
import com.sleekydz86.fhir.hl7v2.Hl7v2InboundService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(OutputCaptureExtension.class)
class MllpSenderGateTest {

    private static final String KEY = "k".repeat(32);

    private final Hl7v2InboundService inboundService = mock(Hl7v2InboundService.class);
    private final UserRepository users = mock(UserRepository.class);
    private final InstitutionService memberships = mock(InstitutionService.class);

    @BeforeEach
    void setUp() {
        UserEntity recorder = mock(UserEntity.class);
        when(recorder.getId()).thenReturn(7L);
        when(recorder.getAccountStatus()).thenReturn(AccountStatus.ACTIVE);
        when(recorder.getRole()).thenReturn(RoleType.MEDICAL_RECORDS);
        when(users.findById(7L)).thenReturn(Optional.of(recorder));
        when(memberships.findActiveCodesOf(7L)).thenReturn(List.of("T001"));
        TenantContext.clear();
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("받는 동안에만 그 병원이고 끝나거나 실패하면 병원 정보가 남지 않으며 열쇠를 지운 내용만 넘긴다")
    void clearsHospitalAfterward(CapturedOutput output) throws Exception {
        // given
        List<String> seen = new ArrayList<>();
        when(inboundService.receive(eq(7L), any())).thenAnswer(call -> {
            seen.add(TenantContext.requireTenantId());
            seen.add(call.getArgument(1));
            return "받음";
        }).thenThrow(new IllegalStateException("저장 실패"));

        // when
        String answer = gate(KEY).apply(message("^~\\&", "LAB", KEY));
        String after = TenantContext.getTenantId();
        assertThatThrownBy(() -> gate(KEY).apply(message("^~\\&", "LAB", KEY))).isInstanceOf(IllegalStateException.class);

        // then
        assertThat(answer).isEqualTo("받음");
        assertThat(seen).containsExactly("T001", message("^~\\&", "LAB", ""));
        assertThat(after).isNull();
        assertThat(TenantContext.getTenantId()).isNull();
        assertThat(output.getAll()).doesNotContain(KEY).doesNotContain("홍길동");
    }

    @Test
    @DisplayName("짧은 열쇠는 해시가 맞아도 거절하고 구분 글자를 바꾼 메시지도 거절하며 로그에 열쇠와 이름이 없다")
    void refusesShortKeyAndOtherEncoding(CapturedOutput output) throws Exception {
        // given
        String shortKey = "s".repeat(31);

        // when
        String weak = gate(shortKey).apply(message("^~\\&", "LAB", shortKey));
        String encoding = gate(KEY).apply(message("^~S&", "LAB", KEY));

        // then
        assertThat(List.of(weak, encoding)).allMatch(answer -> answer.contains("MSA|AR"));
        verifyNoInteractions(inboundService);
        assertThat(output.getAll()).contains("HL7 수신을 거절했습니다").doesNotContain(shortKey).doesNotContain(KEY).doesNotContain("홍길동");
    }

    @ParameterizedTest
    @ValueSource(strings = {"LAB", "lab", "LÁB", "ＬＡＢ", " LAB", "LAB\u00AD", "ŁAB"})
    @DisplayName("전용 접속으로 연결된 곳의 이름은 데이터베이스가 같게 보는 글자까지 웹 요청으로 쓸 수 없다")
    void reservesConnectedNames(String application) throws Exception {
        // given when then
        assertThat(gate(KEY).refuseIfReserved(message("^~\\&", application, ""))).contains("MSA|AR|C1");
    }

    @Test
    @DisplayName("연결되지 않은 이름과 읽을 수 없는 메시지는 웹 요청의 원래 처리에 맡긴다")
    void leavesOtherNames() throws Exception {
        // given when then
        assertThat(gate(KEY).refuseIfReserved(message("^~\\&", "WARD", ""))).isNull();
        assertThat(gate(KEY).refuseIfReserved(message("^~\\&", "LAB한빛", ""))).isNull();
        assertThat(gate(KEY).refuseIfReserved(message("^~\\&", "A".repeat(50), ""))).isNull();
        assertThat(gate(KEY).refuseIfReserved(message("^~\\&", "A".repeat(51), ""))).contains("MSA|AR|C1");
        assertThat(gate(KEY).refuseIfReserved("읽을 수 없음")).isNull();
    }

    private MllpSenderGate gate(String key) throws Exception {
        String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8)));
        return new MllpSenderGate(List.of(new MllpProperties.Sender("LAB", "HANBIT", hash, "T001", 7L)), inboundService, users, memberships);
    }

    private static String message(String encoding, String application, String key) {
        return "MSH|" + encoding + "|" + application + "|HANBIT|HEALTH_MR|HANBIT|20261231163005|" + key
                + "|ADT^A04|C1|P|2.5.1\rPID|1||1^^^X||홍길동|||M\r";
    }
}
