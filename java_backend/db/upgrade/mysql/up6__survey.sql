-- =============================================================================
-- survey: 기존 설문 권한 자료 이관
-- -----
-- 목적
-- - 예전 표에만 남은 설문 관리 권한을 업무 권한 표로 옮긴다
-- 대상
-- - MySQL
-- 주의
-- - up1 rename 부터 up6 survey 까지 번호 순서로 실행한다
-- - 오류가 나면 바로 멈추고 원인을 고친 뒤 멈춘 파일부터 다시 실행한다
-- - 새 데이터베이스에는 실행하지 않는다 새 데이터베이스는 ms 묶음을 쓴다
-- - 실행하기 전에 데이터베이스를 백업하고 서버를 멈춘다
-- - 반드시 서버를 멈춘 상태에서 실행하고 끝나면 새 서버를 켠다
-- =============================================================================

-- ---
-- move_survey_manager_grant: 예전 설문 관리 권한을 업무 권한 표로 옮기기
-- 예전 표에만 남아 있고 지금도 유효한 것이 분명한 권한만 옮긴다
-- 한 번이라도 회수한 흔적이 있으면 옮기지 않는다
-- 기록이 서로 어긋나거나 마지막 상태를 알 수 없으면 옮기지 않고 보류로 남긴다
-- 판정한 결과를 감사 기록에 남기고 한 번 판정한 권한은 다시 판정하지 않는다
-- 예전 표와 예전 기록은 고치거나 지우지 않는다
-- 서버를 멈춘 상태에서 실행하고 끝나면 새 서버를 켠다
-- 오류가 나면 바로 멈추는 방식으로 실행하고 고친 뒤 처음부터 다시 실행한다
-- 마지막에 이번 판정 건수와 지금까지의 판정 건수를 차례로 보여 준다
-- ---
SET NAMES utf8mb4;

DROP TEMPORARY TABLE IF EXISTS tmp_survey_grant_decision;

CREATE TEMPORARY TABLE tmp_survey_grant_decision (
    legacy_grant_id BIGINT      NOT NULL,
    decision        VARCHAR(10) NOT NULL,
    reason          VARCHAR(40) NOT NULL,
    PRIMARY KEY (legacy_grant_id)
);

START TRANSACTION;

