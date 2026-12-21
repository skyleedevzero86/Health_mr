-- 진료 일별 통계 뷰에 기관 구분 열을 더한다
-- 기관별로 통계를 나누어 보여주기 위한 변경이다
-- 기존 열의 순서와 이름은 그대로 두고 맨 끝에 기관 구분 열만 추가한다
-- 기관 구분이 비어 있는 옛 진료는 어느 기관 통계에도 잡히지 않는다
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
    FROM `Payment`
    GROUP BY treatment_id
) p
    ON p.treatment_id = t.treatment_id
WHERE t.treatment_date IS NOT NULL
GROUP BY t.intt_cd, DATE(t.treatment_date), COALESCE(d.department_name, t.treatment_dept, '미지정');
