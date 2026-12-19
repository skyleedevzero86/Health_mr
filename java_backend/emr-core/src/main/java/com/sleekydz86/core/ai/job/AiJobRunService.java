package com.sleekydz86.core.ai.job;

import com.sleekydz86.core.ai.AiProperties;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

public class AiJobRunService {

    private final JdbcTemplate jdbcTemplate;
    private final AiProperties properties;

    public AiJobRunService(JdbcTemplate jdbcTemplate, AiProperties properties) {
        this.jdbcTemplate = jdbcTemplate;
        this.properties = properties;
    }

    public Optional<JobClaim> claim(String jobName, String windowKey) {
        String owner = UUID.randomUUID().toString();
        long leaseSeconds = Math.max(1, properties.getJob().getLease().toSeconds());
        try {
            jdbcTemplate.update("INSERT INTO ai_job_run (job_name, window_key, status, owner_token, attempt, "
                            + "lease_until, started_at) VALUES (?, ?, 'RUNNING', ?, 1, NOW(6) + INTERVAL ? SECOND, NOW(6))",
                    jobName, windowKey, owner, leaseSeconds);
        } catch (DuplicateKeyException duplicate) {
            int reclaimed = jdbcTemplate.update("UPDATE ai_job_run SET status = 'RUNNING', owner_token = ?, "
                            + "attempt = attempt + 1, lease_until = NOW(6) + INTERVAL ? SECOND, started_at = NOW(6), "
                            + "finished_at = NULL, error_code = NULL WHERE job_name = ? AND window_key = ? "
                            + "AND attempt < ? AND (status = 'FAILED' OR (status = 'RUNNING' AND lease_until < NOW(6)))",
                    owner, leaseSeconds, jobName, windowKey, Math.max(1, properties.getJob().getMaxAttempts()));
            if (reclaimed != 1) {
                return Optional.empty();
            }
        }
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("SELECT run_id, attempt FROM ai_job_run "
                + "WHERE job_name = ? AND window_key = ? AND owner_token = ?", jobName, windowKey, owner);
        if (rows.isEmpty()) {
            return Optional.empty();
        }
        Map<String, Object> row = rows.get(0);
        return Optional.of(new JobClaim(((Number) row.get("run_id")).longValue(), jobName, windowKey, owner,
                ((Number) row.get("attempt")).intValue()));
    }

    public boolean complete(JobClaim claim, int resultCount) {
        return jdbcTemplate.update("UPDATE ai_job_run SET status = 'SUCCEEDED', finished_at = NOW(6), "
                        + "result_count = ? WHERE run_id = ? AND owner_token = ? AND status = 'RUNNING'",
                resultCount, claim.runId(), claim.ownerToken()) == 1;
    }

    public boolean fail(JobClaim claim, String errorCode) {
        String code = errorCode == null ? "UNKNOWN" : errorCode;
        if (code.length() > 60) {
            code = code.substring(0, 60);
        }
        return jdbcTemplate.update("UPDATE ai_job_run SET status = 'FAILED', finished_at = NOW(6), error_code = ? "
                + "WHERE run_id = ? AND owner_token = ? AND status = 'RUNNING'", code, claim.runId(),
                claim.ownerToken()) == 1;
    }

    public List<Map<String, Object>> recent(int limit) {
        return jdbcTemplate.queryForList("SELECT run_id, job_name, window_key, status, attempt, lease_until, "
                + "started_at, finished_at, result_count, error_code FROM ai_job_run ORDER BY run_id DESC LIMIT ?",
                Math.max(1, Math.min(limit, 100)));
    }

    public List<Map<String, Object>> recentExcept(String excludedJobName, int limit) {
        return jdbcTemplate.queryForList("SELECT run_id, job_name, window_key, status, attempt, lease_until, "
                + "started_at, finished_at, result_count, error_code FROM ai_job_run WHERE job_name <> ? "
                + "ORDER BY run_id DESC LIMIT ?", excludedJobName, Math.max(1, Math.min(limit, 100)));
    }

    public record JobClaim(long runId, String jobName, String windowKey, String ownerToken, int attempt) {
    }
}
