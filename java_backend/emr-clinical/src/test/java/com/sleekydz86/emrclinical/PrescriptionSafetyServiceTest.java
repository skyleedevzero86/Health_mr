package com.sleekydz86.emrclinical;

import com.sleekydz86.emrclinical.prescription.api.exception.DrugInfoApiException;
import com.sleekydz86.emrclinical.prescription.dto.PrescriptionItemCreateRequest;
import com.sleekydz86.emrclinical.prescription.dto.SafetyCheckResult;
import com.sleekydz86.emrclinical.prescription.dto.SafetyCheckStatus;
import com.sleekydz86.emrclinical.prescription.dur.repository.DrugCodeMappingRepository;
import com.sleekydz86.emrclinical.prescription.dur.repository.DurContraindicationRepository;
import com.sleekydz86.emrclinical.prescription.service.DrugInfoService;
import com.sleekydz86.emrclinical.prescription.service.PrescriptionSafetyService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PrescriptionSafetyServiceTest {

    private DrugInfoService drugInfoService;
    private PrescriptionSafetyService safetyService;

    @BeforeEach
    void setUp() {
        drugInfoService = mock(DrugInfoService.class);
        safetyService = new PrescriptionSafetyService(drugInfoService,
                mock(DrugCodeMappingRepository.class), mock(DurContraindicationRepository.class));
        ReflectionTestUtils.setField(safetyService, "drugValidationEnabled", true);
        ReflectionTestUtils.setField(safetyService, "durCheckEnabled", true);
    }

    private PrescriptionItemCreateRequest item(String drugCode) {
        PrescriptionItemCreateRequest request = new PrescriptionItemCreateRequest();
        request.setDrugCode(drugCode);
        return request;
    }

    @Test
    @DisplayName("안내문이 있으면 확인함 상태와 안내 목록을 돌려준다")
    void returnsNoticesWhenCheckSucceeds() {
        // given
        List<String> codes = List.of("200000001", "200000002");
        when(drugInfoService.checkDrugInteractions(codes)).thenReturn(List.of("병용 시 주의가 필요합니다."));

        // when
        SafetyCheckResult result = safetyService.check(codes);

        // then
        assertThat(result.getStatus()).isEqualTo(SafetyCheckStatus.CHECKED);
        assertThat(result.getNotices()).containsExactly("병용 시 주의가 필요합니다.");
    }

    @Test
    @DisplayName("안내문이 없으면 확인함 상태와 빈 목록을 돌려준다")
    void returnsEmptyNoticesWhenNothingFound() {
        // given
        List<String> codes = List.of("200000001", "200000002");
        when(drugInfoService.checkDrugInteractions(codes)).thenReturn(List.of());

        // when
        SafetyCheckResult result = safetyService.check(codes);

        // then
        assertThat(result.getStatus()).isEqualTo(SafetyCheckStatus.CHECKED);
        assertThat(result.getNotices()).isEmpty();
    }

    @Test
    @DisplayName("외부 API가 실패해도 예외 없이 확인 불가 상태를 돌려준다")
    void returnsUnavailableWhenExternalApiFails() {
        // given
        List<String> codes = List.of("200000001", "200000002");
        when(drugInfoService.checkDrugInteractions(codes))
                .thenThrow(new DrugInfoApiException("의약품 정보 조회 실패: 시간 초과"));

        // when
        SafetyCheckResult result = safetyService.check(codes);

        // then
        assertThat(result.getStatus()).isEqualTo(SafetyCheckStatus.UNAVAILABLE);
        assertThat(result.getNotices()).isEmpty();
    }

    @Test
    @DisplayName("약품이 한 개뿐이면 외부 호출 없이 건너뜀 상태를 돌려준다")
    void skipsWhenSingleDrug() {
        // given
        List<String> codes = List.of("200000001");

        // when
        SafetyCheckResult result = safetyService.check(codes);

        // then
        assertThat(result.getStatus()).isEqualTo(SafetyCheckStatus.SKIPPED);
        verify(drugInfoService, never()).checkDrugInteractions(anyList());
    }

    @Test
    @DisplayName("약품 검증 설정이 꺼져 있으면 외부 호출 없이 건너뜀 상태를 돌려준다")
    void skipsWhenValidationDisabled() {
        // given
        ReflectionTestUtils.setField(safetyService, "drugValidationEnabled", false);
        List<String> codes = List.of("200000001", "200000002");

        // when
        SafetyCheckResult result = safetyService.check(codes);

        // then
        assertThat(result.getStatus()).isEqualTo(SafetyCheckStatus.SKIPPED);
        verify(drugInfoService, never()).checkDrugInteractions(anyList());
    }

    @Test
    @DisplayName("처방 항목에서 빈 약품 코드는 빼고 확인한다")
    void ignoresBlankCodesInItems() {
        // given
        List<PrescriptionItemCreateRequest> items = new ArrayList<>();
        items.add(item("200000001"));
        items.add(item(" "));
        items.add(item(null));
        items.add(item("200000002"));
        when(drugInfoService.checkDrugInteractions(List.of("200000001", "200000002"))).thenReturn(List.of());

        // when
        SafetyCheckResult result = safetyService.checkItems(items);

        // then
        assertThat(result.getStatus()).isEqualTo(SafetyCheckStatus.CHECKED);
        verify(drugInfoService).checkDrugInteractions(List.of("200000001", "200000002"));
    }

    @Test
    @DisplayName("처방 항목이 없으면 건너뜀 상태를 돌려준다")
    void skipsWhenItemsAreMissing() {
        // given
        List<PrescriptionItemCreateRequest> items = null;

        // when
        SafetyCheckResult result = safetyService.checkItems(items);

        // then
        assertThat(result.getStatus()).isEqualTo(SafetyCheckStatus.SKIPPED);
        verify(drugInfoService, never()).checkDrugInteractions(anyList());
    }
}