-- 병원과 직원마다 마지막 부여 한 건을 골라 판정한다
INSERT INTO tmp_survey_grant_decision (legacy_grant_id, decision, reason)
SELECT judged.grant_id, SUBSTRING_INDEX(judged.verdict, ':', 1), SUBSTRING_INDEX(judged.verdict, ':', -1)
  FROM (
    SELECT l.grant_id,
           CASE
               WHEN EXISTS (SELECT 1 FROM finance_permission_grant f
                             WHERE f.intt_cd = CONVERT(l.intt_cd USING utf8mb4) COLLATE utf8mb4_0900_ai_ci AND f.user_id = l.user_id
                               AND f.permission = 'SURVEY_MANAGE' AND f.active_marker IS NOT NULL)
                   THEN 'EXCLUDE:ALREADY_ACTIVE'
               WHEN EXISTS (SELECT 1 FROM finance_permission_grant f
                             WHERE f.intt_cd = CONVERT(l.intt_cd USING utf8mb4) COLLATE utf8mb4_0900_ai_ci AND f.user_id = l.user_id
                               AND f.permission = 'SURVEY_MANAGE' AND f.active_marker IS NULL)
                   THEN IF(l.active_marker IS NOT NULL
                           AND NOT EXISTS (SELECT 1 FROM finance_permission_grant f
                                            WHERE f.intt_cd = CONVERT(l.intt_cd USING utf8mb4) COLLATE utf8mb4_0900_ai_ci AND f.user_id = l.user_id
                                              AND f.permission = 'SURVEY_MANAGE'
                                              AND (f.revoked_at IS NULL OR f.revoked_at >= l.granted_at)),
                           'HOLD:GRANTED_AFTER_REVOKE', 'EXCLUDE:REVOKED_IN_BUSINESS_TABLE')
               WHEN l.active_marker IS NULL
                   THEN 'EXCLUDE:REVOKED_IN_LEGACY_TABLE'
               WHEN EXISTS (SELECT 1 FROM audit_log a
                             WHERE a.entity_type = 'FinancePermissionGrant' AND a.action_type = 'UPDATE'
                               AND CASE WHEN JSON_VALID(a.after_data) THEN
                                       JSON_UNQUOTE(JSON_EXTRACT(a.after_data, '$.institution')) = CONVERT(l.intt_cd USING utf8mb4) COLLATE utf8mb4_0900_ai_ci
                                       AND JSON_UNQUOTE(JSON_EXTRACT(a.after_data, '$.targetUserId')) = CONVERT(CAST(l.user_id AS CHAR) USING utf8mb4) COLLATE utf8mb4_0900_ai_ci
                                       AND JSON_UNQUOTE(JSON_EXTRACT(a.after_data, '$.permission')) = 'SURVEY_MANAGE'
                                       AND JSON_UNQUOTE(JSON_EXTRACT(a.after_data, '$.active')) = 'false'
                                   ELSE FALSE END)
                   THEN 'EXCLUDE:REVOKED_IN_AUDIT'
               WHEN EXISTS (SELECT 1 FROM audit_log a
                             WHERE a.entity_type = 'FinancePermissionMenu' AND a.action_type = 'UPDATE'
                               AND a.entity_id = CONVERT(CAST(l.user_id AS CHAR) USING utf8mb4) COLLATE utf8mb4_0900_ai_ci
                               AND CASE WHEN JSON_VALID(a.before_data) AND JSON_VALID(a.after_data) THEN
                                       JSON_UNQUOTE(JSON_EXTRACT(a.after_data, '$.institution')) = CONVERT(l.intt_cd USING utf8mb4) COLLATE utf8mb4_0900_ai_ci
                                       AND JSON_CONTAINS(JSON_EXTRACT(a.before_data, '$.permissions'), '"SURVEY_MANAGE"')
                                       AND NOT JSON_CONTAINS(JSON_EXTRACT(a.after_data, '$.permissions'), '"SURVEY_MANAGE"')
                                   ELSE FALSE END)
                   THEN 'EXCLUDE:REVOKED_IN_AUDIT'
               WHEN EXISTS (SELECT 1 FROM audit_log a
                             WHERE a.entity_type = 'SurveyManagerGrant' AND a.action_type = 'UPDATE'
                               AND a.entity_id = CONVERT(CAST(l.user_id AS CHAR) USING utf8mb4) COLLATE utf8mb4_0900_ai_ci AND a.created_at >= l.granted_at)
                   THEN IF(EXISTS (SELECT 1 FROM survey_manager_grant o
                                    WHERE o.user_id = l.user_id AND o.intt_cd <> CONVERT(l.intt_cd USING utf8mb4) COLLATE utf8mb4_0900_ai_ci),
                           'HOLD:REVOKE_INSTITUTION_UNKNOWN', 'EXCLUDE:REVOKED_IN_AUDIT')
               WHEN NOT EXISTS (SELECT 1 FROM `user` u
                                 WHERE u.id = l.user_id AND u.account_status = 'ACTIVE' AND u.role NOT IN ('ADMIN', 'WAIT'))
                   THEN 'EXCLUDE:ACCOUNT_NOT_USABLE'
               WHEN NOT EXISTS (SELECT 1 FROM user_institution ui
                                  JOIN institution i ON i.institution_id = ui.institution_id
                                 WHERE ui.user_id = l.user_id AND i.institution_code = CONVERT(l.intt_cd USING utf8mb4) COLLATE utf8mb4_0900_ai_ci AND i.is_active = TRUE)
                   THEN 'EXCLUDE:NOT_IN_INSTITUTION'
               WHEN EXISTS (SELECT 1 FROM employment_history h
                             WHERE h.user_id = l.user_id AND h.retire_date >= l.granted_at)
                 OR EXISTS (SELECT 1 FROM audit_log a
                             WHERE a.entity_type = 'User' AND a.entity_id = CONVERT(CAST(l.user_id AS CHAR) USING utf8mb4) COLLATE utf8mb4_0900_ai_ci
                               AND a.action_type IN ('RETIRE', 'REHIRE') AND a.created_at >= l.granted_at)
                   THEN 'EXCLUDE:RETIRED_AFTER_GRANT'
               WHEN NOT EXISTS (SELECT 1 FROM `user` u WHERE u.id = l.user_id AND u.role = 'STAFF')
                   THEN 'HOLD:NOT_STAFF_ROLE'
               WHEN l.active_marker <> 1 OR l.revoked_at IS NOT NULL OR l.revoked_by IS NOT NULL
                 OR l.active_rows > 1 OR l.granted_at > NOW(6)
                 OR EXISTS (SELECT 1 FROM survey_manager_grant o
                             WHERE o.intt_cd = CONVERT(l.intt_cd USING utf8mb4) COLLATE utf8mb4_0900_ai_ci AND o.user_id = l.user_id AND o.grant_id <> l.grant_id
                               AND (o.granted_at >= l.granted_at OR o.revoked_at > l.granted_at))
                   THEN 'HOLD:LEGACY_ROW_CONFLICT'
               WHEN EXISTS (SELECT 1 FROM user_institution ui
                              JOIN institution i ON i.institution_id = ui.institution_id
                             WHERE ui.user_id = l.user_id AND i.institution_code = CONVERT(l.intt_cd USING utf8mb4) COLLATE utf8mb4_0900_ai_ci
                               AND ui.created_date IS NULL)
                   THEN 'HOLD:MEMBERSHIP_TIME_UNKNOWN'
               WHEN EXISTS (SELECT 1 FROM user_institution ui
                              JOIN institution i ON i.institution_id = ui.institution_id
                             WHERE ui.user_id = l.user_id AND i.institution_code = CONVERT(l.intt_cd USING utf8mb4) COLLATE utf8mb4_0900_ai_ci
                               AND ui.created_date > l.granted_at)
                   THEN 'HOLD:MEMBERSHIP_NEWER_THAN_GRANT'
               WHEN NOT EXISTS (SELECT 1 FROM audit_log a
                                 WHERE a.entity_type = 'SurveyManagerGrant' AND a.action_type = 'CREATE'
                                   AND a.entity_id = CONVERT(CAST(l.grant_id AS CHAR) USING utf8mb4) COLLATE utf8mb4_0900_ai_ci AND a.user_id = l.granted_by
                                   AND a.created_at >= l.granted_at
                                   AND (a.outcome IS NULL OR a.outcome = 'SUCCESS'))
                   THEN 'HOLD:GRANT_AUDIT_MISSING'
               WHEN EXISTS (SELECT 1 FROM audit_log a
                             WHERE a.entity_type = 'FinancePermissionGrant' AND a.action_type = 'UPDATE'
                               AND a.created_at >= l.granted_at
                               AND a.after_data LIKE '%SURVEY_MANAGE%'
                               AND CASE WHEN JSON_VALID(a.after_data)
                                        THEN JSON_EXTRACT(a.after_data, '$.targetUserId') IS NULL ELSE TRUE END
                               AND NOT EXISTS (SELECT 1 FROM finance_permission_grant f
                                                WHERE a.entity_id = CONVERT(CAST(f.grant_id AS CHAR) USING utf8mb4) COLLATE utf8mb4_0900_ai_ci))
                   THEN 'HOLD:REVOKE_TARGET_UNKNOWN'
               ELSE 'MOVE:VALID'
           END AS verdict
      FROM (SELECT g.*,
                   ROW_NUMBER() OVER (PARTITION BY g.intt_cd, g.user_id
                                      ORDER BY (g.active_marker IS NOT NULL) DESC, g.grant_id DESC) AS row_no,
                   COUNT(g.active_marker) OVER (PARTITION BY g.intt_cd, g.user_id) AS active_rows
              FROM survey_manager_grant g) l
     WHERE l.row_no = 1
       AND NOT EXISTS (SELECT 1 FROM audit_log a
                        WHERE a.entity_type = 'SurveyManagerGrant' AND a.action_type = 'MIGRATE'
                          AND a.entity_id = CONVERT(CAST(l.grant_id AS CHAR) USING utf8mb4) COLLATE utf8mb4_0900_ai_ci)
  ) judged;

