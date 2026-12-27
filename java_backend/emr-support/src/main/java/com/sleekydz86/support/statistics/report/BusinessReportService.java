package com.sleekydz86.support.statistics.report;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.file.document.DocumentCell;
import com.sleekydz86.core.file.document.DocumentChart;
import com.sleekydz86.core.file.document.DocumentColumn;
import com.sleekydz86.core.file.document.DocumentFormat;
import com.sleekydz86.core.file.document.DocumentPart;
import com.sleekydz86.core.file.document.DocumentReport;
import com.sleekydz86.core.file.document.DocumentTable;
import com.sleekydz86.emrclinical.treatment.statistics.visit.DoctorVisits;
import com.sleekydz86.emrclinical.treatment.statistics.visit.StatisticsRange;
import com.sleekydz86.emrclinical.treatment.statistics.visit.StatisticsUnit;
import com.sleekydz86.emrclinical.treatment.statistics.visit.VisitCount;
import com.sleekydz86.emrclinical.treatment.statistics.visit.VisitReport;
import com.sleekydz86.emrclinical.treatment.statistics.visit.VisitStatisticsResponse;
import com.sleekydz86.emrclinical.treatment.statistics.visit.VisitStatisticsService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
public class BusinessReportService {

    private static final String AUDIT_TYPE = "BusinessReport";
    private static final int CHART_BARS = 8;
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy년 MM월 dd일", Locale.KOREAN);
    private static final DateTimeFormatter DAY_OF_WEEK = DateTimeFormatter.ofPattern("yyyy년 MM월 dd일 EEEE", Locale.KOREAN);

    private final VisitStatisticsService visitStatisticsService;
    private final DoctorWorkRepository workRepository;
    private final AuditService auditService;

    public BusinessReportResponse report(StatisticsUnit unit, LocalDate startDate, LocalDate endDate) {
        return response(visitStatisticsService.statistics(unit, startDate, endDate, null), null);
    }

    public BusinessReportResponse reportWithDoctors(Long userId, StatisticsUnit unit, LocalDate startDate, LocalDate endDate) {
        BusinessReportResponse report = withDoctors(unit, startDate, endDate);
        auditService.logRead(userId, AUDIT_TYPE, "doctors:" + unit + ":" + startDate + "~" + endDate, null);
        return report;
    }

    public DocumentReport document(Long userId, StatisticsUnit unit, LocalDate startDate, LocalDate endDate, boolean doctors,
                                   DocumentFormat format) {
        BusinessReportResponse report = doctors ? withDoctors(unit, startDate, endDate) : report(unit, startDate, endDate);
        auditService.logRead(userId, AUDIT_TYPE, "export:" + format.extension() + (doctors ? ":doctors:" : ":") + unit + ":"
                + startDate + "~" + endDate, null);
        List<DocumentPart> parts = new ArrayList<>(List.of(departments(report), chart(report)));
        if (doctors) {
            parts.add(doctors(report));
        }
        String period = startDate.equals(endDate) ? DAY_OF_WEEK.format(startDate) : DAY.format(startDate) + " ~ " + DAY.format(endDate);
        return new DocumentReport(unit.label() + " 병원 업무 보고", "( " + period + " )", true, true, parts);
    }

    private BusinessReportResponse withDoctors(StatisticsUnit unit, LocalDate startDate, LocalDate endDate) {
        VisitReport report = visitStatisticsService.report(unit, startDate, endDate);
        Map<Long, DoctorVisits> visits = report.doctors().stream()
                .collect(Collectors.toMap(DoctorVisits::doctorId, Function.identity()));
        Map<Long, DoctorWork> works = workRepository.find(StatisticsRange.of(unit, startDate, endDate, LocalDate.now())).stream()
                .collect(Collectors.toMap(DoctorWork::doctorId, Function.identity()));
        List<BusinessReportResponse.Doctor> doctors = Stream.concat(visits.keySet().stream(), works.keySet().stream()).distinct()
                .map(doctorId -> doctor(unit, visits.get(doctorId), works.get(doctorId)))
                .sorted(Comparator.comparingLong(BusinessReportResponse.Doctor::completed).reversed()
                        .thenComparing(BusinessReportResponse.Doctor::name))
                .toList();
        return response(report.statistics(), doctors);
    }

    private static BusinessReportResponse response(VisitStatisticsResponse visits, List<BusinessReportResponse.Doctor> doctors) {
        return new BusinessReportResponse(visits.unit(), visits.startDate(), visits.endDate(), visits.total(), visits.departments(),
                doctors, visits.outsideHours(), visits.reflection());
    }

