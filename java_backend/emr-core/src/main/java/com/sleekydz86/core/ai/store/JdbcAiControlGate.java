package com.sleekydz86.core.ai.store;

import com.sleekydz86.core.ai.AiControlGate;
import com.sleekydz86.core.ai.AiProvider;
import com.sleekydz86.core.ai.AiTask;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Slf4j
public class JdbcAiControlGate implements AiControlGate {

    public static final String GLOBAL = "GLOBAL";

    private final JdbcTemplate jdbcTemplate;

    public JdbcAiControlGate(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public static String taskScope(AiTask task) {
        return "TASK:" + task.name();
    }

    public static String providerScope(AiProvider provider) {
        return "PROVIDER:" + provider.name();
    }

    @Override
    public State check(AiTask task, AiProvider provider) {
        String taskScope = taskScope(task);
        String providerScope = providerScope(provider);
        Map<String, Boolean> values = new HashMap<>();
        try {
            jdbcTemplate.query("SELECT scope_key, enabled FROM ai_control WHERE scope_key IN (?, ?, ?)",
                    rs -> {
                        values.put(rs.getString("scope_key"), rs.getBoolean("enabled"));
                    }, GLOBAL, taskScope, providerScope);
        } catch (RuntimeException e) {
            log.error("AI 사용 스위치를 읽지 못해 호출을 막습니다 예외={} 조치=DB 연결과 ai_control 표 확인",
                    e.getClass().getName());
            return State.UNAVAILABLE;
        }
        boolean enabled = Boolean.TRUE.equals(values.get(GLOBAL))
                && Boolean.TRUE.equals(values.get(taskScope))
                && values.getOrDefault(providerScope, Boolean.TRUE);
        return enabled ? State.ENABLED : State.DISABLED;
    }

    public List<Map<String, Object>> findAll() {
        return jdbcTemplate.queryForList(
                "SELECT scope_key, enabled, reason, updated_by, updated_at FROM ai_control ORDER BY scope_key");
    }

    public Map<String, Object> find(String scopeKey) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT scope_key, enabled, reason, updated_by, updated_at FROM ai_control WHERE scope_key = ?",
                scopeKey);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public void upsert(String scopeKey, boolean enabled, String reason, Long updatedBy) {
        jdbcTemplate.update("INSERT INTO ai_control (scope_key, enabled, reason, updated_by, updated_at) "
                        + "VALUES (?, ?, ?, ?, NOW(6)) AS new_row "
                        + "ON DUPLICATE KEY UPDATE enabled = new_row.enabled, reason = new_row.reason, "
                        + "updated_by = new_row.updated_by, updated_at = new_row.updated_at",
                scopeKey, enabled, reason, updatedBy);
    }
}