-- 유효한 것이 분명한 권한만 옮긴다
INSERT INTO finance_permission_grant
    (intt_cd, user_id, permission, active_marker, granted_by, granted_at, grant_reason)
SELECT l.intt_cd, l.user_id, 'SURVEY_MANAGE', 1, l.granted_by, l.granted_at, l.reason
  FROM survey_manager_grant l
  JOIN tmp_survey_grant_decision d ON d.legacy_grant_id = l.grant_id
 WHERE d.decision = 'MOVE';

-- 판정한 결과를 모두 남긴다
INSERT INTO audit_log
    (user_id, action_type, entity_type, entity_id, after_data, outcome, reason, created_at)
SELECT l.granted_by, 'MIGRATE', 'SurveyManagerGrant', CAST(l.grant_id AS CHAR),
       JSON_OBJECT('institution', l.intt_cd, 'targetUserId', l.user_id, 'permission', 'SURVEY_MANAGE',
                   'decision', d.decision, 'reason', d.reason),
       'SUCCESS', '예전 설문 권한 판정', NOW(6)
  FROM survey_manager_grant l
  JOIN tmp_survey_grant_decision d ON d.legacy_grant_id = l.grant_id
 WHERE d.decision <> 'MOVE'
    OR EXISTS (SELECT 1 FROM finance_permission_grant f
                WHERE f.intt_cd = CONVERT(l.intt_cd USING utf8mb4) COLLATE utf8mb4_0900_ai_ci AND f.user_id = l.user_id
                  AND f.permission = 'SURVEY_MANAGE' AND f.active_marker = 1);

COMMIT;

SELECT decision, reason, COUNT(*) AS judged_now
  FROM tmp_survey_grant_decision
 GROUP BY decision, reason
 ORDER BY decision, reason;

SELECT JSON_UNQUOTE(JSON_EXTRACT(after_data, '$.decision')) AS decision,
       JSON_UNQUOTE(JSON_EXTRACT(after_data, '$.reason')) AS reason,
       COUNT(*) AS judged_total
  FROM audit_log
 WHERE entity_type = 'SurveyManagerGrant' AND action_type = 'MIGRATE'
 GROUP BY 1, 2
 ORDER BY 1, 2;
