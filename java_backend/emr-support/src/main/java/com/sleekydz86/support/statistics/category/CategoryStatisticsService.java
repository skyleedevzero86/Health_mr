package com.sleekydz86.support.statistics.category;

import com.sleekydz86.core.audit.service.AuditService;
import com.sleekydz86.core.file.document.DocumentCell;
import com.sleekydz86.core.file.document.DocumentChart;
import com.sleekydz86.core.file.document.DocumentColumn;
import com.sleekydz86.core.file.document.DocumentFormat;
import com.sleekydz86.core.file.document.DocumentReport;
import com.sleekydz86.core.file.document.DocumentTable;
import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsDatabase;
import com.sleekydz86.emrclinical.treatment.statistics.clickhouse.StatisticsReflection;
import com.sleekydz86.emrclinical.treatment.statistics.visit.StatisticsRange;
import com.sleekydz86.emrclinical.treatment.statistics.visit.StatisticsUnit;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
public class CategoryStatisticsService {

    static final int MAX_TYPES = 10;
    private static final int MAX_SHARES = 6;
    private static final String OTHER = "기타";
    private static final String AUDIT_TYPE = "CategoryStatistics";

    private final CategoryStatisticsRepository repository;
    private final StatisticsDatabase database;
    private final AuditService auditService;

    public CategoryStatisticsResponse statistics(StatisticsCategory category, StatisticsUnit unit, LocalDate startDate, LocalDate endDate) {
        StatisticsRange range = StatisticsRange.of(unit, startDate, endDate, LocalDate.now());
        Map<Integer, String> buckets = range.buckets();
        StatisticsReflection reflection = database.reflection();
        List<CategoryTally> all = repository.tallies(category, range);
        List<CategoryTally> counted = all.stream().filter(tally -> buckets.containsKey(tally.bucket())).toList();
        Map<String, Long> totals = counted.stream()
                .collect(Collectors.groupingBy(CategoryTally::type, Collectors.summingLong(CategoryTally::count)));
        List<Group> groups = groups(category, totals);
        List<CategoryStatisticsResponse.Row> rows = buckets.entrySet().stream()
                .map(bucket -> {
                    List<Long> counts = groups.stream().map(group -> counted.stream()
                            .filter(tally -> tally.bucket() == bucket.getKey() && group.codes().contains(tally.type()))
                            .mapToLong(CategoryTally::count).sum()).toList();
                    return new CategoryStatisticsResponse.Row(bucket.getValue(), counts, sum(counts));
                })
                .toList();
        long total = counted.stream().mapToLong(CategoryTally::count).sum();
        return new CategoryStatisticsResponse(category, category.label(), category.basis(), unit, startDate, endDate,
                groups.stream().map(group -> new CategoryStatisticsResponse.Type(group.name(), "#" + group.color(),
                        group.codes().stream().mapToLong(code -> totals.getOrDefault(code, 0L)).sum())).toList(),
                rows, total, all.stream().mapToLong(CategoryTally::count).sum() - total, reflection);
    }

    public DocumentReport document(Long userId, StatisticsCategory category, StatisticsUnit unit, LocalDate startDate,
                                   LocalDate endDate, DocumentFormat format) {
        CategoryStatisticsResponse response = statistics(category, unit, startDate, endDate);
        auditService.logRead(userId, AUDIT_TYPE,
                "export:" + format.extension() + ":" + category + ":" + unit + ":" + startDate + "~" + endDate, null);
        String condition = "조회 기간: " + StatisticsRange.of(unit, startDate, endDate, LocalDate.now()).text()
                + "      " + response.reflection().text();
        String note = response.basis() + (response.outsideHours() == 0 ? ""
                : String.format(" %02d:00 ~ %02d:00 밖의 %,d건은 넣지 않았습니다.",
                StatisticsRange.OPEN_HOUR, StatisticsRange.CLOSE_HOUR, response.outsideHours()));
        String title = unit.label() + " " + response.categoryName() + " 통계";
        DocumentTable table = unit == StatisticsUnit.YEARLY
                ? byMonth(title, condition, response, note) : byType(title, condition, response, note);
        List<DocumentChart.Segment> shares = response.types().stream()
                .map(type -> new DocumentChart.Segment(type.name(), type.total(), type.color().substring(1))).toList();
        return new DocumentReport(title, null, false, true, List.of(table, new DocumentChart(
                response.categoryName() + " 건수",
                shares.stream().map(share -> new DocumentChart.Bar(share.name(), List.of(share))).toList(),
                response.categoryName() + " 비율", folded(shares))));
    }