    private static BusinessReportResponse.Doctor doctor(StatisticsUnit unit, DoctorVisits visits, DoctorWork work) {
        return new BusinessReportResponse.Doctor(visits == null ? work.name() : visits.name(), work(unit, work),
                visits == null ? 0 : visits.completed(), visits == null ? 0 : Math.round(visits.treatmentSeconds() / 60.0),
                visits == null ? null : visits.waitMinutes());
    }

    private static String work(StatisticsUnit unit, DoctorWork work) {
        if (work == null) {
            return null;
        }
        return unit == StatisticsUnit.DAILY
                ? CLOCK.format(work.started()) + " ~" + (work.finished() == null ? "" : " " + CLOCK.format(work.finished()))
                : work.days() + "일";
    }

    private static DocumentTable departments(BusinessReportResponse report) {
        return new DocumentTable("1. 진료과별 접수", null, report.reflection().text() + "      [단위: 건]", List.of(
                DocumentColumn.center("진료과", 40),
                DocumentColumn.center("접  수", 28),
                DocumentColumn.center("진료 완료", 28),
                DocumentColumn.center("미완료", 28),
                DocumentColumn.center("취  소", 28),
                DocumentColumn.center("완료율", 28)),
                report.departments().stream().map(row -> cells(DocumentCell.text(row.label()), row)).toList(),
                cells(DocumentCell.TOTAL_LABEL, report.total()),
                report.outsideHours() == 0 ? null : String.format("%02d:00 ~ %02d:00 밖의 접수 %,d건은 넣지 않았습니다.",
                        StatisticsRange.OPEN_HOUR, StatisticsRange.CLOSE_HOUR, report.outsideHours()));
    }

    private static List<DocumentCell> cells(DocumentCell label, VisitCount row) {
        return List.of(label, DocumentCell.number(row.received()), DocumentCell.number(row.completed()),
                DocumentCell.number(row.unfinished()), DocumentCell.number(row.cancelled()), DocumentCell.percent(row.completionRate()));
    }

    private static DocumentTable doctors(BusinessReportResponse report) {
        return new DocumentTable("2. 의사 통계", null, "", List.of(
                DocumentColumn.center("성  명", 40),
                DocumentColumn.center(report.unit() == StatisticsUnit.DAILY ? "근무 시간" : "근무 일수", 34),
                DocumentColumn.center("진료 건수", 26),
                DocumentColumn.center("진료 시간", 28),
                DocumentColumn.center("평균 대기", 26),
                DocumentColumn.center("비  고", 26)),
                report.doctors().stream().map(doctor -> List.of(
                        DocumentCell.text(doctor.name()),
                        DocumentCell.text(doctor.work() == null ? "-" : doctor.work()),
                        DocumentCell.number(doctor.completed()),
                        DocumentCell.text(hours(doctor.treatmentMinutes())),
                        DocumentCell.minutes(doctor.waitMinutes()),
                        DocumentCell.EMPTY)).toList(),
                null, null);
    }

    private static DocumentChart chart(BusinessReportResponse report) {
        List<VisitCount> departments = report.departments();
        List<DocumentChart.Bar> bars = new ArrayList<>(departments.stream().limit(departments.size() > CHART_BARS ? CHART_BARS - 1 : CHART_BARS)
                .map(row -> new DocumentChart.Bar(row.label(), results(List.of(row)))).toList());
        if (bars.size() < departments.size()) {
            bars.add(new DocumentChart.Bar("기타", results(departments.subList(bars.size(), departments.size()))));
        }
        return new DocumentChart("진료과별 처리 결과", bars, "처리 결과 비율", results(List.of(report.total())));
    }

    private static List<DocumentChart.Segment> results(List<VisitCount> rows) {
        return List.of(
                new DocumentChart.Segment("진료 완료", rows.stream().mapToLong(VisitCount::completed).sum(), DocumentChart.COLORS.get(0)),
                new DocumentChart.Segment("미완료", rows.stream().mapToLong(VisitCount::unfinished).sum(), DocumentChart.COLORS.get(1)),
                new DocumentChart.Segment("취소", rows.stream().mapToLong(VisitCount::cancelled).sum(), DocumentChart.COLORS.get(2)));
    }

    private static String hours(long minutes) {
        return minutes < 60 ? minutes + "분" : String.format(Locale.KOREA, "%,d시간 %d분", minutes / 60, minutes % 60);
    }
}
