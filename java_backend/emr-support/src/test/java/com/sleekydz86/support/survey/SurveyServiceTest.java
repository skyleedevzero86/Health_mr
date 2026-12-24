package com.sleekydz86.support.survey;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.DuplicateException;
import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.core.file.excel.imports.ExcelImportService;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.support.survey.dto.SurveyDtos.AnswerItem;
import com.sleekydz86.support.survey.dto.SurveyDtos.AnswerRequest;
import com.sleekydz86.support.survey.dto.SurveyDtos.ResultResponse;
import com.sleekydz86.support.survey.entity.SurveyEntity;
import com.sleekydz86.support.survey.entity.SurveyQuestionEntity;
import com.sleekydz86.support.survey.entity.SurveyTargetEntity;
import com.sleekydz86.support.survey.repository.SurveyAnswerRepository;
import com.sleekydz86.support.survey.repository.SurveyChoiceRepository;
import com.sleekydz86.support.survey.repository.SurveyLookupRepository;
import com.sleekydz86.support.survey.service.SurveyAccessService;
import com.sleekydz86.support.survey.repository.SurveyQuestionRepository;
import com.sleekydz86.support.survey.repository.SurveyRepository;
import com.sleekydz86.support.survey.repository.SurveyTargetRepository;
import com.sleekydz86.support.survey.service.SurveyService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import org.springframework.data.domain.PageImpl;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SurveyServiceTest {

    private final SurveyRepository surveyRepository = mock(SurveyRepository.class);
    private final SurveyQuestionRepository questionRepository = mock(SurveyQuestionRepository.class);
    private final SurveyChoiceRepository choiceRepository = mock(SurveyChoiceRepository.class);
    private final SurveyTargetRepository targetRepository = mock(SurveyTargetRepository.class);
    private final SurveyAnswerRepository answerRepository = mock(SurveyAnswerRepository.class);
    private final ExcelImportService excelImportService = mock(ExcelImportService.class);
    private final SurveyLookupRepository lookupRepository = mock(SurveyLookupRepository.class);
    private final SurveyAccessService accessService = mock(SurveyAccessService.class);
    private final SurveyService service = new SurveyService(surveyRepository, questionRepository, choiceRepository,
            targetRepository, answerRepository, lookupRepository, accessService, excelImportService,
            mock(AuditService.class));

    @BeforeEach
    void tenant() {
        TenantContext.setTenantId("H001");
        when(accessService.requireManager(any())).thenReturn("H001");
        when(accessService.requireViewer(any())).thenReturn("H001");
    }

    @AfterEach
    void clear() {
        TenantContext.clear();
    }

    private SurveyEntity survey(String type) {
        return survey(type, "OPEN");
    }

    private SurveyEntity survey(String type, String status) {
        SurveyEntity survey = SurveyEntity.builder().inttCd("H001").surveyType(type).title("설문").status(status)
                .startDate(LocalDate.now().minusDays(1)).endDate(LocalDate.now().plusDays(1)).build();
        ReflectionTestUtils.setField(survey, "surveyId", 1L);
        return survey;
    }

    private void target(String type, Long ref, Long assignee) {
        SurveyTargetEntity target = SurveyTargetEntity.builder()
                .surveyId(1L).inttCd("H001").targetRef(ref).assigneeUserId(assignee).status("PENDING").build();
        ReflectionTestUtils.setField(target, "targetId", 5L);
        when(targetRepository.findOwned(5L, "H001")).thenReturn(Optional.of(target));
        when(surveyRepository.lockForAnswer(1L, "H001")).thenReturn(Optional.of(survey(type)));
        SurveyQuestionEntity question = SurveyQuestionEntity.builder()
                .surveyId(1L).inttCd("H001").sortNo(1).questionType("SCALE5").content("만족도").required(true).build();
        ReflectionTestUtils.setField(question, "questionId", 9L);
        when(questionRepository.findBySurvey(1L, "H001")).thenReturn(List.of(question));
    }

    private AnswerRequest scale(int score) {
        return new AnswerRequest(List.of(new AnswerItem(9L, null, score, null)));
    }

    @Test
    @DisplayName("직원 설문은 대상 본인만 응답할 수 있다")
    void staffSurveyIsAnsweredBySelfOnly() {
        // given
        target("STAFF", 7L, null);

        // when then
        assertThatThrownBy(() -> service.answer(8L, 5L, scale(3))).isInstanceOf(ForbiddenException.class);
        verify(targetRepository, never()).finish(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("이미 처리한 대상은 응답을 저장하지 않는다")
    void secondAnswerIsRejected() {
        // given
        target("PATIENT", 100L, 7L);
        when(targetRepository.finish(eq(5L), eq("H001"), eq("ANSWERED"), any(), eq(7L))).thenReturn(0);

        // when then
        assertThatThrownBy(() -> service.answer(7L, 5L, scale(3))).isInstanceOf(DuplicateException.class);
        verify(answerRepository, never()).saveAll(anyList());
    }

    @Test
    @DisplayName("5점 척도 범위를 벗어나면 거부한다")
    void scaleOutOfRangeIsRejected() {
        // given
        target("PATIENT", 100L, 7L);

        // when then
        assertThatThrownBy(() -> service.answer(7L, 5L, scale(6))).isInstanceOf(ValidationException.class);
        verify(targetRepository, never()).finish(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("응답자가 열 명 미만이면 문항 분포를 돌려주지 않는다")
    void resultsAreMaskedBelowTen() {
        // given
        when(surveyRepository.findOwned(1L, "H001")).thenReturn(Optional.of(survey("PATIENT", "CLOSED")));
        when(targetRepository.countByStatus(1L, "H001")).thenReturn(List.<Object[]>of(new Object[]{"ANSWERED", 9L}));

        // when
        ResultResponse result = service.results(7L, 1L);

        // then
        assertThat(result.masked()).isTrue();
        assertThat(result.questions()).isEmpty();
        verify(answerRepository, never()).aggregate(any(), any());
    }

    @Test
    @DisplayName("진행 중인 설문은 결과를 조회할 수 없다")
    void resultsAreRejectedBeforeClose() {
        // given
        when(surveyRepository.findOwned(1L, "H001")).thenReturn(Optional.of(survey("PATIENT")));

        // when then
        assertThatThrownBy(() -> service.results(7L, 1L)).isInstanceOf(BusinessException.class);
        verify(answerRepository, never()).aggregate(any(), any());
    }

    @Test
    @DisplayName("업로드는 천 행을 넘으면 거부한다")
    void uploadOverLimitIsRejected() throws Exception {
        // given
        List<Map<String, Object>> rows = new ArrayList<>();
        for (int i = 1; i <= 1001; i++) {
            rows.add(Map.of("번호", (double) i));
        }
        MockMultipartFile file = new MockMultipartFile("file", "대상.xlsx", null, new byte[]{1});
        when(excelImportService.parseExcel(file)).thenReturn(rows);

        // when then
        assertThatThrownBy(() -> service.upload(7L, 1L, file)).isInstanceOf(ValidationException.class);
        verify(targetRepository, never()).save(any());
    }

    @Test
    @DisplayName("진행 중인 설문은 문항 대상을 뺄 수 없다")
    void targetCannotBeRemovedAfterOpen() {
        // given
        when(surveyRepository.lockOwned(1L, "H001")).thenReturn(Optional.of(survey("PATIENT")));

        // when then
        assertThatThrownBy(() -> service.removeTarget(7L, 1L, 5L)).isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("설문 관리 권한이 없으면 조회와 생성이 거부되고 저장하지 않는다")
    void managementRequiresGrant() {
        // given
        when(accessService.requireManager(7L)).thenThrow(new ForbiddenException("설문 관리 권한이 없습니다."));
        when(accessService.requireViewer(7L)).thenThrow(new ForbiddenException("설문 관리 권한이 없습니다."));

        // when then
        assertThatThrownBy(() -> service.list(7L, null, null, 0, 20)).isInstanceOf(ForbiddenException.class);
        org.mockito.Mockito.doReturn("H001").when(accessService).requireViewer(7L);
        assertThatThrownBy(() -> service.close(7L, 1L)).isInstanceOf(ForbiddenException.class);
        verify(surveyRepository, never()).search(any(), any(), any(), any());
        verify(surveyRepository, never()).lockOwned(any(), any());
    }

    @Test
    @DisplayName("이미 처리한 대상은 응답 화면을 주지 않는다")
    void answerFormIsRefusedForFinishedTarget() {
        // given
        SurveyTargetEntity target = SurveyTargetEntity.builder()
                .surveyId(1L).inttCd("H001").targetRef(7L).status("ANSWERED").build();
        when(targetRepository.findOwned(5L, "H001")).thenReturn(Optional.of(target));
        when(surveyRepository.findOwned(1L, "H001")).thenReturn(Optional.of(survey("STAFF")));

        // when then
        assertThatThrownBy(() -> service.answerForm(7L, 5L)).isInstanceOf(BusinessException.class);
    }

    @Test
    @DisplayName("직원 설문의 대상 목록은 응답 시각을 보여주지 않는다")
    void staffTargetsHideAnsweredAt() {
        // given
        SurveyTargetEntity target = SurveyTargetEntity.builder()
                .surveyId(1L).inttCd("H001").targetRef(7L).status("ANSWERED").answeredAt(LocalDateTime.now()).build();
        when(surveyRepository.findOwned(1L, "H001")).thenReturn(Optional.of(survey("STAFF")));
        when(targetRepository.search(eq(1L), eq("H001"), any(), any())).thenReturn(new PageImpl<>(List.of(target)));
        when(lookupRepository.userNames(anyList())).thenReturn(List.<Object[]>of(new Object[]{7L, "담당직원"}));

        // when
        var page = service.targets(3L, 1L, null, 0, 20);

        // then
        assertThat(page.getContent().get(0).answeredAt()).isNull();
        assertThat(page.getContent().get(0).displayName()).isEqualTo("담당직원");
    }
}
