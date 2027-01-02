package com.sleekydz86.emrclinical;

import com.sleekydz86.emrclinical.prescription.api.exception.DrugInfoApiException;
import com.sleekydz86.emrclinical.prescription.controller.PrescriptionController;
import com.sleekydz86.emrclinical.prescription.dur.repository.DrugCodeMappingRepository;
import com.sleekydz86.emrclinical.prescription.dur.repository.DurContraindicationRepository;
import com.sleekydz86.emrclinical.prescription.entity.PrescriptionEntity;
import com.sleekydz86.emrclinical.prescription.service.DrugInfoService;
import com.sleekydz86.emrclinical.prescription.service.PrescriptionSafetyService;
import com.sleekydz86.emrclinical.prescription.service.PrescriptionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PrescriptionSafetyHttpTest {

    private static final String ITEM = "{\"drugCode\":\"%s\",\"drugName\":\"약품\",\"dosage\":\"식후\","
            + "\"dose\":\"1정\",\"frequency\":3,\"days\":5,\"totalQuantity\":15,\"unit\":\"정\"}";

    private PrescriptionService prescriptionService;
    private DrugInfoService drugInfoService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        prescriptionService = mock(PrescriptionService.class);
        drugInfoService = mock(DrugInfoService.class);
        PrescriptionSafetyService safetyService = new PrescriptionSafetyService(drugInfoService,
                mock(DrugCodeMappingRepository.class), mock(DurContraindicationRepository.class));
        ReflectionTestUtils.setField(safetyService, "drugValidationEnabled", true);
        ReflectionTestUtils.setField(safetyService, "durCheckEnabled", true);

        PrescriptionEntity prescription = mock(PrescriptionEntity.class, RETURNS_DEEP_STUBS);
        when(prescription.getPrescriptionItems()).thenReturn(List.of());
        when(prescriptionService.registerPrescription(any())).thenReturn(prescription);
        when(prescriptionService.registerWithChecks(any())).thenReturn(new PrescriptionService.Registered(prescription,
                com.sleekydz86.emrclinical.prescription.dto.AdministrativeActionCheckResult.skipped()));
        when(prescriptionService.updatePrescription(anyLong(), any())).thenReturn(prescription);

        mockMvc = MockMvcBuilders.standaloneSetup(
                new PrescriptionController(prescriptionService, null, null, safetyService)).build();
    }

    private String registerBody(String firstCode, String secondCode) {
        return "{\"treatmentId\":1,\"patientNo\":1,\"prescriptionDocId\":1,\"prescriptionType\":\"OUTPATIENT\","
                + "\"prescriptionItems\":[" + ITEM.formatted(firstCode) + "," + ITEM.formatted(secondCode) + "]}";
    }

    @Test
    @DisplayName("등록 응답에 안내문이 담기고 처방은 정상 등록된다")
    void registerReturnsNotices() throws Exception {
        // given
        when(drugInfoService.checkDrugInteractions(List.of("200000001", "200000002")))
                .thenReturn(List.of("병용 시 주의가 필요합니다."));

        // when
        var result = mockMvc.perform(post("/api/prescription/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(registerBody("200000001", "200000002")));

        // then
        result.andExpect(status().isCreated())
                .andExpect(jsonPath("$.safetyCheck.status").value("CHECKED"))
                .andExpect(jsonPath("$.safetyCheck.notices[0]").value("병용 시 주의가 필요합니다."));
    }

    @Test
    @DisplayName("외부 API가 실패해도 등록은 성공하고 응답에 확인 불가가 표시된다")
    void registerSucceedsWhenExternalApiFails() throws Exception {
        // given
        when(drugInfoService.checkDrugInteractions(List.of("200000001", "200000002")))
                .thenThrow(new DrugInfoApiException("의약품 정보 조회 실패"));

        // when
        var result = mockMvc.perform(post("/api/prescription/register")
                .contentType(MediaType.APPLICATION_JSON)
                .content(registerBody("200000001", "200000002")));

        // then
        result.andExpect(status().isCreated())
                .andExpect(jsonPath("$.safetyCheck.status").value("UNAVAILABLE"))
                .andExpect(jsonPath("$.safetyCheck.notices").isEmpty());
    }

    @Test
    @DisplayName("수정 응답에도 안전 확인 결과가 담긴다")
    void updateReturnsSafetyCheck() throws Exception {
        // given
        when(drugInfoService.checkDrugInteractions(List.of("200000001", "200000002")))
                .thenReturn(List.of());
        String body = "{\"prescriptionItems\":[" + ITEM.formatted("200000001") + "," + ITEM.formatted("200000002") + "]}";

        // when
        var result = mockMvc.perform(put("/api/prescription/1")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body));

        // then
        result.andExpect(status().isOk())
                .andExpect(jsonPath("$.safetyCheck.status").value("CHECKED"));
    }
}
