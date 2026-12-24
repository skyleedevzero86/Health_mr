-- =============================================================================
-- select: 조회용 뷰
-- -----
-- 목적
-- - 통계 화면이 읽는 뷰를 한 파일에 모은다
-- 대상
-- - MySQL
-- 주의
-- - 새 데이터베이스는 setting create column comment insert select 순서로 실행한다
-- - 이미 반영된 데이터베이스에는 이 묶음을 다시 실행하지 않는다
-- - 구조가 바뀌면 번호를 붙인 새 파일을 만들지 않고 이 묶음 안에서 고친다
-- =============================================================================

-- ---
-- analytics_treatment_daily: 진료 일별 통계
-- 기관 구분이 비어 있는 기록은 어느 기관 통계에도 잡히지 않는다
-- ---
CREATE OR REPLACE VIEW analytics_treatment_daily AS
SELECT
    DATE(t.treatment_date) AS metric_date,
    COALESCE(d.department_name, t.treatment_dept, '미지정') AS department_name,
    COUNT(DISTINCT t.patient_no) AS patient_count,
    COUNT(*) AS treatment_count,
    COALESCE(SUM(COALESCE(p.total_medical_fee, 0)), 0) AS total_medical_fee,
    t.intt_cd AS intt_cd
FROM treatments t
LEFT JOIN department d
    ON d.id = t.department_id
LEFT JOIN (
    SELECT
        treatment_id,
        SUM(COALESCE(payment_total_amount, 0)) AS total_medical_fee
    FROM `payment`
    GROUP BY treatment_id
) p
    ON p.treatment_id = t.treatment_id
WHERE t.treatment_date IS NOT NULL
GROUP BY t.intt_cd, DATE(t.treatment_date), COALESCE(d.department_name, t.treatment_dept, '미지정');

-- ---
-- analytics_payment_daily: 결제 일별 통계
-- 기관 구분이 비어 있는 기록은 어느 기관 통계에도 잡히지 않는다
-- ---
CREATE OR REPLACE VIEW analytics_payment_daily AS
SELECT
    DATE(COALESCE(p.payment_date, p.created_date)) AS metric_date,
    COALESCE(p.payment_status, 'UNKNOWN') AS payment_status,
    COUNT(*) AS payment_count,
    COALESCE(SUM(COALESCE(p.payment_total_amount, 0)), 0) AS total_amount,
    COALESCE(
        SUM(
            CASE
                WHEN p.payment_status IN ('UNPAID', 'PARTIAL') THEN COALESCE(p.payment_remain_money, 0)
                ELSE 0
            END
        ),
        0
    ) AS unpaid_amount,
    p.intt_cd AS intt_cd
FROM `payment` p
WHERE COALESCE(p.payment_date, p.created_date) IS NOT NULL
GROUP BY p.intt_cd, DATE(COALESCE(p.payment_date, p.created_date)), COALESCE(p.payment_status, 'UNKNOWN');
