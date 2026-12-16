-- =====================================================================================
-- 환자 번호 카운터 표 만들기
-- 프로젝트: Health_mr
-- 설명: 환자 번호를 가장 큰 번호에 하나 더하는 방식 대신 이 표의 값을 올려 발급한다
--       번호를 받을 때 이 줄을 잠그므로 동시에 등록해도 같은 번호가 나가지 않는다
--       환자를 지워도 값이 줄지 않으므로 지운 번호를 다시 쓰지 않는다
--       이미 있으면 아무것도 하지 않고 넘어간다
-- =====================================================================================

-- =====================================================================================
-- 1. 카운터 표 만들기
-- 설명: 값은 0부터 99999999 까지만 허용한다 환자 번호가 여덟 자리이기 때문이다
-- =====================================================================================

CREATE TABLE IF NOT EXISTS patient_number_counter (
    counter_name  VARCHAR(40) NOT NULL COMMENT '카운터 이름',
    current_value BIGINT      NOT NULL COMMENT '마지막으로 발급한 환자 번호',
    updated_at    DATETIME(6) NOT NULL COMMENT '마지막으로 값을 바꾼 시각',
    PRIMARY KEY (counter_name),
    CONSTRAINT chk_patient_number_counter_range CHECK (current_value BETWEEN 0 AND 99999999)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '환자 번호 발급 카운터';