    private static List<DocumentChart.Segment> folded(List<DocumentChart.Segment> shares) {
        if (shares.size() <= MAX_SHARES) {
            return shares;
        }
        List<DocumentChart.Segment> folded = new ArrayList<>(shares.subList(0, MAX_SHARES - 1));
        folded.add(new DocumentChart.Segment(OTHER,
                shares.subList(MAX_SHARES - 1, shares.size()).stream().mapToLong(DocumentChart.Segment::value).sum(),
                DocumentChart.OTHER_COLOR));
        return folded;
    }

    private static DocumentTable byType(String title, String condition, CategoryStatisticsResponse response, String note) {
        List<DocumentColumn> columns = new ArrayList<>(List.of(DocumentColumn.center(response.unit().heading(), 24)));
        response.types().forEach(type -> columns.add(DocumentColumn.center(type.name(), 20)));
        columns.add(DocumentColumn.center("계", 20));
        return new DocumentTable(title, condition, "[단위: 건]", columns,
                response.rows().stream().map(row -> cells(DocumentCell.text(row.label()), row.counts(), row.total())).toList(),
                cells(DocumentCell.TOTAL_LABEL, response.types().stream().map(CategoryStatisticsResponse.Type::total).toList(),
                        response.total()), note);
    }

    private static DocumentTable byMonth(String title, String condition, CategoryStatisticsResponse response, String note) {
        List<DocumentColumn> columns = new ArrayList<>(List.of(DocumentColumn.center("구  분", 34)));
        response.rows().forEach(row -> columns.add(DocumentColumn.center(row.label(), 16)));
        columns.add(DocumentColumn.center("계", 20));
        return new DocumentTable(title, condition, "[단위: 건]", columns,
                IntStream.range(0, response.types().size())
                        .mapToObj(i -> cells(DocumentCell.text(response.types().get(i).name()),
                                response.rows().stream().map(row -> row.counts().get(i)).toList(), response.types().get(i).total()))
                        .toList(),
                cells(DocumentCell.TOTAL_LABEL, response.rows().stream().map(CategoryStatisticsResponse.Row::total).toList(),
                        response.total()), note);
    }

    private static List<DocumentCell> cells(DocumentCell label, List<Long> counts, long total) {
        return Stream.of(Stream.of(label), counts.stream().map(DocumentCell::number), Stream.of(DocumentCell.number(total)))
                .flatMap(cells -> cells).toList();
    }

    private static List<Group> groups(StatisticsCategory category, Map<String, Long> totals) {
        if (!category.types().isEmpty()) {
            return category.types().stream().map(type -> new Group(type.name(), type.color(), List.of(type.code().name()))).toList();
        }
        List<String> ranked = totals.entrySet().stream()
                .filter(total -> !OTHER.equals(total.getKey()))
                .sorted(Map.Entry.<String, Long>comparingByValue(Comparator.reverseOrder()).thenComparing(Map.Entry.comparingByKey()))
                .map(Map.Entry::getKey).toList();
        int shown = totals.size() > MAX_TYPES ? MAX_TYPES - 1 : ranked.size();
        List<String> rest = totals.keySet().stream().filter(type -> !ranked.subList(0, shown).contains(type)).toList();
        List<Group> groups = new ArrayList<>();
        for (int i = 0; i < shown; i++) {
            groups.add(new Group(ranked.get(i), i < DocumentChart.COLORS.size() ? DocumentChart.COLORS.get(i) : DocumentChart.OTHER_COLOR,
                    List.of(ranked.get(i))));
        }
        if (!rest.isEmpty()) {
            groups.add(new Group(OTHER, DocumentChart.OTHER_COLOR, rest));
        }
        return groups;
    }

    private static long sum(List<Long> counts) {
        return counts.stream().mapToLong(Long::longValue).sum();
    }

    private record Group(String name, String color, List<String> codes) {
    }
}
