package com.sleekydz86.emrclinical.treatment.statistics.visit;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.file.document.DocumentCell;
import com.sleekydz86.core.file.document.DocumentColumn;
import com.sleekydz86.core.file.document.DocumentFormat;
import com.sleekydz86.core.file.document.DocumentTable;
import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsDatabase;
import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsReflection;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

@Service
@RequiredArgsConstructor
public class VisitStatisticsService {

    private static final String AUDIT_TYPE = "VisitStatistics";
    private static final String TOTAL = "합계";

    private final VisitStatisticsRepository repository;
    private final StatisticsDatabase database;
    private final AuditService auditService;

    public VisitStatisticsResponse statistics(StatisticsUnit unit, LocalDate startDate, LocalDate endDate, String department) {
        return byPeriod(read(unit, startDate, endDate, department));
    }

    public VisitReport report(StatisticsUnit unit, LocalDate startDate, LocalDate endDate) {
        Reading reading = read(unit, startDate, endDate, null);
        List<DoctorVisits> doctors = sum(reading.counted().stream().filter(tally -> tally.doctorId() != null).toList(), VisitTally::doctorId)
                .values().stream()
                .map(tally -> new DoctorVisits(tally.doctorId(), tally.doctor(), tally.received(), tally.completed(),
                        tally.treatmentSeconds(), VisitCount.minutes(tally.waitSeconds(), tally.waited())))
                .toList();
        return new VisitReport(byPeriod(reading), doctors);
    }

    public VisitDoctorStatisticsResponse doctors(Long userId, StatisticsUnit unit, LocalDate startDate, LocalDate endDate,
                                                 String department) {
        VisitDoctorStatisticsResponse response = byDoctor(read(unit, startDate, endDate, department));
        auditService.logRead(userId, AUDIT_TYPE, "doctors:" + unit + ":" + startDate + "~" + endDate, null);
        return response;
    }

    public DocumentTable document(Long userId, StatisticsUnit unit, LocalDate startDate, LocalDate endDate, String department,
                                  DocumentFormat format) {
        Reading reading = read(unit, startDate, endDate, department);
        VisitStatisticsResponse response = byPeriod(reading);
        auditService.logRead(userId, AUDIT_TYPE, "export:" + format.extension() + ":" + unit + ":" + startDate + "~" + endDate, null);
        return table(unit.label() + " 진료 통계", reading, List.of(DocumentColumn.center(unit.heading(), 28)),
                response.periods(), row -> List.of(DocumentCell.text(row.label())), response.total());
    }

    public DocumentTable doctorDocument(Long userId, StatisticsUnit unit, LocalDate startDate, LocalDate endDate,
                                        String department, DocumentFormat format) {
        Reading reading = read(unit, startDate, endDate, department);
        VisitDoctorStatisticsResponse response = byDoctor(reading);
        auditService.logRead(userId, AUDIT_TYPE,
                "export:" + format.extension() + ":doctors:" + unit + ":" + startDate + "~" + endDate, null);
        return table("의사별 진료 통계", reading,
                List.of(DocumentColumn.center("의  사", 24), DocumentColumn.center("진료과", 24)),
                response.doctors(), row -> List.of(DocumentCell.text(row.label()), DocumentCell.text(row.department())),
                response.total());
    }

    private Reading read(StatisticsUnit unit, LocalDate startDate, LocalDate endDate, String department) {
        StatisticsRange range = StatisticsRange.of(unit, startDate, endDate, LocalDate.now());
        String chosen = department == null || department.isBlank() ? null : department;
        StatisticsReflection reflection = database.reflection();
        List<VisitTally> all = repository.tallies(range);
        List<VisitTally> selected = all.stream().filter(tally -> chosen == null || chosen.equals(tally.department())).toList();
        Map<Integer, String> buckets = range.buckets();
        List<VisitTally> counted = selected.stream().filter(tally -> buckets.containsKey(tally.bucket())).toList();
        return new Reading(range, chosen, reflection, all, counted, total(selected).received() - total(counted).received());
    }

