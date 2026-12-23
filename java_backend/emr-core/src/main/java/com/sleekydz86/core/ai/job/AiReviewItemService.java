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
    private static final String FROM_WITH_INSTITUTION = "FROM ai_review_item i "
            + "LEFT JOIN payment p ON i.target_type = 'PAYMENT' AND p.payment_id = i.target_id "
            + "LEFT JOIN check_in c ON i.target_type = 'CHECK_IN' AND c.check_in_id = i.target_id "
            + "LEFT JOIN treatments t ON i.target_type = 'TREATMENT' AND t.treatment_id = i.target_id ";
    private static final String INSTITUTION = "COALESCE(p.intt_cd, c.intt_cd, t.intt_cd)";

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

    public List<Map<String, Object>> list(String institution, String status, int limit) {
        String safeStatus = STATUSES.contains(status) ? status : "PENDING";
        return jdbcTemplate.queryForList("SELECT i.item_id, i.rule_code, i.target_type, i.target_id, i.detail, i.status, "
                        + "i.detected_window, i.decided_by, i.decided_at, i.decision_note, i.created_at "
                        + FROM_WITH_INSTITUTION + "WHERE i.status = ? AND " + INSTITUTION + " = ? "
                        + "ORDER BY i.item_id DESC LIMIT ?",
                safeStatus, institution, Math.max(1, Math.min(limit, 200)));
    }

    public long countPending() {
        Long count = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM ai_review_item WHERE status = 'PENDING'",
                Long.class);
        return count == null ? 0 : count;
    }

    public Map<String, Long> countByStatus(String institution) {
        Map<String, Long> counts = new java.util.TreeMap<>();
        STATUSES.forEach(status -> counts.put(status, 0L));
        jdbcTemplate.query("SELECT i.status, COUNT(*) AS item_count " + FROM_WITH_INSTITUTION
                        + "WHERE " + INSTITUTION + " = ? GROUP BY i.status",
                (org.springframework.jdbc.core.RowCallbackHandler) row ->
                        counts.put(row.getString("status"), row.getLong("item_count")), institution);
        return counts;
    }

    public Map<String, Object> find(String institution, long itemId) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList("SELECT i.item_id, i.rule_code, i.target_type, "
                + "i.target_id, i.status, i.decided_by, i.decision_note " + FROM_WITH_INSTITUTION
                + "WHERE i.item_id = ? AND " + INSTITUTION + " = ?", itemId, institution);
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
