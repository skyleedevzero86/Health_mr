package com.sleekydz86.support.education;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.domain.permission.EducationPermissionPolicy;
import org.springframework.beans.factory.ObjectProvider;
import com.sleekydz86.core.common.exception.custom.BusinessException;
import com.sleekydz86.core.common.exception.custom.ForbiddenException;
import com.sleekydz86.core.common.exception.custom.NotFoundException;
import com.sleekydz86.core.common.exception.custom.ValidationException;
import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.support.education.dto.EducationDtos.CourseRequest;
import com.sleekydz86.support.education.dto.EducationDtos.SubmitRequest;
import com.sleekydz86.support.education.entity.EducationCourseEntity;
import com.sleekydz86.support.education.entity.EducationRecordEntity;
import com.sleekydz86.support.education.repository.EducationCourseRepository;
import com.sleekydz86.support.education.repository.EducationRecordRepository;
import com.sleekydz86.support.education.service.EducationService;
import com.sleekydz86.support.education.type.EducationStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EducationServiceTest {

    private EducationCourseRepository courseRepository;
    private EducationRecordRepository recordRepository;
    private EducationService service;
    private EducationPermissionPolicy policy;

    @BeforeEach
    void setUp() {
        courseRepository = mock(EducationCourseRepository.class);
        recordRepository = mock(EducationRecordRepository.class);
        policy = mock(EducationPermissionPolicy.class);
        when(policy.canReview(anyLong())).thenReturn(true);
        when(policy.canCreateCourse(anyLong())).thenReturn(true);
        when(policy.canConfirm(anyLong())).thenReturn(true);
        when(policy.canReject(anyLong())).thenReturn(true);
        @SuppressWarnings("unchecked")
        ObjectProvider<EducationPermissionPolicy> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(policy);
        service = new EducationService(courseRepository, recordRepository, provider, mock(AuditService.class),
                mock(com.sleekydz86.domain.institution.service.InstitutionService.class));
        TenantContext.clear();
        TenantContext.setTenantIds(List.of("H001"));
        TenantContext.setTenantId("H001");
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    private EducationCourseEntity course(long id) {
        EducationCourseEntity course = mock(EducationCourseEntity.class);
        when(course.getCourseId()).thenReturn(id);
        return course;
    }

    private EducationRecordEntity record(EducationStatus status) {
        EducationRecordEntity record = mock(EducationRecordEntity.class);
        when(record.getStatus()).thenReturn(status);
        return record;
    }

    @Test
    @DisplayName("첫 제출은 제출 상태로 저장한다")
    void submitFirstTimeSavesAsSubmitted() {
        // given
        var stub1 = course(1);
        when(courseRepository.findByIdAndInstitution(1L, "H001")).thenReturn(Optional.of(stub1));
        when(recordRepository.findByCourseAndUser(1L, 7L, "H001")).thenReturn(Optional.empty());
        when(recordRepository.save(any())).thenAnswer(i -> i.getArgument(0));

        // when
        var response = service.submit(7L, new SubmitRequest(1L, LocalDate.now(), "감염관리"));

        // then
        assertEquals("SUBMITTED", response.status());
    }

    @Test
    @DisplayName("다른 기관의 과정에는 제출할 수 없다")
    void submitToCourseOfOtherInstitutionIsNotFound() {
        // given
        when(courseRepository.findByIdAndInstitution(9L, "H001")).thenReturn(Optional.empty());

        // when
        NotFoundException thrown = assertThrows(NotFoundException.class, () -> service.submit(7L, new SubmitRequest(9L, LocalDate.now(), null)));

        // then
        assertNotNull(thrown);
        verify(recordRepository, never()).save(any());
    }

    @Test
    @DisplayName("미래 이수일과 빈 요청은 거부한다")
    void submitRejectsFutureCompletionDateAndEmptyRequest() {
        // given
        LocalDate tomorrow = LocalDate.now().plusDays(1);

        // when
        ValidationException futureDate = assertThrows(ValidationException.class, () -> service.submit(7L, new SubmitRequest(1L, tomorrow, null)));
        ValidationException missingCourse = assertThrows(ValidationException.class, () -> service.submit(7L, new SubmitRequest(null, LocalDate.now(), null)));
        ValidationException nullRequest = assertThrows(ValidationException.class, () -> service.submit(7L, null));

        // then
        assertNotNull(futureDate);
        assertNotNull(missingCourse);
        assertNotNull(nullRequest);
    }

    @Test
    @DisplayName("제출했거나 확인된 기록은 다시 제출할 수 없다")
    void submitRejectsRecordsAlreadySubmittedOrConfirmed() {
        // given
        var stub2 = course(1);
        when(courseRepository.findByIdAndInstitution(1L, "H001")).thenReturn(Optional.of(stub2));

        // when
        // then
        for (EducationStatus status : List.of(EducationStatus.SUBMITTED, EducationStatus.CONFIRMED)) {
            var stub3 = record(status);
            when(recordRepository.findByCourseAndUser(1L, 7L, "H001")).thenReturn(Optional.of(stub3));
            assertThrows(BusinessException.class, () -> service.submit(7L, new SubmitRequest(1L, LocalDate.now(), null)));
        }
        verify(recordRepository, never()).save(any());
    }

    @Test
    @DisplayName("반려된 기록은 다시 제출하면 제출 상태가 된다")
    void submitRejectedRecordResubmitsIt() {
        // given
        EducationRecordEntity rejected = record(EducationStatus.REJECTED);
        var stub4 = course(1);
        when(courseRepository.findByIdAndInstitution(1L, "H001")).thenReturn(Optional.of(stub4));
        when(recordRepository.findByCourseAndUser(1L, 7L, "H001")).thenReturn(Optional.of(rejected));
        when(recordRepository.save(any())).thenAnswer(i -> i.getArgument(0));
        var stub5 = course(1);
        when(rejected.getCourse()).thenReturn(stub5);

        // when
        service.submit(7L, new SubmitRequest(1L, LocalDate.now(), "보완"));

        // then
        verify(rejected).resubmit(any(), eq("보완"));
    }

    @Test
    @DisplayName("확인은 제출 상태에서만 조건부로 바뀐다")
    void confirmTransitionsOnlyFromSubmittedStatus() {
        // given
        var stub6 = record(EducationStatus.SUBMITTED);
        when(recordRepository.findForUpdate(5L, "H001")).thenReturn(Optional.of(stub6));
        when(recordRepository.transition(eq(5L), eq("H001"), eq(EducationStatus.SUBMITTED), eq(EducationStatus.CONFIRMED),
                eq(1L), any(), any())).thenReturn(1);

        // when
        service.confirm(1L, 5L);

        // then
        verify(recordRepository).transition(eq(5L), eq("H001"), eq(EducationStatus.SUBMITTED), eq(EducationStatus.CONFIRMED),
                eq(1L), any(), any());
    }

    @Test
    @DisplayName("이미 확인된 기록을 다시 확인해도 추가 갱신이 없다")
    void confirmAlreadyConfirmedRecordDoesNotUpdateAgain() {
        // given
        var stub7 = record(EducationStatus.CONFIRMED);
        when(recordRepository.findForUpdate(5L, "H001")).thenReturn(Optional.of(stub7));

        // when
        service.confirm(1L, 5L);

        // then
        verify(recordRepository, never()).transition(anyLong(), anyString(), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("반려된 기록은 확인할 수 없다")
    void confirmRejectedRecordFails() {
        // given
        var stub8 = record(EducationStatus.REJECTED);
        when(recordRepository.findForUpdate(5L, "H001")).thenReturn(Optional.of(stub8));
        when(recordRepository.transition(anyLong(), anyString(), any(), any(), any(), any(), any())).thenReturn(0);

        // when
        BusinessException thrown = assertThrows(BusinessException.class, () -> service.confirm(1L, 5L));

        // then
        assertNotNull(thrown);
    }

    @Test
    @DisplayName("확인한 기록은 반려할 수 없다")
    void rejectConfirmedRecordFails() {
        // given
        var stub9 = record(EducationStatus.CONFIRMED);
        when(recordRepository.findForUpdate(5L, "H001")).thenReturn(Optional.of(stub9));
        when(recordRepository.transition(anyLong(), anyString(), any(), any(), any(), any(), any())).thenReturn(0);

        // when
        BusinessException thrown = assertThrows(BusinessException.class, () -> service.reject(1L, 5L, "사유"));

        // then
        assertNotNull(thrown);
    }

    @Test
    @DisplayName("반려는 사유가 필요하고 길이를 제한한다")
    void rejectRequiresReasonWithinLengthLimit() {
        // given
        String tooLongReason = "가".repeat(501);

        // when
        ValidationException blankReason = assertThrows(ValidationException.class, () -> service.reject(1L, 5L, " "));
        ValidationException longReason = assertThrows(ValidationException.class, () -> service.reject(1L, 5L, tooLongReason));

        // then
        assertNotNull(blankReason);
        assertNotNull(longReason);
        verify(recordRepository, never()).findForUpdate(anyLong(), anyString());
    }

    @Test
    @DisplayName("다른 기관 기록은 확인할 수 없다")
    void confirmRecordOfOtherInstitutionIsNotFound() {
        // given
        when(recordRepository.findForUpdate(5L, "H001")).thenReturn(Optional.empty());

        // when
        NotFoundException thrown = assertThrows(NotFoundException.class, () -> service.confirm(1L, 5L));

        // then
        assertNotNull(thrown);
    }

    @Test
    @DisplayName("현재 기관이 없으면 관리자도 모든 작업이 403이다")
    void allOperationsAreForbiddenWithoutCurrentInstitutionEvenForAdmin() {
        // given
        TenantContext.clear();
        TenantContext.setAdmin(true);

        // when
        ForbiddenException list = assertThrows(ForbiddenException.class, () -> service.listCourses());
        ForbiddenException create = assertThrows(ForbiddenException.class, () -> service.createCourse(1L, new CourseRequest("교육", true, null)));
        ForbiddenException pending = assertThrows(ForbiddenException.class, () -> service.listPending(1L));
        ForbiddenException confirm = assertThrows(ForbiddenException.class, () -> service.confirm(1L, 5L));
        ForbiddenException reject = assertThrows(ForbiddenException.class, () -> service.reject(1L, 5L, "사유"));

        // then
        assertNotNull(list);
        assertNotNull(create);
        assertNotNull(pending);
        assertNotNull(confirm);
        assertNotNull(reject);
    }

    @Test
    @DisplayName("과정 이름은 필수이고 200자 이하다")
    void createCourseRequiresNameWithinLengthLimit() {
        // given
        String tooLongName = "가".repeat(201);

        // when
        ValidationException blankName = assertThrows(ValidationException.class, () -> service.createCourse(1L, new CourseRequest(" ", false, null)));
        ValidationException longName = assertThrows(ValidationException.class, () -> service.createCourse(1L, new CourseRequest(tooLongName, false, null)));

        // then
        assertNotNull(blankName);
        assertNotNull(longName);
        verify(courseRepository, never()).save(any());
    }

    @Test
    @DisplayName("본인이 제출한 기록은 확인도 반려도 할 수 없다")
    void ownSubmittedRecordCannotBeConfirmedNorRejected() {
        // given
        EducationRecordEntity own = record(EducationStatus.SUBMITTED);
        when(own.getUserId()).thenReturn(1L);
        when(recordRepository.findForUpdate(5L, "H001")).thenReturn(Optional.of(own));

        // when
        ForbiddenException confirm = assertThrows(ForbiddenException.class, () -> service.confirm(1L, 5L));
        ForbiddenException reject = assertThrows(ForbiddenException.class, () -> service.reject(1L, 5L, "사유"));

        // then
        assertNotNull(confirm);
        assertNotNull(reject);
        verify(recordRepository, never()).transition(anyLong(), anyString(), any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("부여받지 않은 직원은 등록과 확인과 반려를 각각 할 수 없다")
    void eachActionNeedsItsOwnGrant() {
        // given
        when(policy.canReview(2L)).thenReturn(false);
        when(policy.canCreateCourse(2L)).thenReturn(false);
        when(policy.canConfirm(2L)).thenReturn(false);
        when(policy.canReject(2L)).thenReturn(false);

        // when
        // then
        assertThrows(ForbiddenException.class, () -> service.createCourse(2L, new CourseRequest("교육", true, null)));
        assertThrows(ForbiddenException.class, () -> service.confirm(2L, 5L));
        assertThrows(ForbiddenException.class, () -> service.reject(2L, 5L, "사유"));
        assertThrows(ForbiddenException.class, () -> service.listPending(2L));
        verify(courseRepository, never()).save(any());
        verify(recordRepository, never()).findForUpdate(anyLong(), anyString());
    }
}