    private static VisitStatisticsResponse byPeriod(Reading reading) {
        StatisticsRange range = reading.range();
        Map<Integer, VisitTally> byBucket = sum(reading.counted(), VisitTally::bucket);
        List<VisitCount> periods = range.buckets().entrySet().stream()
                .map(bucket -> VisitCount.of(bucket.getValue(), null, byBucket.getOrDefault(bucket.getKey(), VisitTally.ZERO)))
                .toList();
        return new VisitStatisticsResponse(range.unit(), range.start(), range.end(), reading.department(),
                reading.all().stream().map(VisitTally::department).distinct().sorted().toList(),
                VisitCount.of(TOTAL, null, total(reading.counted())), periods,
                ranked(sum(reading.counted(), VisitTally::department), tally -> VisitCount.of(tally.department(), null, tally)),
                reading.outsideHours(), reading.reflection());
    }

    private static VisitDoctorStatisticsResponse byDoctor(Reading reading) {
        record Key(Long doctorId, String department) {
        }
        return new VisitDoctorStatisticsResponse(VisitCount.of(TOTAL, null, total(reading.counted())),
                ranked(sum(reading.counted(), tally -> new Key(tally.doctorId(), tally.department())),
                        tally -> VisitCount.of(tally.doctor(), tally.department(), tally)),
                reading.outsideHours(), reading.reflection());
    }

    private static DocumentTable table(String title, Reading reading, List<DocumentColumn> heads, List<VisitCount> rows,
                                       Function<VisitCount, List<DocumentCell>> labels, VisitCount total) {
        List<DocumentColumn> columns = new ArrayList<>(heads);
        columns.addAll(List.of(
                DocumentColumn.center("접  수", 23),
                DocumentColumn.center("진료 완료", 25).under("처 리  결 과"),
                DocumentColumn.center("미완료", 23).under("처 리  결 과"),
                DocumentColumn.center("취  소", 23).under("처 리  결 과"),
                DocumentColumn.center("완료율", 24),
                DocumentColumn.center("대  기", 26).under("평 균  시 간"),
                DocumentColumn.center("진  료", 26).under("평 균  시 간")));
        List<DocumentCell> totalLabel = new ArrayList<>(List.of(DocumentCell.TOTAL_LABEL));
        while (totalLabel.size() < heads.size()) {
            totalLabel.add(DocumentCell.EMPTY);
        }
        String note = reading.outsideHours() == 0 ? null
                : String.format("%02d:00 ~ %02d:00 밖의 접수 %,d건은 넣지 않았습니다.",
                StatisticsRange.OPEN_HOUR, StatisticsRange.CLOSE_HOUR, reading.outsideHours());
        return new DocumentTable(title,
                "조회 기간: " + reading.range().text() + "      진료과: " + (reading.department() == null ? "전체" : reading.department())
                        + "      " + reading.reflection().text(), "[단위: 건]", columns,
                rows.stream().map(row -> cells(labels.apply(row), row)).toList(), cells(totalLabel, total), note);
    }

    private static List<DocumentCell> cells(List<DocumentCell> labels, VisitCount row) {
        List<DocumentCell> cells = new ArrayList<>(labels);
        cells.add(DocumentCell.number(row.received()));
        cells.add(DocumentCell.number(row.completed()));
        cells.add(DocumentCell.number(row.unfinished()));
        cells.add(DocumentCell.number(row.cancelled()));
        cells.add(DocumentCell.percent(row.completionRate()));
        cells.add(DocumentCell.minutes(row.waitMinutes()));
        cells.add(DocumentCell.minutes(row.treatmentMinutes()));
        return cells;
    }

    private static <K> Map<K, VisitTally> sum(List<VisitTally> tallies, Function<VisitTally, K> key) {
        Map<K, VisitTally> sums = new LinkedHashMap<>();
        tallies.forEach(tally -> sums.merge(key.apply(tally), tally, VisitTally::plus));
        return sums;
    }

    private static VisitTally total(List<VisitTally> tallies) {
        return tallies.stream().reduce(VisitTally.ZERO, VisitTally::plus);
    }

    private static List<VisitCount> ranked(Map<?, VisitTally> tallies, Function<VisitTally, VisitCount> row) {
        return tallies.values().stream().map(row)
                .sorted(Comparator.comparingLong(VisitCount::received).reversed().thenComparing(VisitCount::label))
                .toList();
    }

    private record Reading(StatisticsRange range, String department, StatisticsReflection reflection, List<VisitTally> all,
                           List<VisitTally> counted, long outsideHours) {
    }
}
