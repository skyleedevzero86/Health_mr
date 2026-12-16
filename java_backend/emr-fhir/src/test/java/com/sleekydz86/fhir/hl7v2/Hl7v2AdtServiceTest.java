package com.sleekydz86.fhir.hl7v2;

import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.domain.patient.service.PatientService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class Hl7v2AdtServiceTest {

    private final PatientService patientService = mock(PatientService.class);
    private final Hl7v2AdtService service = new Hl7v2AdtService(patientService);

    private PatientEntity patient() {
        PatientEntity patient = mock(PatientEntity.class);
        when(patient.getPatientNoValue()).thenReturn(1001L);
        when(patient.getPatientName()).thenReturn("홍길동");
        when(patient.getPatientGender()).thenReturn("남");
        when(patient.getPatientBirth()).thenReturn(LocalDate.of(1990, 1, 2));
        return patient;
    }

    @Test
    @DisplayName("환자를 읽기 기록과 함께 조회해 ADT 메시지를 만들고 다시 읽으면 같은 값이다")
    void buildsAdtFromPatientWithAudit() {
        // given
        PatientEntity patient = patient();
        when(patientService.readPatientWithAudit(9L, 1001L, "전원 요청")).thenReturn(patient);

        // when
        String message = service.buildAdt(9L, 1001L, "A04", "전원 요청");
        Hl7v2AdtData read = Hl7v2AdtCodec.read(message);

        // then
        verify(patientService).readPatientWithAudit(9L, 1001L, "전원 요청");
        assertThat(read.patientNo()).isEqualTo("1001");
        assertThat(read.patientName()).isEqualTo("홍길동");
        assertThat(read.gender()).isEqualTo("M");
        assertThat(read.birthDate()).isEqualTo(LocalDate.of(1990, 1, 2));
        assertThat(read.controlId()).startsWith("HMR");
    }

    @Test
    @DisplayName("A01 입원 메시지는 환자 구분이 입원이고 A04는 외래이다")
    void patientClassFollowsEvent() {
        // given
        PatientEntity patient = patient();
        when(patientService.readPatientWithAudit(9L, 1001L, null)).thenReturn(patient);

        // when
        Hl7v2AdtData a01 = Hl7v2AdtCodec.read(service.buildAdt(9L, 1001L, "a01", null));
        Hl7v2AdtData a04 = Hl7v2AdtCodec.read(service.buildAdt(9L, 1001L, null, null));

        // then
        assertThat(a01.patientClass()).isEqualTo("I");
        assertThat(a04.patientClass()).isEqualTo("O");
    }

    @Test
    @DisplayName("환자가 없으면 메시지를 만들지 않고 그대로 실패한다")
    void missingPatientFails() {
        // given
        when(patientService.readPatientWithAudit(anyLong(), anyLong(), any()))
                .thenThrow(new NotFoundException("환자를 찾을 수 없습니다."));

        // when then
        assertThatThrownBy(() -> service.buildAdt(9L, 5L, null, null)).isInstanceOf(NotFoundException.class);
    }

    @Test
    @DisplayName("지원하지 않는 이벤트는 환자를 읽기 전에 거부된다")
    void unsupportedEventRejectedBeforeRead() {
        // given when then
        assertThatThrownBy(() -> service.buildAdt(9L, 1001L, "A40", null)).isInstanceOf(ValidationException.class);
        verify(patientService, never()).readPatientWithAudit(anyLong(), anyLong(), any());
    }

    @ParameterizedTest
    @CsvSource({"남,M", "여,F", "MALE,M", "female,F", "OTHER,O", "모름,U", "'',U"})
    @DisplayName("성별 값이 HL7 코드로 바뀐다")
    void genderMapping(String input, String expected) {
        // given when then
        assertThat(Hl7v2AdtService.toHl7Gender(input)).isEqualTo(expected);
    }

    @Test
    @DisplayName("검증 API는 정상 메시지에 AA를 잘못된 메시지에 AE나 AR을 돌려준다")
    void validateReturnsAck() {
        // given
        String ok = "MSH|^~\\&|A|F|R|F|20261216163005||ADT^A04|C1|P|2.5.1\rPID|1||1^^^X||가|||M\r";
        String invalid = "MSH|^~\\&|A|F|R|F|20261216163005||ADT^A04|C2|P|2.5.1\rPID|1\r";
        String garbage = "이건 HL7이 아님";

        // when then
        assertThat(service.validate(ok)).contains("MSA|AA|C1");
        assertThat(service.validate(invalid)).contains("MSA|AE|C2");
        assertThat(service.validate(garbage)).contains("MSA|AR|");
        verify(patientService, never()).readPatientWithAudit(anyLong(), anyLong(), any());
    }

    @Test
    @DisplayName("검증 응답에는 환자 이름이 들어가지 않는다")
    void ackDoesNotEchoPatientData() {
        // given
        String bad = "MSH|^~\\&|A|F|R|F|20261216163005||ADT^A04|C3|P|2.5.1\rPID|1||1^^^X||비밀이름||29990101|M\r";

        // when
        String ack = service.validate(bad);

        // then
        assertThat(ack).doesNotContain("비밀이름").doesNotContain("2999");
    }
}
