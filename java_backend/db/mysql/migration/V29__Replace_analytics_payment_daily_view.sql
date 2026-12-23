-- 결제 일별 통계 뷰에 기관 구분 열을 더한다
-- 기관별로 통계를 나누어 보여주기 위한 변경이다
-- 기존 열의 순서와 이름은 그대로 두고 맨 끝에 기관 구분 열만 추가한다
-- 기관 구분이 비어 있는 옛 결제는 어느 기관 통계에도 잡히지 않는다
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
