package com.sleekydz86.finance.payment.statistics.document;

import com.sleekydz86.core.file.document.DocumentCell;
import com.sleekydz86.core.file.document.DocumentChart;
import com.sleekydz86.core.file.document.DocumentColumn;
import com.sleekydz86.core.file.document.DocumentReport;
import com.sleekydz86.core.file.document.DocumentTable;
import com.sleekydz86.finance.payment.statistics.clickhouse.dto.ClickHouseDailyPaymentStatisticsResponse;
import com.sleekydz86.finance.payment.statistics.clickhouse.dto.ClickHousePaymentStatusStatisticsResponse;
import com.sleekydz86.finance.payment.statistics.clickhouse.dto.PaymentReceiptStatisticsResponse;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.LongStream;
import java.util.stream.Stream;

final class PaymentStatisticsDocument {

    static final String TITLE = "수납 통계";
    private static final String BILLED = "청구. 수납 등록일 기준";
    private static final String RECEIVED = "실제 수납과 환불. 거래일 기준";
    private static final String BASIS_NOTE = "청구와 수납은 날짜 기준이 달라 같은 날의 금액을 서로 빼면 맞지 않습니다.";
    private static final int BILLED_COLUMNS = 5;
    private static final int RECEIVED_COLUMNS = 6;
    private static final List<Status> STATUSES = List.of(
            new Status("PAID", "수납 완료", "00b894"),
            new Status("PARTIAL", "일부 수납", "f2a600"),
            new Status("UNPAID", "미수납", "f47230"),
            new Status("AMOUNT_UNDECIDED", "금액 미확정", "257de0"),
            new Status("REFUNDED", "환불", "ee7fac"),
            new Status("CANCELLED", "취소", DocumentChart.OTHER_COLOR));
    private static final List<DocumentColumn> COLUMNS = List.of(
            DocumentColumn.center("날짜", 24),
            DocumentColumn.right("건수", 14).under(BILLED),
            DocumentColumn.right("청구 총액", 24).under(BILLED),
            DocumentColumn.right("취소 청구액", 24).under(BILLED),
            DocumentColumn.right("유효 청구액", 24).under(BILLED),
            DocumentColumn.right("미수금", 24).under(BILLED),
            DocumentColumn.right("건수", 14).under(RECEIVED),
            DocumentColumn.right("실제 수납액", 24).under(RECEIVED),
            DocumentColumn.right("환불 건수", 18).under(RECEIVED),
            DocumentColumn.right("환불액", 24).under(RECEIVED),
            DocumentColumn.right("순수납액", 24).under(RECEIVED),
            DocumentColumn.right("0원 완납", 18).under(RECEIVED));

    private PaymentStatisticsDocument() {
    }

    static DocumentReport of(LocalDate startDate, LocalDate endDate, String reflected,
                             List<ClickHouseDailyPaymentStatisticsResponse> billed,
                             List<ClickHousePaymentStatusStatisticsResponse> statuses,
                             PaymentReceiptStatisticsResponse receipts) {
        Map<LocalDate, long[]> days = new TreeMap<>();
        for (ClickHouseDailyPaymentStatisticsResponse day : billed) {
            put(days, day.getMetricDate(), 0, day.getPaymentCount(), day.getTotalAmount(), day.getCancelledAmount(),
                    day.getValidAmount(), day.getUnpaidAmount());
        }
        for (PaymentReceiptStatisticsResponse.Day day : receipts.days()) {
            put(days, day.metricDate(), BILLED_COLUMNS, day.receivedCount(), day.receivedAmount(), day.refundedCount(),
                    day.refundedAmount(), day.getNetAmount(), day.zeroPaidCount());
        }
        long[] total = new long[BILLED_COLUMNS + RECEIVED_COLUMNS];
        days.values().forEach(row -> {
            for (int index = 0; index < total.length; index++) {
                total[index] += row[index];
            }
        });
        DocumentTable table = new DocumentTable(TITLE, "조회 기간: " + startDate + " ~ " + endDate + "      " + reflected,
                "[단위: 건, 원]", COLUMNS,
                days.entrySet().stream().map(day -> cells(DocumentCell.text(day.getKey().toString()), day.getValue())).toList(),
                cells(DocumentCell.TOTAL_LABEL, total), note(receipts));
        List<DocumentChart.Segment> shares = shares(statuses);
        DocumentChart chart = new DocumentChart("청구한 수납의 지금 상태별 건수",
                shares.stream().map(share -> new DocumentChart.Bar(share.name(), List.of(share))).toList(),
                "청구한 수납의 지금 상태별 비율", shares);
        return new DocumentReport(TITLE, null, false, true, List.of(table, chart));
    }

    private static void put(Map<LocalDate, long[]> days, LocalDate date, int from, long... values) {
        long[] row = days.computeIfAbsent(date, key -> new long[BILLED_COLUMNS + RECEIVED_COLUMNS]);
        System.arraycopy(values, 0, row, from, values.length);
    }

    private static List<DocumentCell> cells(DocumentCell label, long[] values) {
        return Stream.concat(Stream.of(label), LongStream.of(values).mapToObj(DocumentCell::number)).toList();
    }

    private static List<DocumentChart.Segment> shares(List<ClickHousePaymentStatusStatisticsResponse> statuses) {
        return STATUSES.stream()
                .flatMap(status -> statuses.stream()
                        .filter(counted -> status.code().equals(counted.getPaymentStatus()))
                        .map(counted -> new DocumentChart.Segment(status.label(), counted.getPaymentCount(), status.color())))
                .toList();
    }

    private static String note(PaymentReceiptStatisticsResponse receipts) {
        StringBuilder note = new StringBuilder(BASIS_NOTE);
        if (receipts.recordMissingCount() > 0) {
            note.append(String.format(" 금액을 뺀 옛 수납 %,d건.", receipts.recordMissingCount()));
        }
        if (receipts.zeroPaidUndatedCount() > 0) {
            note.append(String.format(" 완료한 때를 모르는 0원 완납 %,d건.", receipts.zeroPaidUndatedCount()));
        }
        if (receipts.recordMissingCount() > 0 || receipts.zeroPaidUndatedCount() > 0) {
            note.append(" 이 건수는 조회 기간과 상관없는 병원 전체 건수입니다.");
        }
        return note.toString();
    }

    private record Status(String code, String label, String color) {
    }
}
