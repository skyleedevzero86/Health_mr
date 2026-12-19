package com.sleekydz86.emrclinical;

import com.sleekydz86.emrclinical.prescription.dto.ContraindicationCheckResult;
import com.sleekydz86.emrclinical.prescription.dto.SafetyCheckResult;
import com.sleekydz86.emrclinical.prescription.dto.SafetyCheckStatus;
import com.sleekydz86.emrclinical.prescription.dur.entity.DrugCodeMappingEntity;
import com.sleekydz86.emrclinical.prescription.dur.entity.DurContraindicationEntity;
import com.sleekydz86.emrclinical.prescription.dur.repository.DrugCodeMappingRepository;
import com.sleekydz86.emrclinical.prescription.dur.repository.DurContraindicationRepository;
import com.sleekydz86.emrclinical.prescription.service.DrugInfoService;
import com.sleekydz86.emrclinical.prescription.service.PrescriptionSafetyService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Collection;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PrescriptionContraindicationCheckTest {

    private DrugInfoService drugInfoService;
    private DrugCodeMappingRepository mappingRepository;
    private DurContraindicationRepository contraindicationRepository;
    private PrescriptionSafetyService safetyService;

    @BeforeEach
    void setUp() {
        drugInfoService = mock(DrugInfoService.class);
        mappingRepository = mock(DrugCodeMappingRepository.class);
        contraindicationRepository = mock(DurContraindicationRepository.class);
        safetyService = new PrescriptionSafetyService(drugInfoService, mappingRepository, contraindicationRepository);
        ReflectionTestUtils.setField(safetyService, "drugValidationEnabled", true);
        ReflectionTestUtils.setField(safetyService, "durCheckEnabled", true);
    }

    private DrugCodeMappingEntity mapping(String itemSeq, String productCode) {
        DrugCodeMappingEntity entity = mock(DrugCodeMappingEntity.class);
        when(entity.getItemSeq()).thenReturn(itemSeq);
        when(entity.getProductCode()).thenReturn(productCode);
        return entity;
    }

    private DurContraindicationEntity pair(String codeA, String codeB, String reason) {
        DurContraindicationEntity entity = mock(DurContraindicationEntity.class);
        when(entity.getProductCodeA()).thenReturn(codeA);
        when(entity.getProductCodeB()).thenReturn(codeB);
        when(entity.getProductNameA()).thenReturn("가약");
        when(entity.getProductNameB()).thenReturn("나약");
        when(entity.getNoticeNo()).thenReturn("2026001");
        when(entity.getReason()).thenReturn(reason);
        return entity;
    }

    @Test
    @DisplayName("병용금기 쌍이 있으면 두 약의 품목기준코드와 사유가 안내에 담긴다")
    void returnsNoticeWhenPairExists() {
        // given
        doReturn(List.of(
                mapping("200000001", "644000001"), mapping("200000002", "644000002"))).when(mappingRepository).findByItemSeqs(any());
        doReturn(List.of(
                pair("644000001", "644000002", "함께 쓰면 안 됩니다"))).when(contraindicationRepository).findPairsAmong(anyCollection());

        // when
        SafetyCheckResult result = safetyService.check(List.of("200000001", "200000002"));

        // then
        ContraindicationCheckResult contraindication = result.getContraindication();
        assertThat(contraindication.getStatus()).isEqualTo(SafetyCheckStatus.CHECKED);
        assertThat(contraindication.getNotices()).hasSize(1);
        assertThat(contraindication.getNotices().get(0).getDrugCodeA()).isEqualTo("200000001");
        assertThat(contraindication.getNotices().get(0).getDrugCodeB()).isEqualTo("200000002");
        assertThat(contraindication.getNotices().get(0).getReason()).isEqualTo("함께 쓰면 안 됩니다");
        assertThat(contraindication.getUnverifiedDrugCodes()).isEmpty();
    }

    @Test
    @DisplayName("쌍이 없으면 확인함 상태와 빈 목록을 돌려준다")
    void returnsEmptyWhenNoPair() {
        // given
        doReturn(List.of(
                mapping("200000001", "644000001"), mapping("200000002", "644000002"))).when(mappingRepository).findByItemSeqs(any());
        doReturn(List.of()).when(contraindicationRepository).findPairsAmong(anyCollection());

        // when
        SafetyCheckResult result = safetyService.check(List.of("200000001", "200000002"));

        // then
        assertThat(result.getContraindication().getStatus()).isEqualTo(SafetyCheckStatus.CHECKED);
        assertThat(result.getContraindication().getNotices()).isEmpty();
    }

    @Test
    @DisplayName("연결 표에 없는 약은 통과로 보지 않고 확인 불가 목록에 넣는다")
    void unmappedDrugIsListedAsUnverified() {
        // given
        doReturn(List.of(
                mapping("200000001", "644000001"), mapping("200000002", "644000002"))).when(mappingRepository).findByItemSeqs(any());
        doReturn(List.of()).when(contraindicationRepository).findPairsAmong(anyCollection());

        // when
        SafetyCheckResult result = safetyService.check(List.of("200000001", "200000002", "200000003"));

        // then
        assertThat(result.getContraindication().getUnverifiedDrugCodes()).containsExactly("200000003");
    }

    @Test
    @DisplayName("모든 약이 연결 표에 없으면 병용금기 조회 없이 전부 확인 불가로 표시한다")
    void allUnmappedAreUnverified() {
        // given
        doReturn(List.of()).when(mappingRepository).findByItemSeqs(any());

        // when
        SafetyCheckResult result = safetyService.check(List.of("200000001", "200000002"));

        // then
        assertThat(result.getContraindication().getStatus()).isEqualTo(SafetyCheckStatus.CHECKED);
        assertThat(result.getContraindication().getNotices()).isEmpty();
        assertThat(result.getContraindication().getUnverifiedDrugCodes()).containsExactly("200000001", "200000002");
        verify(contraindicationRepository, never()).findPairsAmong(anyCollection());
    }

    @Test
    @DisplayName("같은 쌍이 A와 B 순서를 바꿔 두 번 들어 있어도 안내는 한 번만 나온다")
    void duplicatePairsAreMerged() {
        // given
        doReturn(List.of(
                mapping("200000001", "644000001"), mapping("200000002", "644000002"))).when(mappingRepository).findByItemSeqs(any());
        doReturn(List.of(
                pair("644000001", "644000002", "함께 쓰면 안 됩니다"),
                pair("644000002", "644000001", "함께 쓰면 안 됩니다"))).when(contraindicationRepository).findPairsAmong(anyCollection());

        // when
        SafetyCheckResult result = safetyService.check(List.of("200000001", "200000002"));

        // then
        assertThat(result.getContraindication().getNotices()).hasSize(1);
    }

    @Test
    @DisplayName("한 약에 제품코드가 여러 개여도 어느 제품코드로든 쌍을 찾는다")
    void matchesThroughAnyProductCode() {
        // given
        doReturn(List.of(
                mapping("200000001", "644000001"), mapping("200000001", "644000011"),
                mapping("200000002", "644000002"))).when(mappingRepository).findByItemSeqs(any());
        doReturn(List.of(
                pair("644000011", "644000002", "함께 쓰면 안 됩니다"))).when(contraindicationRepository).findPairsAmong(anyCollection());

        // when
        SafetyCheckResult result = safetyService.check(List.of("200000001", "200000002"));

        // then
        assertThat(result.getContraindication().getNotices()).hasSize(1);
        assertThat(result.getContraindication().getNotices().get(0).getDrugCodeA()).isEqualTo("200000001");
    }

    @Test
    @DisplayName("같은 약이 한 처방에 두 번 들어 있어도 자기 자신과의 쌍은 안내하지 않는다")
    void sameDrugTwiceIsNotAPair() {
        // given
        doReturn(List.of(
                mapping("200000001", "644000001"), mapping("200000001", "644000011"))).when(mappingRepository).findByItemSeqs(any());
        doReturn(List.of(
                pair("644000001", "644000011", "자기 자신"))).when(contraindicationRepository).findPairsAmong(anyCollection());

        // when
        SafetyCheckResult result = safetyService.check(List.of("200000001", "200000001", "200000009"));

        // then
        assertThat(result.getContraindication().getNotices()).isEmpty();
    }

    @Test
    @DisplayName("병용금기 조회가 실패하면 확인 불가이고 허가문서 안내 결과는 영향받지 않는다")
    void contraindicationFailureDoesNotAffectNotices() {
        // given
        List<String> codes = List.of("200000001", "200000002");
        when(drugInfoService.checkDrugInteractions(codes)).thenReturn(List.of("병용 시 주의가 필요합니다."));
        when(mappingRepository.findByItemSeqs(any())).thenThrow(new IllegalStateException("조회 실패"));

        // when
        SafetyCheckResult result = safetyService.check(codes);

        // then
        assertThat(result.getStatus()).isEqualTo(SafetyCheckStatus.CHECKED);
        assertThat(result.getNotices()).containsExactly("병용 시 주의가 필요합니다.");
        assertThat(result.getContraindication().getStatus()).isEqualTo(SafetyCheckStatus.UNAVAILABLE);
        assertThat(result.getContraindication().getUnverifiedDrugCodes()).containsExactly("200000001", "200000002");
    }

    @Test
    @DisplayName("외부 API가 실패해도 병용금기 확인은 따로 이어진다")
    void externalApiFailureDoesNotBlockContraindication() {
        // given
        List<String> codes = List.of("200000001", "200000002");
        when(drugInfoService.checkDrugInteractions(codes)).thenThrow(new IllegalStateException("시간 초과"));
        doReturn(List.of(
                mapping("200000001", "644000001"), mapping("200000002", "644000002"))).when(mappingRepository).findByItemSeqs(any());
        doReturn(List.of(
                pair("644000001", "644000002", "함께 쓰면 안 됩니다"))).when(contraindicationRepository).findPairsAmong(anyCollection());

        // when
        SafetyCheckResult result = safetyService.check(codes);

        // then
        assertThat(result.getStatus()).isEqualTo(SafetyCheckStatus.UNAVAILABLE);
        assertThat(result.getContraindication().getStatus()).isEqualTo(SafetyCheckStatus.CHECKED);
        assertThat(result.getContraindication().getNotices()).hasSize(1);
    }

    @Test
    @DisplayName("약이 한 개뿐이면 병용금기 조회 없이 건너뜀 상태를 돌려준다")
    void skipsWhenSingleDrug() {
        // given
        List<String> codes = List.of("200000001");

        // when
        SafetyCheckResult result = safetyService.check(codes);

        // then
        assertThat(result.getContraindication().getStatus()).isEqualTo(SafetyCheckStatus.SKIPPED);
        verify(mappingRepository, never()).findByItemSeqs(any(Collection.class));
    }

    @Test
    @DisplayName("병용금기 확인 설정이 꺼져 있으면 건너뜀 상태를 돌려준다")
    void skipsWhenDurCheckDisabled() {
        // given
        ReflectionTestUtils.setField(safetyService, "durCheckEnabled", false);

        // when
        SafetyCheckResult result = safetyService.check(List.of("200000001", "200000002"));

        // then
        assertThat(result.getContraindication().getStatus()).isEqualTo(SafetyCheckStatus.SKIPPED);
        verify(mappingRepository, never()).findByItemSeqs(any(Collection.class));
    }
}
