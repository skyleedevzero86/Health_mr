package com.sleekydz86.support.examination;

import com.sleekydz86.core.audit.service.AuditService;
import org.junit.jupiter.api.AfterEach;
import java.util.List;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.core.common.exception.handler.GlobalExceptionHandler;
import com.sleekydz86.support.equipment.repository.EquipmentRepository;
import com.sleekydz86.support.examination.controller.ExaminationController;
import com.sleekydz86.support.examination.entity.ExaminationEntity;
import com.sleekydz86.support.examination.repository.ExaminationRepository;
import com.sleekydz86.support.examination.service.ExaminationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ExaminationRegisterValidationTest {

    private ExaminationRepository examinationRepository;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        TenantContext.clear();
        TenantContext.setTenantIds(List.of("T001"));
        TenantContext.setTenantId("T001");
        examinationRepository = mock(ExaminationRepository.class);
        when(examinationRepository.save(any(ExaminationEntity.class))).thenAnswer(call -> call.getArgument(0));
        ExaminationService service = new ExaminationService(examinationRepository, mock(EquipmentRepository.class), mock(AuditService.class));
        mockMvc = MockMvcBuilders.standaloneSetup(new ExaminationController(service))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @AfterEach
    void leaveInstitution() {
        TenantContext.clear();
    }

    private String body(String name, String type, String location, String price) {
        return "{\"examinationName\":" + name + ",\"examinationType\":" + type
                + ",\"examinationLocation\":" + location + ",\"examinationPrice\":" + price + "}";
    }

    @Test
    @DisplayName("올바른 검사 등록은 201 이고 한 건만 저장한다")
    void validRegistrationIsSavedOnce() throws Exception {
        // given
        String json = body("\"혈액\"", "\"검체\"", "\"2층\"", "\"5000\"");

        // when
        // then
        mockMvc.perform(post("/api/examination/register").contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated());
        verify(examinationRepository, times(1)).save(any(ExaminationEntity.class));
    }

    @ParameterizedTest(name = "필수값 누락 또는 빈 값 {0} 은 400 이고 저장하지 않는다")
    @ValueSource(strings = {
            "{\"examinationType\":\"검체\",\"examinationLocation\":\"2층\",\"examinationPrice\":\"5000\"}",
            "{\"examinationName\":\"\",\"examinationType\":\"검체\",\"examinationLocation\":\"2층\",\"examinationPrice\":\"5000\"}",
            "{\"examinationName\":\"  \",\"examinationType\":\"검체\",\"examinationLocation\":\"2층\",\"examinationPrice\":\"5000\"}",
            "{\"examinationName\":\"혈액\",\"examinationLocation\":\"2층\",\"examinationPrice\":\"5000\"}",
            "{\"examinationName\":\"혈액\",\"examinationType\":\"검체\",\"examinationPrice\":\"5000\"}",
            "{\"examinationName\":\"혈액\",\"examinationType\":\"검체\",\"examinationLocation\":\"2층\"}",
            "{\"examinationName\":\"혈액\",\"examinationType\":\"검체\",\"examinationLocation\":\"2층\",\"examinationPrice\":\"\"}"
    })
    void missingRequiredFieldIsRejectedWithoutSaving(String json) throws Exception {
        // given
        String missing = List.of("examinationName", "examinationType", "examinationLocation", "examinationPrice").stream()
                .filter(field -> !json.matches(".*\"" + field + "\":\"[^\"]*[^\" ][^\"]*\".*")).findFirst().orElseThrow();

        // when
        // then
        mockMvc.perform(post("/api/examination/register").contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.details." + missing).isNotEmpty())
                .andExpect(jsonPath("$.details.length()").value(1));
        verify(examinationRepository, never()).save(any(ExaminationEntity.class));
    }

    @ParameterizedTest(name = "숫자가 아닌 가격 {0} 은 400 이고 저장하지 않는다")
    @ValueSource(strings = {"abc", "5,000", "-5", "12.5", "99999999999999999999"})
    void nonNumericPriceIsRejectedWithoutSaving(String price) throws Exception {
        // given
        String json = body("\"혈액\"", "\"검체\"", "\"2층\"", "\"" + price + "\"");

        // when
        // then
        mockMvc.perform(post("/api/examination/register").contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.details.examinationPrice").isNotEmpty())
                .andExpect(jsonPath("$.details.length()").value(1));
        verify(examinationRepository, never()).save(any(ExaminationEntity.class));
    }
}
