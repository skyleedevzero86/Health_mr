package com.sleekydz86.support.doctorboard;

import com.sleekydz86.core.tenant.TenantContext;
import com.sleekydz86.domain.patient.entity.PatientEntity;
import com.sleekydz86.emrclinical.checkin.service.VisitSummaryService;
import com.sleekydz86.emrclinical.treatment.entity.TreatmentEntity;
import com.sleekydz86.emrclinical.treatment.repository.TreatmentRepository;
import com.sleekydz86.support.attendance.service.StaffStatusService;
import com.sleekydz86.support.doctorboard.dto.DoctorBoardResponse;
import com.sleekydz86.support.doctorboard.service.DoctorBoardService;
import com.sleekydz86.support.examination.entity.ExaminationEntity;
import com.sleekydz86.support.examination.entity.ExaminationJournalEntity;
import com.sleekydz86.support.examination.entity.ExaminationResultEntity;
import com.sleekydz86.support.examination.entity.ExaminationScheduleEntity;
import com.sleekydz86.support.examination.journal.repository.ExaminationResultRepository;
import com.sleekydz86.support.examination.journal.repository.ExaminationScheduleRepository;
import com.sleekydz86.support.examination.repository.ExaminationJournalRepository;
import com.sleekydz86.support.examination.repository.ExaminationRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DoctorBoardServiceTest {

    private final LocalDate today = LocalDate.now();
    private ExaminationRepository examinationRepository;
    private ExaminationScheduleRepository scheduleRepository;
    private ExaminationJournalRepository journalRepository;
    private ExaminationResultRepository resultRepository;
    private DoctorBoardService service;

    @BeforeEach
    void setUp() {
        examinationRepository = mock(ExaminationRepository.class);
        scheduleRepository = mock(ExaminationScheduleRepository.class);
        journalRepository = mock(ExaminationJournalRepository.class);
        resultRepository = mock(ExaminationResultRepository.class);
        service = new DoctorBoardService(mock(StaffStatusService.class), mock(VisitSummaryService.class),
                mock(TreatmentRepository.class), resultRepository, examinationRepository, scheduleRepository,
                journalRepository);
        TenantContext.clear();
        TenantContext.setTenantIds(List.of("T001"));
        TenantContext.setTenantId("T001");
    }

    @AfterEach
    void tearDown() {
        TenantContext.clear();
    }

    @Test
    @DisplayName("일지와 결과가 없으면 검사 대기이고 일지만 있으면 결과 대기이며 결과가 있으면 어디에도 넣지 않는다")
    void splitsTodaySchedulesByJournalAndResult() {
        // given
        ExaminationEntity ct = item(1L, "CT", "영상의학과 1실");
        ExaminationEntity mri = item(2L, "MRI", "영상의학과 2실");
        ExaminationScheduleEntity waiting = schedule(101L, 11L, ct, "강서윤");
        ExaminationScheduleEntity performed = schedule(102L, 12L, ct, "문지오");
        ExaminationScheduleEntity finished = schedule(103L, 13L, mri, "송하아");
        ExaminationJournalEntity performedJournal = journal(12L, ct, today.atTime(9, 0));
        ExaminationResultEntity finishedResult = result(13L, mri, today);
        when(examinationRepository.findAllByInttCd("T001")).thenReturn(List.of(mri, ct));
        when(scheduleRepository.findForBoard("T001", today)).thenReturn(List.of(waiting, performed, finished));
        when(journalRepository.findForBoard(eq("T001"), anyCollection())).thenReturn(List.of(performedJournal));
        when(resultRepository.findForBoard(eq("T001"), anyCollection())).thenReturn(List.of(finishedResult));

        // when
        List<DoctorBoardResponse.Exam> exams = service.getBoard(1L).exams();

        // then
        assertEquals(List.of("CT", "MRI"), exams.stream().map(DoctorBoardResponse.Exam::examinationType).toList());
        assertEquals(List.of("강*윤"), exams.get(0).waiting().stream().map(DoctorBoardResponse.ExamPatient::displayName).toList());
        assertEquals(List.of("문*오"), exams.get(0).resultWaiting().stream().map(DoctorBoardResponse.ExamPatient::displayName).toList());
        assertEquals(List.of("영상의학과 1실"), exams.get(0).locations());
        assertEquals(List.of(), exams.get(1).waiting());
        assertEquals(List.of(), exams.get(1).resultWaiting());
    }

    @Test
    @DisplayName("지난 날짜의 일지와 결과는 오늘 예정의 검사 대기를 없애지 않는다")
    void olderJournalAndResultDoNotCloseTodaySchedule() {
        // given
        ExaminationEntity ct = item(1L, "CT", "영상의학과 1실");
        ExaminationScheduleEntity again = schedule(104L, 14L, ct, "강서윤");
        ExaminationJournalEntity oldJournal = journal(14L, ct, today.minusDays(1).atTime(9, 0));
        ExaminationResultEntity oldResult = result(14L, ct, today.minusDays(1));
        when(examinationRepository.findAllByInttCd("T001")).thenReturn(List.of(ct));
        when(scheduleRepository.findForBoard("T001", today)).thenReturn(List.of(again));
        when(journalRepository.findForBoard(eq("T001"), anyCollection())).thenReturn(List.of(oldJournal));
        when(resultRepository.findForBoard(eq("T001"), anyCollection())).thenReturn(List.of(oldResult));

        // when
        DoctorBoardResponse.Exam exam = service.getBoard(1L).exams().get(0);

        // then
        assertEquals(1, exam.waiting().size());
        assertEquals(List.of(), exam.resultWaiting());
    }

    @Test
    @DisplayName("날짜가 비어 있는 결과는 등록한 날로 판단해 지난 것은 대기를 없애지 않고 오늘 것은 없앤다")
    void resultWithoutDateIsJudgedByRegisteredDay() {
        // given
        ExaminationEntity ct = item(1L, "CT", "영상의학과 1실");
        ExaminationScheduleEntity oldOne = schedule(105L, 15L, ct, "강서윤");
        ExaminationScheduleEntity newOne = schedule(106L, 16L, ct, "문지오");
        ExaminationResultEntity registeredYesterday = result(15L, ct, null);
        ExaminationResultEntity registeredToday = result(16L, ct, null);
        when(registeredYesterday.getCreatedDate()).thenReturn(today.minusDays(1).atTime(9, 0));
        when(registeredToday.getCreatedDate()).thenReturn(today.atTime(9, 0));
        when(examinationRepository.findAllByInttCd("T001")).thenReturn(List.of(ct));
        when(scheduleRepository.findForBoard("T001", today)).thenReturn(List.of(oldOne, newOne));
        when(resultRepository.findForBoard(eq("T001"), anyCollection()))
                .thenReturn(List.of(registeredYesterday, registeredToday));

        // when
        DoctorBoardResponse.Exam exam = service.getBoard(1L).exams().get(0);

        // then
        assertEquals(List.of("강*윤"), exam.waiting().stream().map(DoctorBoardResponse.ExamPatient::displayName).toList());
    }

    @Test
    @DisplayName("검사 조회는 현재 기관 코드로만 하고 예정이 없는 검사 종류도 칸을 만든다")
    void queriesByCurrentInstitutionAndKeepsTypesWithoutSchedule() {
        // given
        ExaminationEntity mri = item(2L, "MRI", "영상의학과 2실");
        when(examinationRepository.findAllByInttCd(any())).thenReturn(List.of(mri));

        // when
        List<DoctorBoardResponse.Exam> exams = service.getBoard(1L).exams();

        // then
        assertEquals(1, exams.size());
        assertEquals(List.of(), exams.get(0).waiting());
        verify(examinationRepository).findAllByInttCd("T001");
        verify(scheduleRepository).findForBoard("T001", today);
    }

    private ExaminationEntity item(Long id, String type, String location) {
        ExaminationEntity item = mock(ExaminationEntity.class);
        when(item.getExaminationId()).thenReturn(id);
        when(item.getExaminationType()).thenReturn(type);
        when(item.getExaminationLocation()).thenReturn(location);
        return item;
    }

    private TreatmentEntity treatment(Long id) {
        TreatmentEntity treatment = mock(TreatmentEntity.class);
        when(treatment.getTreatmentId()).thenReturn(id);
        return treatment;
    }

    private ExaminationScheduleEntity schedule(Long id, Long treatmentId, ExaminationEntity item, String patientName) {
        TreatmentEntity treatment = treatment(treatmentId);
        PatientEntity patient = mock(PatientEntity.class);
        when(patient.getPatientName()).thenReturn(patientName);
        ExaminationScheduleEntity schedule = mock(ExaminationScheduleEntity.class);
        when(schedule.getExaminationScheduleId()).thenReturn(id);
        when(schedule.getTreatmentEntity()).thenReturn(treatment);
        when(schedule.getExaminationEntity()).thenReturn(item);
        when(schedule.getPatientEntity()).thenReturn(patient);
        return schedule;
    }

    private ExaminationJournalEntity journal(Long treatmentId, ExaminationEntity item, LocalDateTime performedAt) {
        TreatmentEntity treatment = treatment(treatmentId);
        ExaminationJournalEntity journal = mock(ExaminationJournalEntity.class);
        when(journal.getTreatmentEntity()).thenReturn(treatment);
        when(journal.getExaminationEntity()).thenReturn(item);
        when(journal.getExaminationTime()).thenReturn(performedAt);
        return journal;
    }

    private ExaminationResultEntity result(Long treatmentId, ExaminationEntity item, LocalDate performedOn) {
        TreatmentEntity treatment = treatment(treatmentId);
        ExaminationResultEntity result = mock(ExaminationResultEntity.class);
        when(result.getTreatmentEntity()).thenReturn(treatment);
        when(result.getExaminationEntity()).thenReturn(item);
        when(result.getExaminationDate()).thenReturn(performedOn);
        return result;
    }
}
