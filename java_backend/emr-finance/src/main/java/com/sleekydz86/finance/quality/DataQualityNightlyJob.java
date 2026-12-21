package com.sleekydz86.finance.quality;

import com.sleekydz86.core.ai.job.AiJobRunner;
import com.sleekydz86.core.ai.job.AiReviewItemService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

@Slf4j
@Component
public class DataQualityNightlyJob {

    public static final String JOB_NAME = "DATA_QUALITY_NIGHTLY";
    private static final int ROW_LIMIT = 500;

    static final List<Rule> RULES = List.of(
            new Rule("PAYMENT_PAID_WITH_REMAINING", "PAYMENT", "완납인데 남은 금액이 있음",
                    "SELECT payment_id FROM payment WHERE payment_status = 'PAID' AND payment_remain_money > 0 "
                            + "ORDER BY payment_id LIMIT " + ROW_LIMIT),
            new Rule("PAYMENT_UNPAID_OVER_30_DAYS", "PAYMENT", "30일 넘게 수납이 끝나지 않음",
                    "SELECT payment_id FROM payment WHERE payment_status IN ('UNPAID', 'PARTIAL') "
                            + "AND payment_date < NOW() - INTERVAL 30 DAY ORDER BY payment_id LIMIT " + ROW_LIMIT),
            new Rule("CHECK_IN_PENDING_OVER_1_DAY", "CHECK_IN", "하루 넘게 접수 대기 상태",
                    "SELECT check_in_id FROM check_in WHERE check_in_status = 'PENDING' "
                            + "AND check_in_date < NOW() - INTERVAL 1 DAY ORDER BY check_in_id LIMIT " + ROW_LIMIT),
            new Rule("TREATMENT_IN_PROGRESS_OVER_1_DAY", "TREATMENT", "하루 넘게 진료 중 상태",
                    "SELECT treatment_id FROM treatments WHERE treatment_status = 'IN_PROGRESS' "
                            + "AND treatment_date < NOW() - INTERVAL 1 DAY ORDER BY treatment_id LIMIT " + ROW_LIMIT),
            new Rule("TREATMENT_COMPLETED_WITHOUT_PAYMENT", "TREATMENT", "진료가 끝났는데 수납 정보가 없음",
                    "SELECT t.treatment_id FROM treatments t LEFT JOIN payment p ON p.treatment_id = t.treatment_id "
                            + "WHERE t.treatment_status = 'COMPLETED' AND p.payment_id IS NULL "
                            + "AND t.treatment_end_time < NOW() - INTERVAL 1 HOUR ORDER BY t.treatment_id LIMIT " + ROW_LIMIT));

    private final AiJobRunner jobRunner;
    private final AiReviewItemService reviewItemService;
    private final JdbcTemplate jdbcTemplate;
    private final TransactionTemplate readOnlyTransaction;
    private final boolean enabled;
    private final ZoneId zone;

    public DataQualityNightlyJob(AiJobRunner jobRunner, AiReviewItemService reviewItemService,
            @Qualifier("mysqlDataSource") DataSource dataSource,
            @Qualifier("mysqlTransactionManager") PlatformTransactionManager transactionManager,
            @Value("${sleekydz86.ai.quality.enabled:true}") boolean enabled,
            @Value("${sleekydz86.ai.budget.zone:Asia/Seoul}") String zone) {
        this.jobRunner = jobRunner;
        this.reviewItemService = reviewItemService;
        this.jdbcTemplate = new JdbcTemplate(dataSource);
        this.readOnlyTransaction = new TransactionTemplate(transactionManager);
        this.readOnlyTransaction.setReadOnly(true);
        this.enabled = enabled;
        this.zone = ZoneId.of(zone);
    }

    @Scheduled(cron = "${sleekydz86.ai.quality.cron:0 30 2 * * *}", zone = "${sleekydz86.ai.budget.zone:Asia/Seoul}")
    public void scheduled() {
        if (!enabled) {
            return;
        }
        run(LocalDate.now(zone).toString());
    }

    public AiJobRunner.Result run(String windowKey) {
        return jobRunner.run(JOB_NAME, windowKey, claim -> check(windowKey));
    }

    private int check(String windowKey) {
        List<Finding> findings = readOnlyTransaction.execute(status -> {
            List<Finding> found = new ArrayList<>();
            for (Rule rule : RULES) {
                for (Long targetId : jdbcTemplate.queryForList(rule.sql(), Long.class)) {
                    found.add(new Finding(rule, targetId));
                }
            }
            return found;
        });
        int created = 0;
        for (Finding finding : findings == null ? List.<Finding>of() : findings) {
            if (reviewItemService.record(finding.rule().code(), finding.rule().targetType(), finding.targetId(),
                    finding.rule().detail(), windowKey)) {
                created++;
            }
        }
        log.info("야간 데이터 점검 결과 window={} found={} created={}", windowKey,
                findings == null ? 0 : findings.size(), created);
        return created;
    }

    record Rule(String code, String targetType, String detail, String sql) {
    }

    private record Finding(Rule rule, Long targetId) {
    }
}
