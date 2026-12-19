package com.sleekydz86.core.ai.job;

import com.sleekydz86.core.ai.AiPromptMasker;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;
import java.util.Map;
import java.util.Set;

public class AiReviewItemService {

    public static final Set<String> STATUSES = Set.of("PENDING", "APPROVED", "REJECTED");
    private static final int MAX_TEXT = 200;

    private final JdbcTemplate jdbcTemplate;
    private final AiPromptMasker detector;

    public AiReviewItemService(JdbcTemplate jdbcTemplate, AiPromptMasker detector) {
        this.jdbcTemplate = jdbcTemplate;
        this.detector = detector;
    }

    public boolean record(String ruleCode, String targetType, long targetId, String detail, String windowKey) {
        String safeDetail = safeText(detail);
        try {
            return jdbcTemplate.update("INSERT INTO ai_review_item (rule_code, target_type, target_id, detail, status, "
                            + "detected_window, created_at) VALUES (?, ?, ?, ?, 'PENDING', ?, NOW(6))",
                    ruleCode, targetType, targetId, safeDetail, windowKey) == 1;
        } catch (DuplicateKeyException duplicate) {
            return false;
        }
    }

    public List<Map<String, Object>> list(String status, int limit) {
        String safeStatus = STATUSES.contains(status) ? status : "PENDING";
        return jdbcTemplate.queryForList("SELECT item_id, rule_code, target_type, target_id, detail, status, "
                        + "detected_window, decided_by, decided_at, decision_note, created_at FROM ai_review_item "
                        + "WHERE status = ? ORDER BY item_id DESC LIMIT ?",
                safeStatus, Math.max(1, Math.min(limit, 200)));
    }

    public long countPending() {
        Long count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM ai_review_item WHERE status = 'PENDING'",
                Long.class);
        return count == null ? 0 : count;
    }

    public Map<String, Object> find(long itemId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("SELECT item_id, rule_code, target_type, "
                + "target_id, status, decided_by, decision_note FROM ai_review_item WHERE item_id = ?", itemId);
        return rows.isEmpty() ? null : rows.get(0);
    }

    public boolean decide(long itemId, boolean approve, Long userId, String note) {
        if (note != null && (note.length() > MAX_TEXT || detector.containsPersonalData(note))) {
            throw new IllegalArgumentException("판단 메모에 개인정보 형식이 있거나 너무 깁니다");
        }
        return jdbcTemplate.update("UPDATE ai_review_item SET status = ?, decided_by = ?, decided_at = NOW(6), "
                        + "decision_note = ? WHERE item_id = ? AND status = 'PENDING'",
                approve ? "APPROVED" : "REJECTED", userId, note, itemId) == 1;
    }

    private String safeText(String text) {
        if (text == null) {
            return null;
        }
        if (detector.containsPersonalData(text)) {
            return "개인정보 형식이 있어 설명을 지움";
        }
        return text.length() > MAX_TEXT ? text.substring(0, MAX_TEXT) : text;
    }
}
