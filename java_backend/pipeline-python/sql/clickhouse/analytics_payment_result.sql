-- 수납 통계 결과 기록
-- 검증을 마친 청구 표와 거래 표를 한 줄이 함께 가리키고 이 줄이 저장되는 순간 화면에 보인다
-- 표 이름은 analytics_payment_daily_r 과 analytics_payment_transaction_hourly_r 뒤에 결과 번호를 붙인 것이다
CREATE TABLE IF NOT EXISTS analytics_payment_result
(
    -- 무엇을 어느 날짜로 셌는지 나타내는 이름이고 앱이 아는 이름과 같아야 보인다
    basis String,
    -- 원본을 읽은 때이고 1970년부터 센 백만 분의 일 초이며 가장 늦은 줄이 지금 결과다
    read_at UInt64,
    -- 결과 번호이고 바뀐 것이 없으면 앞 번호를 다시 적는다
    result_no UInt64,
    -- 전체 기간을 마지막으로 대조한 때
    full_read_at UInt64,
    -- 이 줄이 저장된 때이고 앞 결과를 언제부터 새로 고르지 않는지 알려 준다
    published_at DateTime DEFAULT now()
)
ENGINE = MergeTree
ORDER BY (basis, read_at, result_no);
