package com.sleekydz86.support.education;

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
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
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

    @BeforeEach
    void setUp() {
        courseRepository = mock(EducationCourseRepository.class);
        recordRepository = mock(EducationRecordRepository.class);
        service = new EducationService(courseRepository, recordRepository);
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
    void 처음_제출하면_제출_상태로_저장한다() {
        when(courseRepository.findByIdAndInstitution(1L, "H001")).thenReturn(Optional.of(course(1)));
        when(recordRepository.findByCourseAndUser(1L, 7L, "H001")).thenReturn(Optional.empty());
        when(recordRepository.save(any())).thenAnswer(i -> i.getArgument(0));

        var response = service.submit(7L, new SubmitRequest(1L, LocalDate.now(), "감염관리"));

        assertEquals("SUBMITTED", response.status());
    }

    @Test
    void 다른_기관의_과정에는_제출할_수_없다() {
        when(courseRepository.findByIdAndInstitution(9L, "H001")).thenReturn(Optional.empty());

        assertThrows(NotFoundException.class, () -> service.submit(7L, new SubmitRequest(9L, LocalDate.now(), null)));
        verify(recordRepository, never()).save(any());
    }

    @Test
    void 미래_이수일과_빈_요청은_거부한다() {
        assertThrows(ValidationException.class, () -> service.submit(7L, new SubmitRequest(1L, LocalDate.now().plusDays(1), null)));
        assertThrows(ValidationException.class, () -> service.submit(7L, new SubmitRequest(null, LocalDate.now(), null)));
        assertThrows(ValidationException.class, () -> service.submit(7L, null));
    }

    @Test
    void 제출했거나_확인된_기록은_다시_제출할_수_없다() {
        when(courseRepository.findByIdAndInstitution(1L, "H001")).thenReturn(Optional.of(course(1)));
        for (EducationStatus status : List.of(EducationStatus.SUBMITTED, EducationStatus.CONFIRMED)) {
            when(recordRepository.findByCourseAndUser(1L, 7L, "H001")).thenReturn(Optional.of(record(status)));
            assertThrows(BusinessException.class, () -> service.submit(7L, new SubmitRequest(1L, LocalDate.now(), null)));
        }
        verify(recordRepository, never()).save(any());
    }

    @Test
    void 반려된_기록은_다시_제출하면_제출_상태가_된다() {
        EducationRecordEntity rejected = record(EducationStatus.REJECTED);
        when(courseRepository.findByIdAndInstitution(1L, "H001")).thenReturn(Optional.of(course(1)));
        when(recordRepository.findByCourseAndUser(1L, 7L, "H001")).thenReturn(Optional.of(rejected));
        when(recordRepository.save(any())).thenAnswer(i -> i.getArgument(0));
        when(rejected.getCourse()).thenReturn(course(1));

        service.submit(7L, new SubmitRequest(1L, LocalDate.now(), "보완"));

        verify(rejected).resubmit(any(), eq("보완"));
    }

    @Test
    void 확인은_제출_상태에서만_조건부로_바뀐다() {
        when(recordRepository.findForUpdate(5L, "H001")).thenReturn(Optional.of(record(EducationStatus.SUBMITTED)));
        when(recordRepository.transition(eq(5L), eq("H001"), eq(EducationStatus.SUBMITTED), eq(EducationStatus.CONFIRMED),
                eq(1L), any(), any())).thenReturn(1);

        service.confirm(1L, 5L);

        verify(recordRepository).transition(eq(5L), eq("H001"), eq(EducationStatus.SUBMITTED), eq(EducationStatus.CONFIRMED),
                eq(1L), any(), any());
    }

    @Test
    void 이미_확인된_기록을_다시_확인해도_추가_갱신이_없다() {
        when(recordRepository.findForUpdate(5L, "H001")).thenReturn(Optional.of(record(EducationStatus.CONFIRMED)));

        service.confirm(1L, 5L);

        verify(recordRepository, never()).transition(anyLong(), anyString(), any(), any(), any(), any(), any());
    }

    @Test
    void 반려된_기록은_확인할_수_없다() {
        when(recordRepository.findForUpdate(5L, "H001")).thenReturn(Optional.of(record(EducationStatus.REJECTED)));
        when(recordRepository.transition(anyLong(), anyString(), any(), any(), any(), any(), any())).thenReturn(0);

        assertThrows(BusinessException.class, () -> service.confirm(1L, 5L));
    }

    @Test
    void 확인한_기록은_반려할_수_없다() {
        when(recordRepository.findForUpdate(5L, "H001")).thenReturn(Optional.of(record(EducationStatus.CONFIRMED)));
        when(recordRepository.transition(anyLong(), anyString(), any(), any(), any(), any(), any())).thenReturn(0);

        assertThrows(BusinessException.class, () -> service.reject(1L, 5L, "사유"));
    }

    @Test
    void 반려는_사유가_필요하고_길이를_제한한다() {
        assertThrows(ValidationException.class, () -> service.reject(1L, 5L, " "));
        assertThrows(ValidationException.class, () -> service.reject(1L, 5L, "가".repeat(501)));
        verify(recordRepository, never()).findForUpdate(anyLong(), anyString());
    }

    @Test
    void 다른_기관_기록은_확인할_수_없다() {
        when(recordRepository.findForUpdate(5L, "H001")).thenReturn(Optional.empty());

        assertThrows(NotFoundException.class, () -> service.confirm(1L, 5L));
    }

    @Test
    void 현재_기관이_없으면_관리자도_모든_작업이_403이다() {
        TenantContext.clear();
        TenantContext.setAdmin(true);

        assertThrows(ForbiddenException.class, () -> service.listCourses());
        assertThrows(ForbiddenException.class, () -> service.createCourse(new CourseRequest("교육", true, null)));
        assertThrows(ForbiddenException.class, () -> service.listPending());
        assertThrows(ForbiddenException.class, () -> service.confirm(1L, 5L));
        assertThrows(ForbiddenException.class, () -> service.reject(1L, 5L, "사유"));
    }

    @Test
    void 과정_이름은_필수이고_200자_이하다() {
        assertThrows(ValidationException.class, () -> service.createCourse(new CourseRequest(" ", false, null)));
        assertThrows(ValidationException.class, () -> service.createCourse(new CourseRequest("가".repeat(201), false, null)));
        verify(courseRepository, never()).save(any());
    }

    @Test
    void 본인이_제출한_기록은_확인도_반려도_할_수_없다() {
        EducationRecordEntity own = record(EducationStatus.SUBMITTED);
        when(own.getUserId()).thenReturn(1L);
        when(recordRepository.findForUpdate(5L, "H001")).thenReturn(Optional.of(own));

        assertThrows(ForbiddenException.class, () -> service.confirm(1L, 5L));
        assertThrows(ForbiddenException.class, () -> service.reject(1L, 5L, "사유"));
        verify(recordRepository, never()).transition(anyLong(), anyString(), any(), any(), any(), any(), any());
    }
}
